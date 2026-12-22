# `kekrop-scheduler-e2e`

**Internal test module.** End-to-end builds of sample applications that use the scheduler, including one with an
invalid `@Every` that must fail and one that builds with and without a handler listed by hand. It needs no
database. It is not published and not meant to be used.

It is built only with the Maven profile `scheduler-e2e`: `mvn -Pscheduler-e2e -pl kekrop-scheduler-e2e -am verify`.
