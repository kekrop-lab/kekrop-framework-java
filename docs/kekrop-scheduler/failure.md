### SCHEDULER-FAILURE-1 — An Exception thrown by a run is logged at warning with the job id, counted as a failure, and the next tick follows the schedule
- **kind:** req
- **depends:** SCHEDULER-TIMING-1, SCHEDULER-TIMING-3, SCHEDULER-METRICS-1, FRAMEWORK-LOGGING-1

The warning is logged through `KekropLogger`, carries the job id and the exception, and ends that run. The tick that follows is not delayed or dropped by the failure. A run that leaves the thread's interrupt flag set, successful or not, neither ends nor delays the job: the flag is cleared after every run, and only `stopping()` ends a job thread.

### SCHEDULER-FAILURE-2 — One job's failure or long run never affects another job
- **kind:** req
- **depends:** SCHEDULER-FAILURE-1, SCHEDULER-MODULE-3

A job that throws, runs long or skips ticks changes neither the timing nor the outcome of any other job.

### SCHEDULER-FAILURE-3 — An Error thrown by a run is not caught: that job ends and the other jobs and stopping() are unaffected
- **kind:** req
- **depends:** SCHEDULER-FAILURE-1, SCHEDULER-MODULE-4

A `java.lang.Error` leaves the run uncaught and ends the job's thread, so that job runs no more; the thread's uncaught-exception handler logs one `SEVERE` line naming the job id and the error, and the `Error` is not caught. The other jobs keep their schedules, and `stopping()` does not wait for the ended job.
