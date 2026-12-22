### MAIL-DESCRIPTOR-1 — The shipped descriptor is the module's config-key descriptor at the fixed resource name
- **kind:** req
- **depends:** LIFECYCLE-DESCRIPTOR-1

`META-INF/kekrop/config-descriptor.properties` in the `kekrop-mail` jar, read through `KekropConfigDescriptorReader` from the real class path, loads without a `KekropLifecycleException` and carries no key outside the `mail.` prefix.

### MAIL-DESCRIPTOR-2 — The descriptor declares exactly the sixteen mail keys with type, default and description
- **kind:** req
- **depends:** MAIL-DESCRIPTOR-1, MAIL-CONFIG-2, MAIL-CONFIG-3, MAIL-CONFIG-4, MAIL-CONFIG-5, MAIL-CONFIG-6

The `mail.` keys are exactly: `mail.smtp.host`, `mail.smtp.port`, `mail.smtp.security`, `mail.smtp.username`, `mail.smtp.password`, `mail.smtp.timeout-seconds`, `mail.from`, `mail.from-name`, `mail.database`, `mail.max-body-size`, `mail.outbox.keep-body`, `mail.outbox.poll-interval-seconds`, `mail.outbox.batch-size`, `mail.outbox.lease-seconds`, `mail.retry.initial-delay-seconds`, `mail.retry.max-delay-seconds`. Each has a non-blank type and description; `smtp.port`, `smtp.timeout-seconds`, `max-body-size`, `outbox.poll-interval-seconds`, `outbox.batch-size`, `outbox.lease-seconds`, `retry.initial-delay-seconds` and `retry.max-delay-seconds` are `int`, `outbox.keep-body` is `boolean`, every other key is `String`. The declared defaults are the ones in MAIL-CONFIG-2, MAIL-CONFIG-4, MAIL-CONFIG-5 and MAIL-CONFIG-6; every other key, including the required `mail.smtp.host`, `mail.smtp.port`, `mail.smtp.security` and `mail.from`, declares an empty default.

### MAIL-DESCRIPTOR-3 — config-example lists every mail key and writes mail.smtp.password without a value
- **kind:** req
- **depends:** MAIL-DESCRIPTOR-2, MAIL-CONFIG-7, MAVEN-PLUGIN-CONFIG-6

The `kekrop.properties.example` that `config-example` produces for an application depending on `kekrop-mail` has an entry for each of the sixteen keys of MAIL-DESCRIPTOR-2, and the entry of `mail.smtp.password` is `#mail.smtp.password=` with nothing after the `=`.
