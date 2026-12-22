# `kekrop-web-handler`

**Internal.** The build-time half of [`kekrop-web`](../kekrop-web/README.md): it reads the route, parameter and
socket annotations, checks the whole route table, and generates the code that dispatches requests to your static
methods, plus the OpenAPI and AsyncAPI fragments. You do not add it to your build. The Maven plugin finds it
through `kekrop-web`.

It runs only inside the build and never reaches your application. Your own classes are never modified: the
dispatchers are separate generated classes. To connect the feature, see the
[`kekrop-web` README](../kekrop-web/README.md); what the build checks is described in its
[reference](../kekrop-web/REFERENCE.md). To list a handler by hand under the plugin, see
[`HANDLERS.md`](../HANDLERS.md).
