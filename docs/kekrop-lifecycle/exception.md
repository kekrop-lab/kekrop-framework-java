### LIFECYCLE-EXCEPTION-1 — KekropLifecycleException is the SPI's unchecked failure type for every startup and configuration failure
- **kind:** info
- **depends:** FRAMEWORK-EXCEPTIONS-1, LIFECYCLE-DISCOVERY-2, LIFECYCLE-ORDERING-1, LIFECYCLE-ORDERING-4, LIFECYCLE-STARTUP-7, LIFECYCLE-CLASSPATH-2, LIFECYCLE-CONFIG-9, LIFECYCLE-DESCRIPTOR-5, LIFECYCLE-DESCRIPTOR-6

It extends `RuntimeException`, mirroring the engine's `EngineException`: a discovery failure, an ordering cycle, a module that breaks the `KekropModule` contract and a bad configuration are hard failures found while the application starts, none of which a caller can recover from at the call site. It carries the `Kekrop` prefix because it sits on the app-facing runtime surface. It has two constructors: message with a nullable cause, and message alone for a failure the module detects itself (a duplicate module class, a cycle, a collision of config keys). The exact triggers are in LIFECYCLE-DISCOVERY-2, LIFECYCLE-ORDERING-1, LIFECYCLE-ORDERING-4, LIFECYCLE-STARTUP-7, LIFECYCLE-CLASSPATH-2, LIFECYCLE-CONFIG-9, LIFECYCLE-DESCRIPTOR-5 and LIFECYCLE-DESCRIPTOR-6.

### LIFECYCLE-EXCEPTION-2 — KekropMissingRegistryEntryException is a final unchecked exception addressed by construction
- **kind:** req
- **depends:** LIFECYCLE-REGISTRY-4

It extends `RuntimeException` and is `final`. Its single constructor takes the missing type and the asking module's identity and builds a message of the form "Module '<requestedBy>' requested a registry entry of type '<type name>', but the application never put one in before the run."
