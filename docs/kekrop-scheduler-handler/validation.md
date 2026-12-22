### SCHEDULER-HANDLER-VALIDATION-1 — A rule violation on an @Every method fails the build with an EngineException naming the class, the method and the broken rule
- **kind:** req
- **depends:** SCHEDULER-ANNOTATION-4, SCHEDULER-VALIDATION-1

Every method carrying `@Every` is checked by the rules below. A violation throws `EngineException` whose message holds the declaring class's binary name (a nested class with its `$` separator), the method name and the text of the rule broken. All methods of the class are checked before anything is generated; when several are invalid, the one first in declaration order is reported. A class holding an invalid `@Every` method gets no registrar and no job class.

### SCHEDULER-HANDLER-VALIDATION-2 — An @Every method that is not static is a build error
- **kind:** req
- **depends:** SCHEDULER-HANDLER-VALIDATION-1

The generated `Runnable` invokes the method without an instance, so an instance method fails the build.

### SCHEDULER-HANDLER-VALIDATION-3 — An @Every method that does not return void is a build error
- **kind:** req
- **depends:** SCHEDULER-HANDLER-VALIDATION-1

A method with any return type other than `void`, primitive or reference, fails the build.

### SCHEDULER-HANDLER-VALIDATION-4 — An @Every method that takes parameters is a build error
- **kind:** req
- **depends:** SCHEDULER-HANDLER-VALIDATION-1

A method with one or more parameters fails the build.

### SCHEDULER-HANDLER-VALIDATION-5 — A private @Every method is a build error and any other access level is accepted
- **kind:** req
- **depends:** SCHEDULER-HANDLER-VALIDATION-1

The generated registrar is a separate class and cannot call a private method. A public, protected or package-private static void parameterless method passes this rule.

### SCHEDULER-HANDLER-VALIDATION-6 — days, hours and minutes all 0 is a build error
- **kind:** req
- **depends:** SCHEDULER-HANDLER-VALIDATION-1, SCHEDULER-VALIDATION-1

An `@Every` without a positive period, including a bare `@Every` with every member at its default, fails the build.

### SCHEDULER-HANDLER-VALIDATION-7 — A negative days, hours or minutes is a build error
- **kind:** req
- **depends:** SCHEDULER-HANDLER-VALIDATION-1, SCHEDULER-VALIDATION-1

Any one of the three below `0` fails the build, also when another of them is positive.

### SCHEDULER-HANDLER-VALIDATION-8 — atHour set without days greater than 0 is a build error
- **kind:** req
- **depends:** SCHEDULER-HANDLER-VALIDATION-1, SCHEDULER-VALIDATION-1

`atHour` anchors a time of day, which is meaningful only for a period of whole days; `atHour` with `days` equal to `0` fails the build even when `hours` or `minutes` is positive.

### SCHEDULER-HANDLER-VALIDATION-9 — atHour outside 0 to 23 is a build error
- **kind:** req
- **depends:** SCHEDULER-HANDLER-VALIDATION-1, SCHEDULER-VALIDATION-1

A set `atHour` below `0` other than the unset value `-1`, or above `23`, fails the build. `0` and `23` pass.

### SCHEDULER-HANDLER-VALIDATION-10 — atMinute set without atHour is a build error
- **kind:** req
- **depends:** SCHEDULER-HANDLER-VALIDATION-1, SCHEDULER-VALIDATION-1

`atMinute` is allowed only together with a set `atHour`; otherwise the build fails.

### SCHEDULER-HANDLER-VALIDATION-11 — atMinute outside 0 to 59 is a build error
- **kind:** req
- **depends:** SCHEDULER-HANDLER-VALIDATION-1, SCHEDULER-VALIDATION-1

A set `atMinute` below `0` other than the unset value `-1`, or above `59`, fails the build. `0` and `59` pass.

### SCHEDULER-HANDLER-VALIDATION-12 — A valid schedule is accepted, including every allowed combination
- **kind:** req
- **depends:** SCHEDULER-HANDLER-VALIDATION-1, SCHEDULER-ANNOTATION-2

A period of only `days`, only `hours` or only `minutes`, a mixed period, `days` with `atHour`, and `days` with `atHour` and `atMinute` all build without error.

### SCHEDULER-HANDLER-VALIDATION-13 — A static @Every method of an interface, an enum or an annotation type is not seen by the handler and fails the build
- **kind:** info
- **depends:** SCHEDULER-HANDLER-DISCOVERY-1, ENGINE-UNMODELLED-1

The model does not represent the concrete members of an interface, an enum or an annotation type, so the engine never offers such a method to any handler: it is neither checked nor registered, and nothing is generated for it. A build that carries `@Every` on such a method fails as ENGINE-UNMODELLED-1 states, and the handler is never reached.
