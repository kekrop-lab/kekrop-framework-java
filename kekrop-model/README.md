# `kekrop-model`

**Internal to the build.** A read-only tree of JVM classes, methods and fields (`KekropClass`), edited only through
builders. The Maven plugin builds it from your compiled classes, lets the handlers change it, and writes it back.

You do not add it to an application. If you write your own annotation and handler, your handler module uses it
through `kekrop-engine`: see [`HANDLERS.md`](../HANDLERS.md).
