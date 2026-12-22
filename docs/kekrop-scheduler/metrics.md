### SCHEDULER-METRICS-1 — scheduler.runs counts one verdict per tick, tagged job and outcome success, failure or skipped
- **kind:** req
- **depends:** SCHEDULER-TIMING-4, SCHEDULER-FAILURE-1

The counter `scheduler.runs` is incremented once when a run ends normally (`outcome=success`), once when it throws an `Exception` (`outcome=failure`) and once for each tick skipped because the previous run was still executing (`outcome=skipped`, incremented when that run ends). A run that ends with an `Error` increments nothing. The tags are `job=<job id>` and `outcome`.

### SCHEDULER-METRICS-2 — The timer scheduler.run records the duration of each run that ends normally or with an Exception and nothing for a skipped tick
- **kind:** req
- **depends:** SCHEDULER-METRICS-1, METRICS-API-14

One duration, tagged `job=<job id>`, is recorded per run from its start to its end, for `success` and for `failure`. A skipped tick has no run and records nothing.

### SCHEDULER-METRICS-3 — The scheduler records every metric through KekropMetrics and no Micrometer type appears in the module
- **kind:** info
- **depends:** METRICS-API-1, METRICS-TAGS-3, SCHEDULER-STRUCTURE-2

The job id is a bounded tag value: it comes from the application's own annotated methods, never from user input (METRICS-TAGS-3). The metric names are the contract an operator alerts on.
