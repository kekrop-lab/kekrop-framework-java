### DATABASE-PATTERN-1 — LikePattern.escape makes raw text match literally by prefixing every backslash, percent and underscore with a backslash
- **kind:** req
- **depends:** DATABASE-POSTGRES-WHERE-17

`org.kekrop.database.LikePattern` is a public final class with static methods only. `LikePattern.escape(raw)` returns `raw` with every `\`, `%` and `_` prefixed by one `\`, every other character unchanged, so the result used as a `like` or `likeIgnoreCase` pattern matches `raw` literally (DATABASE-POSTGRES-WHERE-17). It is a pure function: an empty `raw` gives an empty result, and the argument is never modified.

### DATABASE-PATTERN-2 — LikePattern.contains builds the pattern matching any text that contains the raw text literally
- **kind:** req
- **depends:** DATABASE-PATTERN-1

`LikePattern.contains(raw)` returns `%` followed by `LikePattern.escape(raw)` followed by `%` (DATABASE-PATTERN-1). Passed to `like` it is a case-sensitive substring match and passed to `likeIgnoreCase` a case-insensitive one; the user's `%`, `_` and `\` are never wildcards. An empty `raw` gives `%%`, which matches every non-null value.

### DATABASE-PATTERN-3 — LikePattern.escape and contains refuse a null argument with KekropDatabaseException
- **kind:** req

A `null` argument to `LikePattern.escape` or `LikePattern.contains` throws `KekropDatabaseException` and returns nothing; no empty string is substituted, as for a null comparison value in a condition.

### DATABASE-PATTERN-4 — The LikePattern parameters that refuse null stay annotated @Nullable, so the caller gets the addressed refusal
- **kind:** info
- **depends:** DATABASE-PATTERN-3, DATABASE-CONDITION-15

The `raw` parameter of `LikePattern.escape` and `LikePattern.contains` is annotated `@Nullable`, not `@NotNull`, for the reason of DATABASE-CONDITION-15: a `@NotNull` annotation would let static analysis or a caller's own null check bypass the addressed `KekropDatabaseException` of DATABASE-PATTERN-3, so the annotation states that `null` reaches the method.

### DATABASE-PATTERN-5 — LikePattern.contains and the JSONB Field.contains share a name and are told apart by their receiver
- **kind:** info
- **depends:** DATABASE-PATTERN-2, DATABASE-CONDITION-12

`LikePattern.contains(raw)` is a static text pattern builder (DATABASE-PATTERN-2); `Field.contains(json)` is the JSONB containment leaf (DATABASE-CONDITION-12). The two share the word deliberately and do not collide, since a call names its receiver, `LikePattern` or a `Field`; neither is renamed.
