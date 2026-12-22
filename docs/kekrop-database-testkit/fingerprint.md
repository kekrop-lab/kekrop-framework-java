### DATABASE-TESTKIT-FINGERPRINT-1 — The schema fingerprint covers exactly the listed objects of the public schema and the rows of the change-log history table
- **kind:** req
- **depends:** DATABASE-CORE-RUNNER-12

The fingerprint is computed from the catalog of the `public` schema, and a difference in any of the following gives a different fingerprint: every relation with its kind (table, view, materialized view, sequence, index); every column with its type, nullability and default; every constraint with its definition; every index with its definition; every type (enum, domain, composite) with its definition; every function and procedure by signature; every trigger; and the id and checksum of every row of the change-log history table (`<prefix>schema_history`, DATABASE-CORE-RUNNER-12) when it exists. The same schema state always gives an equal fingerprint.

### DATABASE-TESTKIT-FINGERPRINT-2 — A change outside the fingerprint scope is, by contract, not detected
- **kind:** info
- **depends:** DATABASE-TESTKIT-FINGERPRINT-1

A test that changes only something DATABASE-TESTKIT-FINGERPRINT-1 does not list leaves the fingerprint equal, so the next test runs on the data reset and sees that change. Not listed, hence not detected: objects of other schemas; the definition behind a view or a materialized view (only its existence and kind count); the body of a function (only its signature counts); comments, privileges, ownership and storage parameters; the parameters and the current value of a sequence; the rows of every table other than the history table.

### DATABASE-TESTKIT-FINGERPRINT-3 — The fingerprint is read with a fixed number of queries, independent of the number of tables
- **kind:** info
- **depends:** DATABASE-TESTKIT-FINGERPRINT-1

It is read before every test, so its cost must not grow with the schema: one query, or a small fixed number of queries, however many tables, columns or indexes the schema holds.