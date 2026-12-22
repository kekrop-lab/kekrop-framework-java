### SCHEDULER-E2E-FAILURE-1 — A throwing job is logged with its job id and the application keeps running
- **kind:** req
- **depends:** SCHEDULER-E2E-DISCOVERY-1, SCHEDULER-FAILURE-1, SCHEDULER-FAILURE-2, SCHEDULER-MODULE-6, FRAMEWORK-LOGGING-1, LOGGER-FACADE-3

The sandbox declares a job whose method throws an `Exception` on every run, beside a job that does not throw. The suite captures the log output of the sandbox through a `java.util.logging` handler (the sandbox has neither SLF4J nor Log4j2 on its classpath, so the facade writes to `java.util.logging`) and finds a `WARNING` record that names the throwing job's id and carries the thrown exception. After that run the application is still running: the scheduler module is `ready()`, and the job that does not throw has its recorded run.

### SCHEDULER-E2E-FAILURE-2 — The scheduler.runs counter with outcome=failure for the throwing job is visible in KekropMetrics.scrape()
- **kind:** req
- **depends:** SCHEDULER-E2E-FAILURE-1, SCHEDULER-METRICS-1, METRICS-SCRAPE-1, METRICS-SCRAPE-6

After the failing run `KekropMetrics.scrape()` holds a line of the counter `scheduler_runs_total` (METRICS-SCRAPE-1) tagged `job` equal to the throwing job's id and `outcome="failure"` with a value of at least 1. The job that does not throw has an `outcome="success"` line with a value of at least 1, and its `outcome="failure"` series, which the scrape exposes, reads 0.0.
