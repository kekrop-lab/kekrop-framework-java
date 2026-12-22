### DATABASE-CORE-EVOLUTION-3 — Release history is a DAG: each release names its parents and embeds the resulting schema
- **kind:** info
- **depends:** DATABASE-HANDLER-SEAL-4, MAVEN-PLUGIN-RELEASE-1

Each release file declares `after: [<parent release>, ...]` and embeds the resulting schema snapshot. At release the build seals `current.yaml` into `v<version>.yaml` automatically: `after` is every release file in the tree that no other file names as a parent (one on a straight line, two after a hotfix branch is merged) and `current.yaml` is emptied. Nobody types `after` or a number by hand. Release order is parent pointers, not a sequence number, so a hotfix released on an older line is applied without pulling later releases in. The sealing action is DATABASE-HANDLER-SEAL-4 and the goal MAVEN-PLUGIN-RELEASE-1.

### DATABASE-CORE-EVOLUTION-4 — A sealed release is frozen by its checksum, at build time and at startup
- **kind:** info
- **depends:** DATABASE-CORE-RUNNER-10

`current.yaml` is editable; a sealed release file is frozen by its checksum, so frozen means released with no manual step. The runtime half is DATABASE-CORE-RUNNER-10.

### DATABASE-CORE-EVOLUTION-5 — The operation set is rename-column, rename-table, drop-column, drop-table, add-column with fill, change-type with using and a Java-class entry
- **kind:** info
- **depends:** DATABASE-CORE-DECLARATIVE-2, DATABASE-HANDLER-YAML-5

`add-column`'s `fill` is a constant or `random-uuid` (for a `STRING` or `UUID` column); `change-type` covers every type change, narrowing included, through a `using` conversion expression; the Java-class entry is a user class implementing a framework interface, given the connection and run once inside the entry's transaction, for conversions no declarative operation expresses. The exact fields per operation are DATABASE-CORE-DECLARATIVE-2 and DATABASE-HANDLER-YAML-5.

### DATABASE-CORE-EVOLUTION-6 — There is no rollback and a mistake is corrected by a new entry
- **kind:** info

The change log is forward-only: there are no inverse operations.

### DATABASE-CORE-EVOLUTION-7 — The build computes the expected schema from the parent snapshots and entries and fails on an uncovered destructive difference
- **kind:** info
- **depends:** DATABASE-HANDLER-ORACLE-4, DATABASE-HANDLER-ORACLE-5

"Parent release snapshot(s) plus change-log entries gives the expected schema" is compared with the current model without a database; any destructive difference no entry covers fails the build with the suggested entry text, so CI runners never need production database access. The build-time check is DATABASE-HANDLER-ORACLE-4 and DATABASE-HANDLER-ORACLE-5.

### DATABASE-CORE-EVOLUTION-8 — Tables of third-party libraries are not managed
- **kind:** info

Only Kekrop's own schema is managed: third-party libraries that ship their own tables are not supported.

### DATABASE-CORE-EVOLUTION-10 — Entries name tables and columns by their physical names, prefix included
- **kind:** info
- **depends:** DATABASE-CORE-OPERATION-2

No prefix is added or stripped by the framework when reading an entry; the same names `SchemaOperation` carries (DATABASE-CORE-OPERATION-2).

### DATABASE-CORE-EVOLUTION-11 — An entry is one YAML mapping with an id and exactly one operation key
- **kind:** info
- **depends:** DATABASE-HANDLER-YAML-4, DATABASE-HANDLER-YAML-5

The text strict-mode suggestions print and the build parses, for example `- id: rename-user-name` followed by `  rename-column: {table: kekrop_user, from: name, to: full_name}`. Operation keys and fields are DATABASE-HANDLER-YAML-4 and DATABASE-HANDLER-YAML-5.
