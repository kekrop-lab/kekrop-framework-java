### REFERENCE-FAILURE-1 — A duplicate key across enums fails the load naming the key, the collection and both constants
- **kind:** req
- **depends:** REFERENCE-ORDERING-3, REFERENCE-ORDERING-2

The `KekropReferenceException` message holds the key, the collection's interface name, and both constants with their enum classes (`<enum class>.<constant>`), and says that keys must be unique across every enum contributing to one collection. The two constants named do not depend on registration order (REFERENCE-ORDERING-2).

### REFERENCE-FAILURE-2 — Two constants of one enum sharing a key are a duplicate too
- **kind:** req
- **depends:** REFERENCE-FAILURE-1

The failure names both constants of that one enum.

### REFERENCE-FAILURE-3 — A null key fails the load naming the constant
- **kind:** req
- **depends:** REFERENCE-CONTRACT-2

`KekropReferenceException` whose message names `<enum class>.<constant>` and says that its `key()` returned null.

### REFERENCE-FAILURE-4 — Keys of unrelated types in one collection fail with a named message, not a bare ClassCastException
- **kind:** req

Two enums under one generic interface with unrelated key types (for example `Mixed<String>` and `Mixed<Integer>`) fail the load with a `KekropReferenceException` that says the collection "mixes keys of unrelated types", names the collection, the key and the constant, and carries the `ClassCastException` as its cause.

### REFERENCE-FAILURE-5 — A registration naming a class that is not an enum fails the load naming it
- **kind:** req
- **depends:** REFERENCE-CONTRACT-5

`KekropReferenceException` naming the class and saying that `@ReferenceData` applies to enums only.

### REFERENCE-FAILURE-6 — A registration naming an enum that does not implement KekropReference fails the load naming it
- **kind:** req
- **depends:** REFERENCE-CONTRACT-5

`KekropReferenceException` naming the enum and saying that it does not implement `KekropReference`, directly or through an application interface.

### REFERENCE-FAILURE-7 — An enum implementing KekropReference directly and no application interface fails the load naming it
- **kind:** req
- **depends:** REFERENCE-HANDLER-PLACEMENT-5

`KekropReferenceException` naming the enum: the collection is identified by an application interface extending `KekropReference`, so there is none to register the enum under. The handler reports the same case at build time (REFERENCE-HANDLER-PLACEMENT-5).

### REFERENCE-FAILURE-8 — A failed ServiceLoader discovery fails the load naming the SPI and carrying the cause
- **kind:** req

A `ServiceConfigurationError` (a malformed or unloadable `META-INF/services` entry) is wrapped in a `KekropReferenceException` whose message names `org.kekrop.reference.ReferenceRegistration` and the error's message, with the error as its cause, instead of leaking a bare `Error`.

### REFERENCE-FAILURE-9 — KekropReferenceException is unchecked and its message names the violated rule and the involved constants or classes
- **kind:** info
- **depends:** REFERENCE-FAILURE-1, REFERENCE-LOADING-3

It signals a broken build or registration, not a condition a caller can recover from. The load is not cached on failure (REFERENCE-LOADING-3).
