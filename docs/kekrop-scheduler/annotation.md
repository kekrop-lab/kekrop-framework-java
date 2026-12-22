### SCHEDULER-ANNOTATION-1 — @Every is a method annotation kept in the class file, with the members days, hours, minutes, atHour and atMinute
- **kind:** req

`@Every` (package `org.kekrop.scheduler`) targets methods only and has `CLASS` retention. Its `int` members `days`, `hours` and `minutes` default to `0`; `atHour` and `atMinute` default to `-1`, meaning unset.

### SCHEDULER-ANNOTATION-2 — The period is days plus hours plus minutes and atHour and atMinute anchor the runs to a UTC time of day
- **kind:** req
- **depends:** SCHEDULER-ANNOTATION-1

The members combine: `hours = 1, minutes = 30` is a period of ninety minutes, and `days = 1, hours = 2` is twenty-six hours. `atHour` with `atMinute` unset anchors at minute `0` of that hour. Every time of day is UTC; the system has no time zone and no daylight-saving handling.

### SCHEDULER-ANNOTATION-5 — @Every carries the @KekropTrigger marker
- **kind:** req
- **depends:** SCHEDULER-ANNOTATION-1, API-TRIGGER-6, FRAMEWORK-MATCHING-4, FRAMEWORK-MATCHING-8, SCHEDULER-STRUCTURE-2

`@Every` is meta-annotated `@KekropTrigger`, like every other feature annotation, so a build in which no loaded handler serves it is reported by the engine (FRAMEWORK-MATCHING-8). The marker is compiled against `org.kekrop.api`, which `kekrop-scheduler` already reaches through `kekrop-logger` (SCHEDULER-STRUCTURE-2), so the marker adds no new module dependency.

### SCHEDULER-ANNOTATION-3 — The schedule lives in the annotation only and is never read from configuration
- **kind:** info
- **depends:** SCHEDULER-ANNOTATION-1

The system does not take a job's schedule from a configuration key; changing a schedule is a rebuild.

### SCHEDULER-ANNOTATION-4 — An annotated method must be static, void, parameterless and not private
- **kind:** info
- **depends:** SCHEDULER-ANNOTATION-1, SCHEDULER-REGISTRAR-2

The build-time handler enforces the shape and fails the build otherwise; the registrar it generates invokes the method as a `Runnable` (SCHEDULER-REGISTRAR-2). A job reaches the application's database through the existing static `KekropDatabase.get()`.
