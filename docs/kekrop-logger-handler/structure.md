### LOGGER-HANDLER-STRUCTURE-1 — The module lives under org.kekrop.logger.handler and is build-time only
- **kind:** info
- **depends:** FRAMEWORK-PAIRS-1

Root package: `org.kekrop.logger.handler`. Scope: the handler of `@Loggable`. It depends on `kekrop-engine` (the `Handler` and `Context` SPI and, transitively, the model builders it edits through) and on its sibling `kekrop-logger` (the lib whose annotation it `handles()`); it never reaches the app runtime.
