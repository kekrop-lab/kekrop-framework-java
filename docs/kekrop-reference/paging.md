### REFERENCE-PAGING-1 — page returns the requested slice of the collection in key order with the total count
- **kind:** req
- **depends:** REFERENCE-ORDERING-1, PAGING-PAGE-1, PAGING-PAGE-13

`References.page(type, page, size)` returns a `KekropPage` whose `items` are the elements of 0-based page `page` of `size` elements and whose `countTotal` is the number of elements in the whole collection.

### REFERENCE-PAGING-2 — A page past the end has no items but still reports the total
- **kind:** req
- **depends:** REFERENCE-PAGING-1, PAGING-PAGE-2

A page number at or beyond the end gives an empty `items` list and the `countTotal` of the collection (of the matching elements for the filtered overload), as `KekropQuery.fetchPage` does for its rows.

### REFERENCE-PAGING-3 — The offset of a page is computed in long
- **kind:** req
- **depends:** REFERENCE-PAGING-2

A `page * size` product beyond `int` does not wrap into a slice: `page(Permission.class, Integer.MAX_VALUE, Integer.MAX_VALUE)` is past the end.

### REFERENCE-PAGING-4 — The filter runs before paging and countTotal counts the matching elements only
- **kind:** req
- **depends:** REFERENCE-PAGING-1

In the filtered overload `page(type, filter, page, size)`, pages are cut from the elements the filter keeps, in key order, and `countTotal` is their count, exactly as `fetchPage` counts the rows its `where` restriction keeps.

### REFERENCE-PAGING-5 — The filter is called once per element of the whole collection, in key order, on the calling thread
- **kind:** req
- **depends:** REFERENCE-PAGING-4

The filter runs over the whole collection before paging, including for a page past the end; it should be side-effect free.

### REFERENCE-PAGING-6 — A negative page or a size below 1 throws KekropPagingException with the shared rule's message
- **kind:** req
- **depends:** PAGING-ARGUMENTS-2, PAGING-ARGUMENTS-3, PAGING-ARGUMENTS-6, PAGING-EXCEPTION-2, REFERENCE-STRUCTURE-3

Both overloads call `PageArguments.require` of `kekrop-paging`, the very call `fetchPage` makes (PAGING-ARGUMENTS-6), so a negative page or a size below 1 gives `org.kekrop.paging.KekropPagingException` with the message of PAGING-ARGUMENTS-2 or PAGING-ARGUMENTS-3: the check, its wording and its exception type are one shared thing. The module has no paging exception of its own and does not reuse the database's, which would drag `kekrop-database` into it (REFERENCE-STRUCTURE-3; PAGING-EXCEPTION-2).

### REFERENCE-PAGING-8 — Request-level validation stays outside this module
- **kind:** info
- **depends:** WEB-PAGE-1, WEB-CORE-PROBLEM-14

The 422 for a bad page query stays in `PageQuery` binding in `kekrop-web` (WEB-PAGE-1, WEB-CORE-PROBLEM-14); this module does not depend on it.
