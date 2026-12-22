### REFERENCE-HANDLER-SERVICES-1 — One services entry lists every generated registration exactly once, sorted, one per line
- **kind:** req
- **depends:** REFERENCE-HANDLER-GENERATION-1, REFERENCE-CONTRACT-6

The resource `META-INF/services/org.kekrop.reference.ReferenceRegistration` holds the binary names of the registrations generated in the run, in sorted order, each followed by a line feed, independent of scan order. The handler writes it itself, not the plugin.

### REFERENCE-HANDLER-SERVICES-2 — ServiceLoader, reading the generated entry, discovers a registration per enum
- **kind:** req
- **depends:** REFERENCE-HANDLER-SERVICES-1

Loading `ReferenceRegistration` from a class loader over the build output yields one registration per `@ReferenceData` enum, and each names its enum.

### REFERENCE-HANDLER-SERVICES-3 — A build with no @ReferenceData class writes neither a registration nor a services file
- **kind:** req
- **depends:** REFERENCE-HANDLER-SERVICES-1

An empty file would be noise, and a module without reference data stays byte-identical to before.

### REFERENCE-HANDLER-SERVICES-4 — A second run over the same output succeeds and reproduces the same services entry
- **kind:** req
- **depends:** REFERENCE-HANDLER-SERVICES-1, ENGINE-MANIFEST-2

No clean is needed between runs: the engine's generated-output manifest covers the registered resource and the generated classes.

### REFERENCE-HANDLER-SERVICES-5 — The services entry is registered once from runComplete because registerResource rejects a second registration of a path
- **kind:** info
- **depends:** ENGINE-RESOURCE-3, ENGINE-RESOURCE-9, ENGINE-RUNCOMPLETE-4

The aggregate is assembled as state on the handler instance (created once per run, ENGINE-RESOURCE-9) and registered exactly once from `runComplete`, with whole-build visibility. The state is cleared after registering, so an instance reused for a further run can never register the same path again.
