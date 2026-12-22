### LOGGER-ANNOTATION-1 — @Loggable has CLASS retention
- **kind:** req

The annotation is declared `@Retention(RetentionPolicy.CLASS)`, explicitly: it is recorded in the class file so the build-time handler can read it through the Class-File API, and it is not visible to reflection at runtime.

### LOGGER-ANNOTATION-2 — @Loggable is applicable to methods only and is a Kekrop trigger
- **kind:** req
- **depends:** FRAMEWORK-MATCHING-4, LOGGER-HANDLER-REJECTION-3

The annotation is declared `@Target({ElementType.METHOD})` and carries the `@KekropTrigger` meta-annotation, which designates it as a build-time codegen trigger. Placing it on a constructor, field or type is a javac error in the user's own project, so a constructor never reaches the handler (LOGGER-HANDLER-REJECTION-3).

### LOGGER-ANNOTATION-3 — @Loggable has four optional parameters with fixed defaults
- **kind:** req

`args` (boolean, default `false`): include the argument values in the entry log. `duration` (boolean, default `true`): measure and log the elapsed time on exit. `result` (boolean, default `false`): log the return value. `level` (`LogLevel`, default `LogLevel.INFO`): the level of the generated log statements.

### LOGGER-ANNOTATION-4 — The annotation carries no runtime behaviour of its own
- **kind:** info
- **depends:** LOGGER-ANNOTATION-2

Nothing happens at runtime unless the `LoggableHandler` processed the class at build time: the handler injects a static `KekropLogger` and wraps the annotated method's body. Without the handler the annotation is inert.
