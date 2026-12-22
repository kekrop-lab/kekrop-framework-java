# `kekrop-paging`: one page of anything

The small vocabulary every paged source of the framework shares: `KekropPage<T>`, the one rule for a page request,
and the exception for breaking it. A route that returns a `KekropPage<T>` is documented correctly with no extra
work. The module has no dependencies and no build-time handler.

## Add it to your build

You rarely add it by hand: `kekrop-database` and `kekrop-reference` bring it.

```xml
<dependency>
  <groupId>org.kekrop.framework</groupId>
  <artifactId>kekrop-paging</artifactId>
  <version>${kekrop.version}</version>
</dependency>
```

All Kekrop modules must have the same version.

## The shortest working example

```java
KekropPage<Permission> page = References.page(Permission.class, 0, 20);
List<Permission> items = page.items();   // never null; empty once the page lies past the end
long total = page.countTotal();          // the total across every page
```

## Annotations

None.

## Settings

None.

## What it does not do

* **No paging of its own.** It describes a page; the source (a database query, a reference list) cuts it.
* **No cursor or keyset paging.** Pages are numbered from 0.

## What is in it

* **`KekropPage<T>`** (`org.kekrop.paging`) — a record of `items` (never `null`, defensively copied,
  empty once the requested page lies past the end) and `countTotal` (the total across every page, never
  negative). `map(...)` re-shapes the items and keeps `countTotal`.
* **`PageArguments.require(page, size)`** — the single rule for a page request: `page >= 0` (0-based) and
  `size >= 1`.
* **`KekropPagingException`** — the unchecked exception that rule (and `KekropPage`'s own
  negative-total check) throws. Both `KekropQuery.fetchPage(...)` and `References.page(...)` reject a bad
  page/size with this same type and the same message.
