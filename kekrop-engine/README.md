# `kekrop-engine`

**Internal to the build, and the entry point for handler authors.** The engine finds the classes that carry a
handled annotation, reads them into the model, runs the handlers in order and writes back the classes that changed.
It knows nothing about Maven.

You do not add it to an application. If you write your own annotation and handler, your handler module depends on
it for the `Handler` and `Context` types: see [`HANDLERS.md`](../HANDLERS.md).
