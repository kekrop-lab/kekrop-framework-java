### REFERENCE-ORDERING-1 — A collection is ordered by key() in the natural ordering of the key type
- **kind:** req

The order is the order of `compareTo` of the keys, never the order of the keys' text or of registration: integer keys 1, 2, 10 order as 1, 2, 10.

### REFERENCE-ORDERING-2 — The merge result does not depend on the order of the registrations
- **kind:** req
- **depends:** ENGINE-DISCOVERY-1

Registered classes are processed in class-name order, so the merged order and even which two constants a duplicate failure names are the same for any `ServiceLoader` order (ENGINE-DISCOVERY-1).

### REFERENCE-ORDERING-3 — Lookup and the duplicate check use the same compareTo
- **kind:** req

"The same key" means one thing everywhere: two keys that compare equal are duplicates, and `get` finds the element by that comparison, even if `equals` of the key type says otherwise.

### REFERENCE-ORDERING-4 — Order is stable and independent of the class path because the key is Comparable
- **kind:** info
- **depends:** REFERENCE-ORDERING-1, ENGINE-DISCOVERY-1

The framework never relies on `ServiceLoader` discovery order (ENGINE-DISCOVERY-1), which is why `K` is bounded to `Comparable` and the collection is a `TreeMap` over the keys.
