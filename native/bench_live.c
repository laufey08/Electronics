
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
