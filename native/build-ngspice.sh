#!/usr/bin/env bash
# Builds libngspice.so and the XSPICE code models for one target.
# Usage: native/build-ngspice.sh linux | arm64 | x86_64
# Output: native/out/<target>/{lib,include}
set -euo pipefail
TARGET="${1:?usage: build-ngspice.sh linux|arm64|x86_64}"
VERSION=47
SHA256=894e649651f1838a14095e5a5439e7d3aa63e87ede14d283173fda4fcdef675f
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
API=29
NDK="${ANDROID_NDK_HOME:-${ANDROID_HOME:-/opt/android-sdk}/ndk/28.2.13676358}"
WORK="$HERE/build"; OUT="$HERE/out/$TARGET"; TARBALL="$WORK/ngspice-$VERSION.tar.gz"
mkdir -p "$WORK"
[ -f "$TARBALL" ] || curl -fsSL -o "$TARBALL" \
  "https://downloads.sourceforge.net/project/ngspice/ng-spice-rework/$VERSION/ngspice-$VERSION.tar.gz"
echo "$SHA256  $TARBALL" | sha256sum -c --quiet

SRC="$WORK/$TARGET/src"; BLD="$WORK/$TARGET/obj"
rm -rf "${WORK:?}/$TARGET"; mkdir -p "$SRC" "$BLD"
tar xzf "$TARBALL" -C "$SRC" --strip-components=1

# Licence: these parts are GPL and must never reach the app (see THIRD_PARTY.md).
rm -rf "$SRC/src/xspice/icm/table" "$SRC/src/tclspice.c"
sed -i 's/^CMDIRS = .*/CMDIRS = spice2poly digital analog xtradev xtraevt tlines/' "$SRC/src/xspice/icm/GNUmakefile.in"
sed -i 's/^\(SUBDIRS = .*\) verilog vhdl/\1/' "$SRC/src/xspice/Makefile.in"
grep -q '^SUBDIRS = .*verilog' "$SRC/src/xspice/Makefile.in" && { echo "GPL adapters still enabled"; exit 1; }

# ngspice replaces the SIGSEGV handler that Java and Android rely on for ordinary null checks.
# A real engine crash should simply end the :sim process, so leave the handler alone.
sed -i '/signal(SIGSEGV, /d' "$SRC/src/sharedspice.c"
# The same for SIGILL, which it takes around every calculation and then sets to "end the process". Java uses it on some computers.
sed -i '/signal(SIGILL, /d' "$SRC/src/frontend/evaluate.c"

cat "$HERE/bench_live.c" >> "$SRC/src/sharedspice.c"
# A step that BENCH asks for again (see native/chips/world.h) must also take back the events of the logic models, as ngspice does for its own repeats.
sed -i '/olddelta_for_shared_sync, ckt->CKTfinalTime/,/goto nextTime/ s@goto nextTime; .*@&\n        if (!redostep) { ckt->CKTorder = 1; if (ckt->evt->counts.num_insts > 0) EVTbackup(ckt, ckt->CKTtime + ckt->CKTdelta); }@' "$SRC/src/spicelib/analysis/dctran.c"
grep -q 'if (!redostep) { ckt->CKTorder = 1;' "$SRC/src/spicelib/analysis/dctran.c"
# The search for the starting voltages is no passing of time: nobody outside may steer it, and chips must not run in it.
sed -i 's/^extern int sharedsync(/#define sharedsync bench_no_sync\n&/' "$SRC/src/spicelib/analysis/optran.c"
grep -q '^#define sharedsync' "$SRC/src/spicelib/analysis/optran.c"
# Only circuits with a microcontroller are steered; every other run is exactly ngspice's own.
sed -i 's/^static bool wantsync = FALSE;/&\nIMPEXP int bench_steered = 0;/; s/^    if (!wantsync) {$/    if (!wantsync || !bench_steered) {/' "$SRC/src/sharedspice.c"
grep -q '!wantsync || !bench_steered' "$SRC/src/sharedspice.c"; grep -q '^IMPEXP int bench_steered' "$SRC/src/sharedspice.c"
# Steered from outside, the last step before the end could shrink to nothing, and the run never arrived.
sed -i 's/^                if (newdelta <= 0.0)$/                if (newdelta <= delmin)/' "$SRC/src/sharedspice.c"
grep -q 'if (newdelta <= delmin)' "$SRC/src/sharedspice.c"
# ngspice never forgets ".save none", so after a live run every later analysis would keep only its last point.
sed -i 's/^        numsaves = ft_getSaves(&saves);/        savenone = FALSE;\n\0/' "$SRC/src/frontend/outitf.c"
grep -q '^        savenone = FALSE;' "$SRC/src/frontend/outitf.c"

# While time runs, ngspice tries a step 100 times before it takes a shorter one, and a shorter one is what helps where a circuit flips over.
# Comparators and oscillators run about four times as fast with 20. Near the shortest step possible every try counts, so there it stays 100.
sed -i 's/^    if (maxIter < 100)$/    if ((ckt->CKTmode \& MODETRAN) \&\& !(ckt->CKTmode \& MODEINITTRAN) \&\& ckt->CKTdelta > 1000 * ckt->CKTdelmin) { if (maxIter < 20) maxIter = 20; }\n    else if (maxIter < 100)/' "$SRC/src/maths/ni/niiter.c"
grep -q 'else if (maxIter < 100)' "$SRC/src/maths/ni/niiter.c"

# After an ideal contact opens, the trapezoidal rule pays the charge of a diode or LED back with the wrong sign: a lamp that was just cut off went to -5 V.
# One step of backward Euler, which remembers no current, right after a switch has flipped gives the slow fall that a real one shows.
for d in SW CSW; do l="$(echo "$d" | tr A-Z a-z)"; T="$SRC/src/spicelib/devices/$l/${l}trunc.c"
  sed -i "s/^            lastChange =\$/            { int a = (int) ckt->CKTstate0[here->${d}switchstate], b = (int) ckt->CKTstate1[here->${d}switchstate]; if ((a \& 1) != (b \& 1)) bench_flipped = 1; }\n&/" "$T"
  sed -i "0,/^#include \"${l}defs.h\"/s//&\nextern int bench_flipped;/" "$T"; grep -q 'bench_flipped = 1' "$T"; grep -q '^extern int bench_flipped' "$T"
done
D="$SRC/src/spicelib/analysis/dctran.c"
sed -i '0,/^            error = CKTtrunc(ckt,&newdelta);/s//            bench_flipped = 0;\n&/; s@^                /\* time point OK  - 630 \*/@                if (bench_flipped) ckt->CKTorder = 1;\n&@; 0,/^int$/s//int bench_flipped = 0;\n\nint/' "$D"
grep -q '^int bench_flipped = 0;' "$D"; grep -q '^            bench_flipped = 0;' "$D"; grep -q 'if (bench_flipped) ckt->CKTorder = 1;' "$D"

# Safety: project files can come from strangers, so the engine must not be able to start a program or read other files.
# Every call that starts one becomes a function that only reports failure, and the models that open files are left out.
cat > "$SRC/src/include/ngspice/bench_no_exec.h" <<'EOF'
#ifndef BENCH_NO_EXEC_H
#define BENCH_NO_EXEC_H
#include <stdio.h>
static inline int bench_no_exec(const char *a, ...) { (void) a; return -1; }
static inline FILE *bench_no_popen(const char *a, const char *b) { (void) a; (void) b; return NULL; }
static inline int bench_no_fork(void) { return -1; }
#endif
EOF
grep -rlE '\b(system|popen|fork|vfork|execl|execlp|execv|execvp)[[:space:]]*\(' "$SRC/src/frontend" --include=*.c | while read -r f; do
  sed -i -E 's/\bsystem[[:space:]]*\(/bench_no_exec(/g; s/\bpopen[[:space:]]*\(/bench_no_popen(/g; s/\bv?fork[[:space:]]*\(/bench_no_fork(/g; s/\bexec(l|lp|v|vp)[[:space:]]*\(/bench_no_exec((const char *) /g; 1i #include "ngspice/bench_no_exec.h"' "$f"
done
# ngspice's own path for systems without popen: `text` in backquotes stays text. Without this it crashes on the missing answer.
sed -i 's/^#ifdef HAVE_POPEN/#if 0/' "$SRC/src/frontend/parser/backq.c"
for m in digital/d_process digital/d_cosim digital/d_source digital/d_state analog/file_source analog/xfer; do sed -i "/^$(basename "$m")\$/d" "$SRC/src/xspice/icm/$(dirname "$m")/modpath.lst"; done

# After a run with coupled lines, ngspice frees its list of nodes but keeps the pointers, so the next run reads freed memory; a second line frees it twice.
CPL="$SRC/src/spicelib/devices/cpl"
echo 'void bench_cpl_forget(void) { ndn_btree = NULL; node_tab = NULL; }' >> "$CPL/cplsetup.c"
sed -i 's/^    nghash_free(memory_table, NULL, my_key_free);/    if (!memory_table) return;\n    { extern void bench_cpl_forget(void); bench_cpl_forget(); }\n&/' "$CPL/cplhash.c"
grep -q 'bench_cpl_forget();' "$CPL/cplhash.c"

# BENCH's own code models.
cp -r "$HERE/models/." "$SRC/src/xspice/icm/xtradev/"
ls "$HERE/models" >> "$SRC/src/xspice/icm/xtradev/modpath.lst"

FLAGS=(--with-ngshared --enable-xspice --disable-debug --disable-osdi --disable-openmp --with-readline=no)
export CFLAGS="-O2 -fPIC"
if [ "$TARGET" != linux ]; then
  case "$TARGET" in arm64) T=aarch64-linux-android;; x86_64) T=x86_64-linux-android;; *) echo "bad target"; exit 1;; esac
  BIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
  export CC="$BIN/$T$API-clang" CXX="$BIN/$T$API-clang++" AR="$BIN/llvm-ar" RANLIB="$BIN/llvm-ranlib" STRIP="$BIN/llvm-strip"
  export BUILD_CC=gcc ac_cv_func_malloc_0_nonnull=yes ac_cv_func_realloc_0_nonnull=yes
  FLAGS+=(--host="$T")
  # Android has pthreads inside libc; an empty libpthread satisfies configure's -lpthread probe.
  mkdir -p "$BLD/stub" && "$AR" rc "$BLD/stub/libpthread.a"
  export LDFLAGS="-L$BLD/stub"
  # Upstream lists the models with the target's own cmpp, which cannot run here; use the build machine's copy.
  sed -i 's#\.\./cmpp/cmpp#../cmpp/build/cmpp#g' "$SRC/src/xspice/icm/GNUmakefile.in"
fi
cd "$BLD"
"$SRC/configure" "${FLAGS[@]}" > configure.log 2>&1 || { tail -30 configure.log; exit 1; }
make -j"${JOBS:-$(nproc)}" > make.log 2>&1 || { grep -E 'error|Error' make.log | head -30; exit 1; }

rm -rf "$OUT"; mkdir -p "$OUT/lib" "$OUT/include/ngspice"
cp -L src/.libs/libngspice.so "$OUT/lib/"
[ "$TARGET" = linux ] && mv "$OUT/lib/libngspice.so" "$OUT/lib/libngspice.so.0" && ln -s libngspice.so.0 "$OUT/lib/libngspice.so"
# Android only unpacks files named lib*.so, so the .cm models are renamed to match.
for cm in src/xspice/icm/*/*.cm; do cp "$cm" "$OUT/lib/libcm_$(basename "$cm" .cm).so"; done
# Nothing that starts a program may be left in any library.
if nm -D --undefined-only "$OUT"/lib/*.so | grep -E ' (system|popen|v?fork|exec[lv][a-z]*|posix_spawnp?)(@|$)'; then echo "The engine could still start programs"; exit 1; fi
# An empty model library links without error and only fails on the device, so check for missing models here.
for so in "$OUT"/lib/libcm_*.so; do
  ! nm -D --undefined-only "$so" | grep -E ' cm_.*_info|udn_' || { echo "$so is missing its models"; exit 1; }
done
cp "$SRC/src/include/ngspice/sharedspice.h" "$OUT/include/ngspice/"
"${STRIP:-strip}" --strip-unneeded "$OUT"/lib/*.so
ls -la "$OUT/lib"
