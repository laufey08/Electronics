// Run-1 experiment: proves the engine is right, that code models load, that save-none runs stay flat
// in memory, and that EXTERNAL sources change mid-run. Prints PASS/FAIL lines; exit code = failures.
#include "ngspice/sharedspice.h"
#include <atomic>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <dlfcn.h>
#include <string>
#include <vector>
#include <unistd.h>
static int fails = 0;
static void check(const char* n, bool ok, double v) { printf("%s %s (%g)\n", ok ? "PASS" : "FAIL", n, v); fails += !ok; }
static int onChar(char* s, int, void*) { if (strstr(s, "rror")) printf("  ng: %s\n", s); return 0; }
static int onStat(char*, int, void*) { return 0; }
static int onExit(int st, bool, bool, int, void*) { printf("ngspice asked to exit %d\n", st); _exit(99); }
static double knob = 1.0, vEarly = 0, vLate = 0; static long samples = 0;
static int onData(pvecvaluesall d, int, int, void*) {
  double t = 0, v = 0;
  for (int i = 0; i < d->veccount; i++) {
    if (!strcmp(d->vecsa[i]->name, "time")) t = d->vecsa[i]->creal;
    if (!strcmp(d->vecsa[i]->name, "out")) v = d->vecsa[i]->creal;
  }
  samples++;
  if (t > 0.4 && t < 0.5) vEarly = v;
  if (t > 0.5) knob = 3.0;
  if (t > 0.9) vLate = v;
  return 0;
}
static int onInit(pvecinfoall, int, void*) { return 0; }
static int onBg(bool, int, void*) { return 0; }
static int onV(double* v, double, char*, int, void*) { *v = knob; return 0; }
static int onI(double* v, double, char*, int, void*) { *v = 0; return 0; }
static int onSync(double, double*, double, int, int, int, void*) { return 0; }
static void circ(std::vector<const char*> l) { l.push_back(nullptr); ngSpice_Circ(const_cast<char**>(l.data())); }
static double meas(const char* n) { auto* v = ngGet_Vec_Info(const_cast<char*>(n)); return v && v->v_length ? (v->v_realdata ? v->v_realdata[v->v_length - 1] : v->v_compdata[v->v_length - 1].cx_real) : NAN; }
static long rssKb() { long a, b = 0; FILE* f = fopen("/proc/self/statm", "r"); if (fscanf(f, "%ld %ld", &a, &b) != 2) b = 0; fclose(f); return b * sysconf(_SC_PAGESIZE) / 1024; }
int main(int argc, char** argv) {
  setvbuf(stdout, nullptr, _IONBF, 0);
  ngSpice_Init(onChar, onStat, onExit, onData, onInit, onBg, nullptr);
  ngSpice_Init_Sync(onV, onI, onSync, nullptr, nullptr);
  char cmd[256];
  circ({"rc", "v1 in 0 dc 0 ac 1 pulse(0 1 0 1n 1n 1 2)", "r1 in out 1k", "c1 out 0 1u", ".end"});
  strcpy(cmd, "ac dec 200 1 100k"); ngSpice_Command(cmd);
  strcpy(cmd, "meas ac fc when vdb(out)=-3.0103"); ngSpice_Command(cmd);
  check("RC cutoff 159.15 Hz", fabs(meas("fc") - 159.155) < 1, meas("fc"));
  strcpy(cmd, "tran 1u 5m"); ngSpice_Command(cmd);
  strcpy(cmd, "meas tran v1ms find v(out) at=1m"); ngSpice_Command(cmd);
  check("RC 63.2% at 1 ms", fabs(meas("v1ms") - 0.63212) < 0.002, meas("v1ms"));
  if (argc > 1) {
    snprintf(cmd, sizeof cmd, "codemodel %s/libcm_digital.so", argv[1]); ngSpice_Command(cmd);
    circ({"dig", "va a 0 5", "vb b 0 5", "aa [a b] [da db] ad", "an [da db] dy nd", "ay [dy] [y] dv", "r y 0 10k",
          ".model ad adc_bridge(in_low=1.5 in_high=3.5)", ".model nd d_nand(rise_delay=9n fall_delay=9n)", ".model dv dac_bridge(out_low=0 out_high=5)", ".end"});
    strcpy(cmd, "op"); ngSpice_Command(cmd);
    check("XSPICE NAND(1,1)=0", fabs(meas("y")) < 0.01, meas("y"));
  }
  circ({"live", "vk k 0 dc 0 external", "r1 k out 1k", "c1 out 0 1u", ".end"});
  strcpy(cmd, "set no_mem_check"); ngSpice_Command(cmd);
  strcpy(cmd, "save none"); ngSpice_Command(cmd);
  strcpy(cmd, "tran 1u 1 0 5u"); long before = rssKb(); samples = 0; ngSpice_Command(cmd);
  check("knob before change = 1 V", fabs(vEarly - 1) < 0.01, vEarly);
  check("knob after change = 3 V", fabs(vLate - 3) < 0.01, vLate);
  check("live samples", samples > 100000, samples);
  check("memory growth < 2 MB", rssKb() - before < 2048, rssKb() - before);
  return fails;
}
