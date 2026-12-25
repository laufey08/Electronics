// JNI bridge to ngspice. The same source is built for Android and for the desktop tests.
#include <jni.h>
#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <thread>
#include <unordered_map>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>
#include "ngspice/sharedspice.h"
#include "../chips/world.h"

extern "C" { void bench_pause(void); int bench_refresh(double step); extern int bench_steered; }   // from native/bench_live.c

namespace {
std::mutex logLock;
std::string logText;
std::atomic<int> progress{0};     // 0..1000
std::atomic<bool> dead{false};    // ngspice asked to exit: its global state can no longer be trusted
constexpr size_t kMaxLog = 1 << 20;

void addLog(const char* s) {
    std::lock_guard<std::mutex> g(logLock);
    if (logText.size() < kMaxLog) { logText += s; logText += '\n'; }
}
int onChar(char* s, int, void*) { addLog(s); return 0; }
int onStat(char* s, int, void*) {
    // Looks like "tran: 12.3%".
    if (const char* c = strrchr(s, ':')) progress = static_cast<int>(strtod(c + 1, nullptr) * 10);
    return 0;
}
int onExit(int, bool, bool, int, void*) { dead = true; return 0; }

// Live simulation. Every accepted step becomes one record in memory that the app reads: the time as a double, then one float per wanted signal.
// The layout of the first bytes is repeated in Live.kt.
struct Head { int64_t written; double time; double rate; int32_t state, slots, record, capacity; };
constexpr size_t kHead = 4096, kChips = bench::kViews;   // the chips and the other digital parts have their place at the end of the memory
bench::World world; char* views = nullptr; double shown = 0;
Head* live = nullptr;
std::vector<std::string> wanted;
std::vector<int> slotOf;                 // for each vector of ngspice, where it goes, or -1
std::vector<int> looseSlot;              // the same for the pins of chips that are not in the circuit
std::atomic<bool> nudge{false};          // the app has an order waiting
bool paused = false;                     // the run stopped because of the nudge, not because it failed
double paceSim = 0, paceWall = 0, paceRate = -1;

double wall() { return std::chrono::duration<double>(std::chrono::steady_clock::now().time_since_epoch()).count(); }
void nap(double s) { std::this_thread::sleep_for(std::chrono::duration<double>(s)); }

int onSync(double t, double* delta, double, int redo, int, int loc, void*) { if (world.empty()) return 0; if (loc == 0) { world.before(t, delta); return 0; } return world.after(t, delta, redo != 0); }
void show(bool now) { if (views && !world.empty()) { const double w = wall(); const bool all = now || w - shown > 0.03; if (all) shown = w; world.publish(views, all); } }

// Keeps simulated time next to real time. A circuit that is too slow is never made up for by racing afterwards.
void pace(double t) {
    while (!nudge) {
        const double rate = live->rate, now = wall();
        if (rate != paceRate) { paceRate = rate; paceSim = t; paceWall = now; }
        if (rate <= 0) { nap(0.005); continue; }
        const double ahead = (t - paceSim) / rate - (now - paceWall);
        if (ahead < -0.1) { paceSim = t; paceWall = now; return; }
        if (ahead < 0.002) return;
        nap(std::min(ahead, 0.004));
    }
}
int onData(pvecvaluesall d, int, int, void*) {
    if (!live) return 0;
    if (static_cast<int>(slotOf.size()) != d->veccount) {
        std::unordered_map<std::string, int> at; for (size_t i = 0; i < wanted.size(); i++) at[wanted[i]] = static_cast<int>(i);
        slotOf.assign(d->veccount, -1);
        for (int i = 0; i < d->veccount; i++) { std::string n(d->vecsa[i]->name); if (n.size() > 3 && (n[0] == 'V' || n[0] == 'v') && n[1] == '(') n = n.substr(2, n.size() - 3);   // names that begin with a digit
            if (n == "time") slotOf[i] = -2; else if (auto f = at.find(n); f != at.end()) slotOf[i] = f->second; }
        looseSlot.clear(); world.loose([&](const std::string& n, double) { auto f = at.find(n); looseSlot.push_back(f == at.end() ? -1 : f->second); });
    }
    char* rec = reinterpret_cast<char*>(live) + kHead + static_cast<size_t>(live->written % live->capacity) * live->record;
    auto* v = reinterpret_cast<float*>(rec + 8); double t = 0;
    for (int i = 0; i < live->slots; i++) v[i] = NAN;
    for (int i = 0; i < d->veccount; i++) { const int s = slotOf[i]; if (s >= 0) v[s] = static_cast<float>(d->vecsa[i]->creal); else if (s == -2) t = d->vecsa[i]->creal; }
    if (!looseSlot.empty()) { size_t k = 0; world.loose([&](const std::string&, double x) { if (const int s = looseSlot[k++]; s >= 0) v[s] = static_cast<float>(x); }); }
    memcpy(rec, &t, 8); live->time = t; live->state = 1;
    __atomic_store_n(&live->written, live->written + 1, __ATOMIC_RELEASE);
    show(false); pace(t);
    // A breakpoint of a chip stops the time of the whole circuit.
    if (world.held() && !nudge) { show(true); while (!nudge) nap(0.003); }
    if (nudge.exchange(false)) { paused = true; bench_pause(); }
    return 0;
}
int onInit(pvecinfoall, int, void*) { return 0; }
int onBg(bool, int, void*) { return 0; }

std::string str(JNIEnv* e, jstring s) {
    const char* c = e->GetStringUTFChars(s, nullptr);
    std::string r(c); e->ReleaseStringUTFChars(s, c); return r;
}
int command(const std::string& s) {
    std::vector<char> b(s.begin(), s.end()); b.push_back(0);   // ngspice edits the text in place
    return ngSpice_Command(b.data());
}
jobjectArray strings(JNIEnv* e, char** list) {
    int n = 0; while (list && list[n]) n++;
    jobjectArray a = e->NewObjectArray(n, e->FindClass("java/lang/String"), nullptr);
    for (int i = 0; i < n; i++) { jstring s = e->NewStringUTF(list[i]); e->SetObjectArrayElement(a, i, s); e->DeleteLocalRef(s); }
    return a;
}
}  // namespace

#define FN(ret, name) extern "C" JNIEXPORT ret JNICALL Java_bench_sim_NativeSpice_##name

FN(jint, init)(JNIEnv*, jobject) { const int r = ngSpice_Init(onChar, onStat, onExit, onData, onInit, onBg, nullptr); return r ? r : ngSpice_Init_Sync(nullptr, nullptr, onSync, nullptr, nullptr); }
FN(jint, command)(JNIEnv* e, jobject, jstring s) { return command(str(e, s)); }
FN(jint, circuit)(JNIEnv* e, jobject, jobjectArray lines) {
    std::vector<std::string> text; std::vector<char*> ptr;
    for (jsize i = 0, n = e->GetArrayLength(lines); i < n; i++) {
        auto s = static_cast<jstring>(e->GetObjectArrayElement(lines, i)); text.push_back(str(e, s)); e->DeleteLocalRef(s);
    }
    for (auto& t : text) ptr.push_back(t.data());
    ptr.push_back(nullptr);
    return ngSpice_Circ(ptr.data());
}
FN(jobjectArray, plots)(JNIEnv* e, jobject) { return strings(e, ngSpice_AllPlots()); }
FN(jobjectArray, vectors)(JNIEnv* e, jobject, jstring plot) { std::string p = str(e, plot); return strings(e, ngSpice_AllVecs(p.data())); }
// Real vectors come back as n numbers; complex ones as 2n numbers (all real parts, then all imaginary parts).
FN(jdoubleArray, vector)(JNIEnv* e, jobject, jstring name, jbooleanArray complex) {
    std::string n = str(e, name);
    pvector_info v = ngGet_Vec_Info(n.data());
    if (!v || v->v_length <= 0) return nullptr;
    const jsize len = v->v_length; const jboolean cx = v->v_realdata == nullptr;
    e->SetBooleanArrayRegion(complex, 0, 1, &cx);
    jdoubleArray a = e->NewDoubleArray(cx ? 2 * len : len);
    if (!a) return nullptr;
    if (!cx) { e->SetDoubleArrayRegion(a, 0, len, v->v_realdata); return a; }
    std::vector<double> buf(2 * static_cast<size_t>(len));
    for (jsize i = 0; i < len; i++) { buf[i] = v->v_compdata[i].cx_real; buf[len + i] = v->v_compdata[i].cx_imag; }
    e->SetDoubleArrayRegion(a, 0, 2 * len, buf.data());
    return a;
}
FN(jstring, takeLog)(JNIEnv* e, jobject) {
    std::string s; { std::lock_guard<std::mutex> g(logLock); s.swap(logText); }
    for (char& c : s) if (static_cast<unsigned char>(c) > 126) c = '?';   // NewStringUTF aborts on invalid UTF-8
    return e->NewStringUTF(s.c_str());
}
FN(jint, progress)(JNIEnv*, jobject) { return progress; }
FN(jboolean, dead)(JNIEnv*, jobject) { return dead; }

// The live run: open, "tran ...", then for every order: change values, refresh, "resume". All from one thread, except nudge.
FN(void, liveOpen)(JNIEnv* e, jobject, jobject memory, jobjectArray names) {
    wanted.clear(); slotOf.clear(); nudge = false; paused = false; paceRate = -1;
    for (jsize i = 0, n = e->GetArrayLength(names); i < n; i++) { auto s = static_cast<jstring>(e->GetObjectArrayElement(names, i)); wanted.push_back(str(e, s)); e->DeleteLocalRef(s); }
    live = static_cast<Head*>(e->GetDirectBufferAddress(memory));
    live->written = 0; live->time = 0; live->slots = static_cast<int32_t>(wanted.size()); live->record = 8 + 4 * ((live->slots + 1) / 2 * 2);
    live->capacity = static_cast<int32_t>((e->GetDirectBufferCapacity(memory) - kHead - kChips) / live->record);
    views = reinterpret_cast<char*>(live) + e->GetDirectBufferCapacity(memory) - kChips; memset(views, 0, kChips); shown = 0;
}
FN(void, liveNudge)(JNIEnv*, jobject) { nudge = true; }
FN(jboolean, livePaused)(JNIEnv*, jobject) { const bool p = paused; paused = false; return p; }
FN(jint, liveRefresh)(JNIEnv*, jobject, jdouble step) { return bench_refresh(step); }
FN(void, liveClose)(JNIEnv*, jobject) { live = nullptr; views = nullptr; }

// Microcontrollers. All from the thread that runs ngspice, while it is not running.
static std::vector<uint8_t> bytes(JNIEnv* e, jbyteArray a) { std::vector<uint8_t> b(static_cast<size_t>(e->GetArrayLength(a))); e->GetByteArrayRegion(a, 0, static_cast<jsize>(b.size()), reinterpret_cast<jbyte*>(b.data())); return b; }
FN(void, chipsClear)(JNIEnv*, jobject, jboolean keep) { world.clear(keep); bench_steered = 0; }
FN(void, chip)(JNIEnv* e, jobject, jstring ref, jstring info, jdouble hz, jstring spec, jbyteArray flash) { world.add(str(e, ref), str(e, info), hz, str(e, spec), bytes(e, flash)); bench_steered = 1; }
/** Any other digital part: a display, a sensor. */
FN(void, part)(JNIEnv* e, jobject, jstring ref, jstring kind, jstring spec) { world.add(str(e, ref), str(e, kind), str(e, spec)); bench_steered = 1; }
FN(void, pull)(JNIEnv* e, jobject, jstring node, jstring rail, jdouble ohms) { world.pull(str(e, node), str(e, rail), ohms); }
FN(void, chipOrder)(JNIEnv* e, jobject, jstring ref, jstring what, jbyteArray data) { world.order(str(e, ref), str(e, what), bytes(e, data)); show(true); }
/** After a run: what a chip has sent, or null when there is no such chip. */
FN(jbyteArray, chipSaid)(JNIEnv* e, jobject, jint i) { const std::string r = world.refOf(static_cast<size_t>(i)); if (r.empty()) return nullptr; const std::string s = r + "\n" + world.remarks(static_cast<size_t>(i)) + std::string(1, '\0') + world.said(static_cast<size_t>(i)); jbyteArray a = e->NewByteArray(static_cast<jsize>(s.size())); e->SetByteArrayRegion(a, 0, static_cast<jsize>(s.size()), reinterpret_cast<const jbyte*>(s.data())); return a; }
