### SCHEDULER-E2E-FAILFAST-1 — An @Every with atMinute and no atHour fails the real build with the handler's error naming the class and the method
- **kind:** req
- **depends:** SCHEDULER-E2E-MECHANISM-3, SCHEDULER-HANDLER-VALIDATION-1, SCHEDULER-HANDLER-VALIDATION-10

The `invalid-every` sandbox declares a job method with `@Every(minutes = 1, atMinute = 30)` and no `atHour`. The build fails at the plugin's `generate` goal and its `build.log` contains the `EngineException` message of the handler: the declaring class's binary name, the method name, and the text that `atMinute` is allowed only together with `atHour`. The sandbox's output holds no registrar and no services file for the class.
