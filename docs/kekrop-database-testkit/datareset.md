### DATABASE-TESTKIT-DATARESET-1 — The data reset is one TRUNCATE ... RESTART IDENTITY CASCADE over every public table except the history table
- **kind:** req
- **depends:** DATABASE-TESTKIT-DATARESET-2, DATABASE-TESTKIT-FINGERPRINT-1

The data reset executes one `TRUNCATE ... RESTART IDENTITY CASCADE` naming every table of the `public` schema except the change-log history table (DATABASE-TESTKIT-DATARESET-2). Afterwards every such table is empty and every sequence owned by a column of a truncated table starts again from its start value. It changes no object of the schema. It covers the whole `public` schema, not only the tables of the fixture's table-name prefix. When `public` holds no table besides the history table the truncate is omitted. A sequence not owned by a column is not restarted by it: such a sequence is a relation of the fingerprint (DATABASE-TESTKIT-FINGERPRINT-1), so creating or dropping one makes the fingerprint differ and the next test takes the full path.

### DATABASE-TESTKIT-DATARESET-2 — The data reset never empties the change-log history table
- **kind:** req
- **depends:** DATABASE-CORE-RUNNER-12

The history table `<prefix>schema_history` (DATABASE-CORE-RUNNER-12), named from the fixture's table-name prefix, is never truncated by the data reset: its rows are the same after it as before, so the next open sees the history of the previous one and executes no change-log entry.

### DATABASE-TESTKIT-DATARESET-3 — The history table is excluded because an empty history over a built schema would make the next open run change-log entries
- **kind:** info
- **depends:** DATABASE-TESTKIT-DATARESET-2, DATABASE-CORE-RUNNER-5

Emptying the history table would leave a non-empty schema with an empty history. The next open would then find no history row beside existing framework tables, so the baseline of DATABASE-CORE-RUNNER-5 would not apply and change-log entries would run against a schema that is already reconciled.