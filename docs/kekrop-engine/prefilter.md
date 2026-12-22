### ENGINE-PREFILTER-1 — The probe is a conservative pre-filter, not the matcher
- **kind:** info
- **depends:** BYTECODE-PROBES-1, FRAMEWORK-MATCHING-7

`AnnotationScanner` selects a class through `AnnotationProbe`, which harvests annotation names at every declaration site (class, field, method, parameter, record component), wider than the class-level and method-level handler matching of `KekropEngine`. The filter therefore never produces a false skip. A class can pass the probe (a handled annotation only on a field) yet match no handler, so `process` keeps its `matching.isEmpty()` check: that class is a no-op and is not even registered in the world.

### ENGINE-PREFILTER-2 — A class is selected when its annotation names intersect the handled names
- **kind:** req
- **depends:** ENGINE-PREFILTER-1, FRAMEWORK-MATCHING-5

`AnnotationScanner.carriesHandledAnnotation` is true iff at least one annotation fully-qualified name present at any declaration site of the class is in the handled set. The decision is by name only and never classloads the user's annotation. A handled annotation on a field selects the class; an unrelated handled set does not.

### ENGINE-PREFILTER-3 — An empty handled set selects nothing
- **kind:** req
- **depends:** ENGINE-PREFILTER-2, FRAMEWORK-MATCHING-5

With no handlers the handled set is empty, the intersection is always empty, `carriesHandledAnnotation` is always false, and no class is ever read into the model.

### ENGINE-PREFILTER-4 — The scanner copies the handled set it is given
- **kind:** req
- **depends:** ENGINE-PREFILTER-2

`AnnotationScanner` takes a defensive copy of the handled-annotation names, so later mutation of the argument cannot change its decisions.

### ENGINE-PREFILTER-5 — The handled set comes from the chain and a class is scanned only once
- **kind:** info
- **depends:** ENGINE-PREFILTER-1

`run` builds one `AnnotationScanner` per run from `HandlerChain.handledAnnotationNames()` rather than re-deriving the names from the handler list. The class is scanned once with `annotationNames(byte[])`, and the result serves both the selection (`carriesHandledAnnotation(Set)`) and the unhandled-trigger diagnostic.

### ENGINE-PREFILTER-6 — A class malformed below the probe level fails the run naming the file
- **kind:** req
- **depends:** ENGINE-PREFILTER-1, FRAMEWORK-MATCHING-5

A class malformed anywhere the probe parses (bad constant pool, unsupported version, a corrupt method body) makes `AnnotationProbe` throw `BytecodeException`, and `run` wraps it as `EngineException("failed to scan class <file> for annotations", e)`. It is the same fail-fast as reading the class, moved to the scan stage.

### ENGINE-PREFILTER-7 — A malformed method body fails the scan even on an unhandled class
- **kind:** req
- **depends:** ENGINE-PREFILTER-1, ENGINE-PREFILTER-6, FRAMEWORK-MATCHING-5

The probe reads the annotations of a method only by parsing the method with its body, so a class poisoned only in a method body fails the scan as in ENGINE-PREFILTER-6, even when it carries no handled annotation and would otherwise be skipped without being read into the model.
