
/* BENCH: lets the live simulation pause at the next accepted step, and makes changed part values count at once. Appended to sharedspice.c by build-ngspice.sh. */
#include "ngspice/cktdefs.h"
IMPEXP void bench_pause(void) { ft_intrpt = TRUE; }
IMPEXP int bench_refresh(double step)
{
    CKTcircuit *ckt = ft_curckt ? ft_curckt->ci_ckt : NULL;
    int error;
    if (!ckt) return 1;
    error = CKTtemp(ckt);
    /* After a sudden change the past says little about the future: go on with a small, first-order step. */
    ckt->CKTorder = 1;
    if (step > 0 && step < ckt->CKTdelta) ckt->CKTdelta = step;
    return error;
}

/* For the chips of native/chips/world.cpp, which change resistors between two steps. */
#include "spicelib/devices/res/resdefs.h"
static CKTcircuit *bench_ckt(void) { return ft_curckt ? ft_curckt->ci_ckt : NULL; }
IMPEXP double bench_time(void) { CKTcircuit *c = bench_ckt(); return c ? c->CKTtime : -1; }
IMPEXP int bench_node(const char *name)
{
    CKTcircuit *c = bench_ckt(); CKTnode *n;
    if (!c || strcmp(name, "0") == 0) return 0;
    for (n = c->CKTnodes; n; n = n->next) if (n->name && strcmp((const char *) n->name, name) == 0) return n->number;
    return 0;
}
IMPEXP double bench_volts(int node) { CKTcircuit *c = bench_ckt(); return c && node > 0 ? c->CKTrhsOld[node] : 0; }
IMPEXP void *bench_resistor(const char *name)
{
    CKTcircuit *c = bench_ckt(); GENmodel *m; GENinstance *i; int type = INPtypelook("Resistor");
    if (!c || type < 0) return NULL;
    for (m = c->CKThead[type]; m; m = m->GENnextModel) for (i = m->GENinstances; i; i = i->GENnextInstance) if (strcmp((const char *) i->GENname, name) == 0) return i;
    return NULL;
}
IMPEXP void bench_set(void *r, double ohms) { RESinstance *i = (RESinstance *) r; i->RESresist = ohms; i->RESconduct = i->RESm / ohms; i->RESacResist = ohms; i->RESacConduct = i->RESconduct; }
IMPEXP void bench_first_order(void) { CKTcircuit *c = bench_ckt(); if (c) c->CKTorder = 1; }

/* What sharedsync() does when nobody outside takes part. */
int bench_no_sync(double *time, double *delta, double olddelta, double finalt, double delmin, int redostep, int *rejected, int loc)
{
    (void) delta; (void) finalt; (void) delmin; (void) loc;
    if (!redostep) return 0;
    *time -= olddelta; (*rejected)++; return 1;
}
