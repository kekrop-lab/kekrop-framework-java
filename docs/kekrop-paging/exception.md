### PAGING-EXCEPTION-1 — KekropPagingException is unchecked and covers value-range violations only
- **kind:** info

It is unchecked and is thrown for a negative page number, a page size below 1 or a negative total. A `null` argument is a programming error and stays `NullPointerException`, the idiom used across the framework.

### PAGING-EXCEPTION-2 — KekropPagingException is the one type every paged source throws and extends neither feature's exception
- **kind:** info

Both `kekrop-database` and `kekrop-reference` page through it, so a caller catches the same exception whichever source it pages. It does not extend either feature's own exception because this leaf depends on neither.
