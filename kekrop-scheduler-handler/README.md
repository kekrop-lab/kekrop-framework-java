# `kekrop-scheduler-handler`

**Internal.** The build-time half of [`kekrop-scheduler`](../kekrop-scheduler/README.md): it checks the methods
marked `@Every` (the build fails with a message naming the class, the method and the broken rule) and generates the
job registrar that the scheduler finds at run time. You do not add it to your build. The Maven plugin finds it
through `kekrop-scheduler`.

It runs only inside the build and never reaches your application. To connect the feature, and for the rules of
`@Every`, see the [`kekrop-scheduler` README](../kekrop-scheduler/README.md). To list a handler by hand under the
plugin, see [`HANDLERS.md`](../HANDLERS.md).
