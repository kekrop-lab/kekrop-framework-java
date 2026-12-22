### PAGING-PAGE-1 — A KekropPage returns exactly the items and countTotal it was constructed with
- **kind:** req

`items()` returns the constructed elements in order and `countTotal()` the constructed total.

### PAGING-PAGE-2 — A page past the end of the matching rows holds an empty items list and a positive total
- **kind:** req
- **depends:** PAGING-PAGE-1

`items` may be an empty list (never `null`) while `countTotal` stays positive: this is how a page requested past the end of the matching rows is carried.

### PAGING-PAGE-3 — A KekropPage copies the items list defensively
- **kind:** req
- **depends:** PAGING-PAGE-1

The constructor stores `List.copyOf(items)`: later changes to the caller's own mutable list never show in `items()`.

### PAGING-PAGE-6 — A KekropPage rejects a negative countTotal with KekropPagingException naming the value
- **kind:** req
- **depends:** PAGING-PAGE-1

`countTotal < 0` throws `KekropPagingException` with the message `KekropPage rejects a negative countTotal: N.`, `N` being the rejected value. No instance holds a negative `countTotal`.

### PAGING-PAGE-8 — map re-shapes every item and keeps countTotal unchanged
- **kind:** req
- **depends:** PAGING-PAGE-1

`map(Function<T, R>)` returns a NEW `KekropPage<R>` holding the mapped items in order and this page's own `countTotal`: the total describes the source's filter, not the shape of `items`. Mapping an empty page gives an empty page with the same `countTotal`. `map` is the only transformation and never mutates the page it is called on.

### PAGING-PAGE-12 — KekropPage carries no per-page row-count member
- **kind:** info
- **depends:** PAGING-PAGE-1, DATABASE-QUERY-19

A client reads `items().size()` for the row count of the page; a separate member would only restate that value. It is implemented the same way as the database query API (DATABASE-QUERY-19), which pages through the same record.

### PAGING-PAGE-13 — A paged source returns the page items and the total across all pages
- **kind:** info
- **depends:** PAGING-PAGE-1

`KekropPage` is the result of any paged source: the database's `KekropQuery#fetchPage` and the reference registry's `References#page`. `items` are in the source's sort order and `countTotal` counts every row matching the restriction (every item, absent one), across all pages.
