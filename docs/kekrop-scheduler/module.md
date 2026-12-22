### SCHEDULER-MODULE-1 — The lifecycle module is a KekropModule with the id kekrop-scheduler and no ordering constraint
- **kind:** req
- **depends:** LIFECYCLE-MODULE-1, LIFECYCLE-MODULE-2

`KekropSchedulerModule` implements `KekropModule`, has the id `kekrop-scheduler` and does not override `after()`.

### SCHEDULER-MODULE-2 — init discovers and validates the jobs, logs one line per job with its schedule and starts nothing
- **kind:** req
- **depends:** SCHEDULER-MODULE-1, SCHEDULER-REGISTRAR-1, SCHEDULER-VALIDATION-2, SCHEDULER-VALIDATION-3

`init` collects the descriptors of all registrars, validates them and logs, through `KekropLogger`, one line for each job naming its job id and schedule. Zero jobs is not an error: `init` logs that there are none. `init` starts no thread and runs no job.

### SCHEDULER-MODULE-3 — started() starts every job, each on its own virtual thread
- **kind:** req
- **depends:** SCHEDULER-MODULE-2, SCHEDULER-TIMING-1, SCHEDULER-TIMING-2

`started()` starts the schedule of every validated job, one virtual thread for each job, so the jobs run independently of one another and a long run of one job delays no other job.

### SCHEDULER-MODULE-4 — stopping() starts no new run, waits without a timeout for every run in progress and returns when every job thread has ended
- **kind:** req
- **depends:** SCHEDULER-MODULE-3

From the start of `stopping()` no tick starts a run. A run in progress is neither interrupted nor abandoned: `stopping()` waits for it to finish, with no timeout. A job thread waiting for its next tick ends at once. When `stopping()` returns, no run is in progress and none can start. `stopping()` called when `started()` never ran, failed or ran before, returns at once. `stopping()` is terminal: a `started()` after `stopping()` has begun starts no job and throws nothing.

### SCHEDULER-MODULE-5 — shutdown() has nothing left to do and is safe before init and after stopping()
- **kind:** req
- **depends:** SCHEDULER-MODULE-4

All of the module's work ends in `stopping()`. `shutdown()` returns without effect and throws nothing when called before `init`, after `stopping()` and repeatedly.

### SCHEDULER-MODULE-6 — ready() is true from a successful started() until stopping() begins and false at every other time
- **kind:** req
- **depends:** SCHEDULER-MODULE-3, SCHEDULER-MODULE-4, LIFECYCLE-MODULE-6

`ready()` is `false` between `init` and `started()`, `true` once `started()` has returned normally, also when there are no jobs, and `false` again from the moment `stopping()` begins, for good: a `started()` after that leaves it `false`. It reads no state beyond its own, never throws and may be called from any thread.

### SCHEDULER-MODULE-7 — Through KekropLifecycle no run starts before every module's init is done and none is in progress or starts after stopping() returned
- **kind:** req
- **depends:** SCHEDULER-MODULE-3, SCHEDULER-MODULE-4, LIFECYCLE-STARTUP-6, LIFECYCLE-STARTUP-22

Jobs start in `started()`, which runs after the `init` of every module (LIFECYCLE-STARTUP-6), so a job finds the resources of every module ready. They end in `stopping()`, which runs on every module before any `shutdown()` (LIFECYCLE-STARTUP-22), so a job never meets a module that has already released its resources, the database included.

### SCHEDULER-MODULE-8 — Every node runs every job and the scheduler takes no cluster-wide lock
- **kind:** info
- **depends:** SCHEDULER-MODULE-3

Two application instances both run each job. A job that must not run twice at once across instances guards itself.
