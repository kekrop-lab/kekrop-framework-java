### SCHEDULER-HANDLER-TESTING-1 — Generated code is proven by verifying it with ClassFile.verify, loading it and invoking it
- **kind:** info
- **depends:** WEB-HANDLER-TESTING-1

Every generator test builds the registrar to real bytecode, runs the shared verification helper over `ClassFile.verify` before the class is loaded, then loads it, calls `register` on a real `KekropJobBuilder` and checks the descriptors and that the `Runnable` runs the annotated method. The build-time checks are tested through the handler over a real engine run or a stub `Context`, asserting the `EngineException` message.
