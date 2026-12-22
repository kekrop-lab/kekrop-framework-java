### FRAMEWORK-RELEASE-1 — A release action is a feature-agnostic extension point beside Handler and Context
- **kind:** info
- **depends:** ENGINE-STRUCTURE-8, ENGINE-RELEASE-1, FRAMEWORK-ORDERING-1

`ReleaseAction` (in `kekrop-engine`) is a handler-contributed step run once, deliberately, at a consumer's own release step. `ReleaseActionLoader` discovers implementations with `ServiceLoader` from a caller-supplied class loader, mirroring `HandlerLoader`. The engine has no opinion about what an action does. A feature's heavy `*-handler` module contributes one the same way it contributes a `Handler` (an `@AutoService`-generated `META-INF/services` entry).

### FRAMEWORK-RELEASE-2 — A release action never runs inside an engine run and is never bound to a lifecycle phase
- **kind:** info
- **depends:** FRAMEWORK-RELEASE-1, MAVEN-PLUGIN-RELEASE-1

An action receives a `ReleaseActionContext` (`projectBaseDir`, `resourcesDir`, `projectVersion`) and never a `Context`. `kekrop-maven-plugin` invokes all discovered actions from its `seal-schema-changes` goal, run by hand once in the release step (`mvn kekrop:seal-schema-changes`); a build must not rewrite the source tree. An action signals refusal by throwing an unchecked exception and must not have written anything durable before it throws.
