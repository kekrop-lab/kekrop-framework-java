### SCHEDULER-E2E-LIFECYCLE-1 — No job run is observed before every module's init has completed
- **kind:** req
- **depends:** SCHEDULER-E2E-MECHANISM-5, SCHEDULER-E2E-DISCOVERY-1, SCHEDULER-MODULE-2, SCHEDULER-MODULE-3, SCHEDULER-MODULE-7, LIFECYCLE-STARTUP-6

A test `KekropModule` in the application records the moment each of its `init`, `started()`, `stopping()` and `shutdown()` returns, and the job records the start and end of every run on the same monotonic clock. The sandbox discovers exactly two modules, the test module (started first) and the scheduler. In the run of the built application the first run of every job starts after the test module's `init` has returned and after the scheduler's `init`, whose moment is that of its last per-job log line (`init` logs one line per job at its end, SCHEDULER-MODULE-2). The scheduler runs jobs only from `started()` (SCHEDULER-MODULE-3), so the observed order is init of all modules, then the first run.

### SCHEDULER-E2E-LIFECYCLE-2 — No job run is in progress or starts after the scheduler's stopping() returned, so none overlaps any shutdown()
- **kind:** req
- **depends:** SCHEDULER-E2E-LIFECYCLE-1, SCHEDULER-MODULE-4, SCHEDULER-MODULE-7, LIFECYCLE-STARTUP-22

The sandbox job is slow enough to be still running when the application's handle is shut down, and the suite shuts the application down while that run is in progress. While that run is in progress the shutdown does not return and the test module's `shutdown()` has not run. Once the run is released the recorded moments show that every run ended, and none started, no later than the test module's `stopping()` (the test module starts first, so it stops after the scheduler's `stopping()` has returned), and that the test module's `shutdown()` moment is later than the end of every run. The run in progress is neither interrupted nor abandoned (SCHEDULER-MODULE-4): it ends normally and is recorded as finished. After the application has stopped, the record holds no run start or end later than that `shutdown()`.
