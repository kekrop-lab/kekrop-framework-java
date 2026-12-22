### MAIL-TESTKIT-CONNECTOR-1 — The capturing connector records each message of a batch and reports every one as sent
- **kind:** req
- **depends:** MAIL-SENDER-14, MAIL-CONNECTOR-5, MAIL-TESTKIT-MAILBOX-4

The connector the test kit hands to the sender opens no network connection and sends nothing. For a batch it records each message in batch order and returns the outcome `sent` for every one, with no server failure (MAIL-CONNECTOR-5). The messages it records are those `delivered()` returns (MAIL-TESTKIT-MAILBOX-4).

### MAIL-TESTKIT-CONNECTOR-2 — The capturing connector exists only in kekrop-mail-testkit and no production setting can select it
- **kind:** req
- **depends:** MAIL-TESTKIT-CONNECTOR-1, MAIL-CONFIG-1, MAIL-STRUCTURE-1

No class of the capturing connector, and no class that references it, is in `kekrop-mail`; the settings of `kekrop-mail` have no key that names a connector or a transport. A production deployment therefore cannot be misconfigured into silently swallowing mail: the only way to reach the capturing connector is to put `kekrop-mail-testkit` on the class path and register its extension in a test.

### MAIL-TESTKIT-CONNECTOR-3 — The test kit simulates no relay failure
- **kind:** info
- **depends:** MAIL-TESTKIT-CONNECTOR-1

The capturing connector never reports a temporary or permanent failure and never a server or configuration failure. The retry, back-off, pause and failure rules of the sender are tested in `kekrop-mail` itself; a consumer does not need them to test its own mail logic, and offering them would make a consumer's test depend on the sender's internals.
