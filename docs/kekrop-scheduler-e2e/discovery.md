### SCHEDULER-E2E-DISCOVERY-1 — An @Every(minutes = 1) job of the built application is found with no hand-written services file and runs immediately after startup
- **kind:** req
- **depends:** SCHEDULER-E2E-MECHANISM-3, SCHEDULER-E2E-MECHANISM-5, SCHEDULER-E2E-MECHANISM-6, SCHEDULER-TIMING-1, SCHEDULER-REGISTRAR-1, SCHEDULER-HANDLER-DISCOVERY-1, MAVEN-PLUGIN-REGISTRAR-10, SCHEDULER-MODULE-2, SCHEDULER-REGISTRAR-2

After the real build, the application's output holds a generated registrar and `META-INF/services/org.kekrop.scheduler.KekropJobRegistrar` listing it, written by the plugin (the sandbox source tree holds neither). A `KekropLifecycle.start` of the built application runs the job `@Every(minutes = 1)` with no further step: the suite observes a first run, recorded by the job itself, shortly after `start` returns and long before one period has passed. The job id in the recorded run is `<declaring class binary name>#<method name>` (SCHEDULER-REGISTRAR-2).
