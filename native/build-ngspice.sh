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
# An empty model library links without error and only fails on the device, so check for missing models here.
for so in "$OUT"/lib/libcm_*.so; do
  ! nm -D --undefined-only "$so" | grep -E ' cm_.*_info|udn_' || { echo "$so is missing its models"; exit 1; }
done
cp "$SRC/src/include/ngspice/sharedspice.h" "$OUT/include/ngspice/"
"${STRIP:-strip}" --strip-unneeded "$OUT"/lib/*.so
ls -la "$OUT/lib"
