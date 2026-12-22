### PAGING-ARGUMENTS-1 — PageArguments.require accepts page >= 0 and size >= 1
- **kind:** req

`PageArguments.require` returns normally and touches nothing for a valid pair: `page` is 0-based and `>= 0`, `size` is `>= 1`. The boundary pair (0, 1) and an ordinary pair are both accepted.

### PAGING-ARGUMENTS-2 — PageArguments.require rejects a negative page number with KekropPagingException
- **kind:** req
- **depends:** PAGING-ARGUMENTS-1

`page < 0` throws `KekropPagingException` with exactly `page(...) rejects a negative page number: N.`, `N` being the rejected value.

### PAGING-ARGUMENTS-3 — PageArguments.require rejects a page size below 1 with KekropPagingException
- **kind:** req
- **depends:** PAGING-ARGUMENTS-1

`size < 1` throws `KekropPagingException` with exactly `page(...) rejects a page size below 1: N.`, `N` being the rejected value.

### PAGING-ARGUMENTS-4 — PageArguments.require checks the page number first and sets no upper bound
- **kind:** req
- **depends:** PAGING-ARGUMENTS-1, PAGING-ARGUMENTS-2

When both arguments are invalid (for example page -1, size 0) the negative-page-number message wins, because the page number is checked first. Any `page >= 0` and `size >= 1` passes, however large (for example `Integer.MAX_VALUE` for both).

### PAGING-ARGUMENTS-8 — Bounding page or size is the paged source's policy, not the shared rule's
- **kind:** info
- **depends:** PAGING-ARGUMENTS-4

Bounding `size` is a policy of the paged source or the web layer. The shared rule rejects only meaningless values (`page < 0`, `size < 1`).

### PAGING-ARGUMENTS-5 — The rule's messages name page(...) whichever terminal was called
- **kind:** info
- **depends:** PAGING-ARGUMENTS-2, PAGING-ARGUMENTS-3

`page(...)` is the shared vocabulary of the rule (its own argument is called page), not a claim about the entry point called. Every paged source (`kekrop-database-core`, `kekrop-reference`) therefore reports the identical message texts.

### PAGING-ARGUMENTS-6 — Every paged source calls PageArguments.require instead of restating the check
- **kind:** info
- **depends:** PAGING-ARGUMENTS-1

`kekrop-database-core`'s `PageSpec` (behind both `KekropQuery.page(...)` and `fetchPage(...)`) and `References.page(...)` call it, so a bad page or size is rejected with the same `KekropPagingException` and the same messages whichever source is paged. The rule, its messages and its exception type exist exactly once. A source's own chain-state errors use that source's own exception.
