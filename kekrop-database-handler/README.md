# `kekrop-database-handler`

**Internal.** The build-time half of [`kekrop-database`](../kekrop-database/README.md): it checks every `@Table`
entity, generates `save()`, `delete()`, `id()` and the mapping code, and writes the description of the entity's
tables into the module's jar. You do not add it to your build. The Maven plugin finds it through
`kekrop-database`.

It runs only inside the build and never reaches your application. To connect the feature, see the
[`kekrop-database` README](../kekrop-database/README.md). The mistakes the build reports are listed in
[What fails the build](../kekrop-database/REFERENCE.md#what-fails-the-build). To list a handler by hand under the
plugin, see [`HANDLERS.md`](../HANDLERS.md).
