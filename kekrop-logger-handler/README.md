# `kekrop-logger-handler`

**Internal.** The build-time half of [`kekrop-logger`](../kekrop-logger/README.md): it rewrites the methods that
carry `@Loggable`. You do not add it to your build. The Maven plugin finds it through `kekrop-logger`.

It runs only inside the build and never reaches your application. To connect the feature, see the
[`kekrop-logger` README](../kekrop-logger/README.md). To list a handler by hand under the plugin, see
[`HANDLERS.md`](../HANDLERS.md).
