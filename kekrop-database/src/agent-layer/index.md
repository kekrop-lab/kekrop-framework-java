<!-- machine-facing: auto-read by every role's SKILL.md Project Patterns rule. No prose here — see schema-evolution.md for that. -->
<!-- agent-core-min-version: v2.10.0 -->
# kekrop-database — Agent Layer

Rules an agent-core role must follow when working in a project that **depends on** `kekrop-database`
(never the framework's own repository — that project has its own `.claude/`). Content v1 covers schema
evolution only.

| role | file | when |
|---|---|---|
| architect | schema-evolution.md | on-demand: the Task/MR touches a persisted entity (a `@Table`/`@TableSuperclass` class) or a `kekrop/schema-changes/` file |
| coder | schema-evolution.md | on-demand: the Task/MR touches a persisted entity (a `@Table`/`@TableSuperclass` class) or a `kekrop/schema-changes/` file |
| reviewer | schema-evolution.md | on-demand: the Task/MR touches a persisted entity (a `@Table`/`@TableSuperclass` class) or a `kekrop/schema-changes/` file |
| qa | schema-evolution.md | on-demand: the Task/MR touches a persisted entity (a `@Table`/`@TableSuperclass` class) or a `kekrop/schema-changes/` file |
