### REFERENCE-TESTING-1 — The runtime is covered by unit tests over hand-registered registrations
- **kind:** info
- **depends:** REFERENCE-HANDLER-TESTING-2

Nothing is mocked: the unit tests register enums by hand in place of the generated registrations. The end-to-end oracle is the invoker sandbox of kekrop-reference-handler (REFERENCE-HANDLER-TESTING-2).

### REFERENCE-TESTING-3 — The end-to-end oracle of the feature lives in the handler module's invoker sandbox
- **kind:** info
- **depends:** REFERENCE-HANDLER-TESTING-2

The runtime is proven against registrations the real handler generated, in separately built modules, by `kekrop-reference-handler`'s `src/it` sandbox, not by this module's own tests.
