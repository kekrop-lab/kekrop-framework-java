### SCHEDULER-TIMING-1 — A job without an anchor runs immediately on started() and then at a fixed rate
- **kind:** req
- **depends:** SCHEDULER-ANNOTATION-2, SCHEDULER-MODULE-3

Tick N falls at the first run's start plus N times the period, independent of how long any run lasts. The first run (tick 0) starts at once when `started()` starts the job.

### SCHEDULER-TIMING-2 — A job with atHour runs first at the next matching UTC instant, today if it has not passed yet and otherwise tomorrow
- **kind:** req
- **depends:** SCHEDULER-ANNOTATION-2, SCHEDULER-MODULE-3

The anchor is `atHour:atMinute` UTC with `atMinute` read as `0` when unset. The first tick is the first instant, counted from the moment the job starts, at which the UTC time of day equals the anchor: today when that instant is not before the start, tomorrow otherwise. Nothing runs at start.

### SCHEDULER-TIMING-3 — After the first anchored tick the ticks follow at a fixed rate of one period, with no calendar alignment
- **kind:** req
- **depends:** SCHEDULER-TIMING-2, SCHEDULER-TIMING-1

Tick N falls at the first anchored tick plus N times the period (days, hours and minutes added). With only `days` set, a job runs every `days` days at the anchor time of day, whatever the day of the week or month; for `days` greater than `1` the first tick is still the next matching instant, never the next one aligned to a calendar boundary.

### SCHEDULER-TIMING-4 — A tick that falls while the previous run of the same job is still executing is skipped, never queued and never run in parallel
- **kind:** req
- **depends:** SCHEDULER-TIMING-1, SCHEDULER-TIMING-3, SCHEDULER-METRICS-1

At most one run of a job is in progress at any time. Each tick that falls during a run is skipped; the skipped ticks are counted when that run ends (SCHEDULER-METRICS-1). A run that spans several ticks skips each of them. When the run ends the job waits for the next tick of its schedule and does not catch up.

### SCHEDULER-TIMING-5 — Time is read through an internal clock and sleeper seam that is not public API
- **kind:** info
- **depends:** SCHEDULER-TIMING-1

The seam lets a test drive the ticks without wall-clock waits measured in periods. Nothing outside the module can substitute the clock.
