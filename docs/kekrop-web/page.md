### WEB-PAGE-1 — PageQuery is a ready-made query group declaring page with default 0 and size with default 25
- **kind:** req

`PageQuery` is a public interface annotated `@QueryGroup`, with no super-interface, declaring exactly two members: `int page()` annotated `@Query(def = "0")` and `int size()` annotated `@Query(def = "25")`, both zero-argument. The wire names are `page` and `size`, derived from the method names.

### WEB-PAGE-3 — The module declares the contract only and the range check is made by the generated implementation against web.page-size-max
- **kind:** info
- **depends:** WEB-CORE-PROBLEM-14, WEB-CORE-CONFIG-3, WEB-CORE-PROBLEM-15

This interface runs no code. A request answers `422` with code `INVALID_PARAMETER` when `page < 0` or when `size` is outside `[1, max]`, where `max` is the `kekrop-web-core` setting `web.page-size-max` (default `100`): one `OUT_OF_RANGE` entry per offending field with `in: query`, in the same response as any other violation of the request. The check is generated into the implementation of whichever group interface uses `PageQuery` (`kekrop-web-handler`) and calls `PageQueryValidator` (WEB-CORE-PROBLEM-14, WEB-CORE-PROBLEM-15). The framework does no more than the range check; any further rule is the consumer's own.

### WEB-PAGE-4 — PageQuery is used either directly as a route parameter type or by extending it in a consumer's own group
- **kind:** info
- **depends:** WEB-GROUP-6

Both forms are ordinary group-interface `extends` composition. Extension adds members, for example `UserListQuery extends PageQuery` with a `@Query @Nullable String login()`.
