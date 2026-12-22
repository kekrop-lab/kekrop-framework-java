# `kekrop-reference-handler`

**Internal.** The build-time half of [`kekrop-reference`](../kekrop-reference/README.md): it checks the enums
marked `@ReferenceData` and generates the registration that `References` finds at run time. You do not add it to
your build. The Maven plugin finds it through `kekrop-reference`.

It runs only inside the build and never reaches your application. To connect the feature, see the
[`kekrop-reference` README](../kekrop-reference/README.md). To list a handler by hand under the plugin, see
[`HANDLERS.md`](../HANDLERS.md).
