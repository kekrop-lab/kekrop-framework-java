### SCHEDULER-VALIDATION-1 — A descriptor is valid only when it has a positive period, no negative member and a consistent anchor
- **kind:** req
- **depends:** SCHEDULER-ANNOTATION-2

The rules: at least one of `days`, `hours` and `minutes` is greater than `0` and none is negative; `atHour`, when set, is `0` to `23` and is allowed only when `days` is greater than `0`; `atMinute`, when set, is `0` to `59` and is allowed only when `atHour` is set. A descriptor with a blank job id or without a `Runnable` is invalid too. The same rules are documented on `@Every` and checked at build time by the handler; the runtime check below does not rely on that.

### SCHEDULER-VALIDATION-2 — init fails startup with a KekropLifecycleException naming the job id and the rule when a descriptor is invalid
- **kind:** req
- **depends:** SCHEDULER-VALIDATION-1, SCHEDULER-REGISTRAR-1, LIFECYCLE-EXCEPTION-1

The check applies to every descriptor of every registrar, hand-written or generated, because a registrar is a trust boundary. The exception message contains the job id and states the broken rule. No job is started.

### SCHEDULER-VALIDATION-3 — init fails startup with a KekropLifecycleException naming the job id when two descriptors share it
- **kind:** req
- **depends:** SCHEDULER-REGISTRAR-1, LIFECYCLE-EXCEPTION-1

Two descriptors with the same job id fail `init` whether they come from one registrar or from two. The message contains the duplicated job id. No job is started.
