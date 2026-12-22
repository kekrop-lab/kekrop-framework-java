# `kekrop-database-it`

**Internal test module.** Integration tests of the database feature against a real PostgreSQL. It is not
published and not meant to be used. It runs on [`kekrop-database-testkit`](../kekrop-database-testkit/README.md).

With none of the `KEKROP_IT_*` variables set, the build starts its own PostgreSQL container (Docker must be
running); when they are set, they name the database to use.
