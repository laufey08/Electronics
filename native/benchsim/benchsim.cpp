// JNI bridge to ngspice. The same source is built for Android and for the desktop tests.
#include <jni.h>
#include <atomic>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>
#include "ngspice/sharedspice.h"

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
int onData(pvecvaluesall, int, int, void*) { return 0; }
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

FN(jint, init)(JNIEnv*, jobject) { return ngSpice_Init(onChar, onStat, onExit, onData, onInit, onBg, nullptr); }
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
