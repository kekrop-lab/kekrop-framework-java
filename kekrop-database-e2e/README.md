# `kekrop-database-e2e`

**Internal test module.** End-to-end builds of sample applications that use the database feature, run against a
real PostgreSQL. It is not published and not meant to be used.

It is built only with the Maven profile `database-e2e`: `mvn -Pdatabase-e2e -pl kekrop-database-e2e -am verify`.
The sample applications are under `src/it/`.
