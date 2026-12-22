### REFERENCE-LOOKUP-1 — get returns the element with the key, or null when the collection has none
- **kind:** req
- **depends:** REFERENCE-ORDERING-3

`References.get` looks the key up in the natural ordering of the key type.

### REFERENCE-LOOKUP-2 — contains reports whether get would find an element
- **kind:** req
- **depends:** REFERENCE-LOOKUP-1

`contains(type, key)` is true exactly when `get(type, key)` finds an element.

### REFERENCE-LOOKUP-3 — all returns an immutable list of every element ordered by key
- **kind:** req
- **depends:** REFERENCE-ORDERING-1

The list is never `null` and an attempt to change it throws `UnsupportedOperationException`.

### REFERENCE-LOOKUP-4 — A key of a type the collection's keys cannot be compared with is simply absent
- **kind:** req
- **depends:** REFERENCE-LOOKUP-1

Looking up a key of an unrelated type gives `null` (`contains` gives `false`), never a `ClassCastException`.

### REFERENCE-LOOKUP-6 — A mistyped collection type is not detectable by the API and is an empty collection
- **kind:** info
- **depends:** REFERENCE-COLLECTION-4

The signatures are bound (`T extends KekropReference<K>` or `KekropReference<?>`), so a type that is not a reference interface does not compile. What remains, a valid interface nobody contributed to, is an empty collection by design, not a typo the API could detect.
