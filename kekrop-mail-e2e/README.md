# `kekrop-mail-e2e`

**Internal test module.** An end-to-end build of a sample application that uses `kekrop-mail`, run against a real
PostgreSQL and a real Mailpit. It is not published and not meant to be used.

It is built only with the Maven profile `mail-e2e`: `mvn -Pmail-e2e -pl kekrop-mail-e2e -am verify`.
