# `kekrop-bytecode`

**Internal to the build.** Reads `.class` files into the `kekrop-model` tree and writes a changed tree back, using
the JDK Class-File API. An existing method body is carried over as one block and is never edited inside; only code
a handler generates is built as model and lowered to bytecode.

You never add it to your build. It is part of the Maven plugin. For what a handler can and cannot change, see the
[limitations in the root README](../README.md#limitations) and [`HANDLERS.md`](../HANDLERS.md).
