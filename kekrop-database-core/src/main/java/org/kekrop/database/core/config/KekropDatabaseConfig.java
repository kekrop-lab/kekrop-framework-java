package org.kekrop.database.core.config;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.KekropDatabaseException;

/**
 * The connection &amp; configuration carrier ({@code DATABASE-CORE-CONFIG-1}): every
 * setting {@code KekropDatabase.open(cfg)} needs to open a database, in one immutable value object.
 *
 * <p><b>Value carrier, not a builder.</b> Same idiom as the metadata model ({@code TableMeta} /
 * {@code AttributeMeta} / {@code IndexMeta}): a Java 21 record, not the kekrop-model builder /
 * {@code seal} / ReadOnly AST idiom — a config is a write-once value, not incrementally built AST.
 * The canonical constructor validates only; it never fills in a default for an omitted value — that is
 * {@link KekropDatabaseConfigLoader}'s job when reading a {@code .properties} file. A caller
 * constructing this record directly (no loader involved) must supply every value explicitly; the
 * {@code DEFAULT_*} constants below exist so such a caller can opt into the same defaults the loader
 * would have applied.
 *
 * @param url             the JDBC URL, never blank
 * @param user            the database user, or {@code null} to omit credentials from the connect call
 *                        (some setups authenticate via the URL itself or trust auth)
 * @param password        the database password; meaningless when {@link #user} is {@code null}
 * @param dialect         the configured {@code Dialect} selection key, or {@code null} to
 *                        auto-select when exactly one {@code Dialect} is discovered
 * @param name            the registry name this database opens; never blank
 * @param tableNamePrefix the runtime table-name prefix applied to every table name, derived or
 *                        explicit, when SQL/DDL text is built; never {@code null}. Also the schema
 *                        reconciliation ownership marker: an <b>explicitly
 *                        empty</b> {@code ""} prefix disables orphan-<b>table</b> dropping entirely
 *                        (ownership is undecidable without a marker — unregistered tables are only
 *                        listed in the per-open warning, never dropped); orphan <b>columns</b> inside a
 *                        registered table stay governed by {@link #schemaDropOrphans} either way. See
 *                        {@code org.kekrop.database.core.schema.SchemaReconciler}.
 * @param poolSize        the maximum size of the core-owned connection pool when {@code
 *                        open(cfg)} builds one itself; at least 1. Meaningless when a {@code DataSource}
 *                        is injected via {@code open(dataSource, cfg)}.
 * @param schemaDropOrphans the schema-reconciliation orphan policy: {@code
 *                        true} (the default) drops orphan tables/columns under the configured prefix;
 *                        {@code false} keeps them and logs a loud warning on every open instead. Orphan
 *                        <b>table</b> dropping is additionally gated by a non-empty {@link
 *                        #tableNamePrefix}.
 * @param schemaChanges   the strict-reconciliation mode ({@code DATABASE-CORE-STRICT-1}, default
 *                        {@code DATABASE-CORE-CONFIG-4}): {@link
 *                        SchemaChangesMode#STRICT} (the production default, {@link
 *                        #DEFAULT_SCHEMA_CHANGES}) refuses a plan holding an uncovered destructive
 *                        operation instead of executing it; {@link SchemaChangesMode#AUTO} executes every
 *                        operation unconditionally. See {@code
 *                        org.kekrop.database.core.schema.SchemaReconciler} for the classification.
 */
public record KekropDatabaseConfig(
        @NotNull String url,
        @Nullable String user,
        @Nullable String password,
        @Nullable String dialect,
        @NotNull String name,
        @NotNull String tableNamePrefix,
        int poolSize,
        boolean schemaDropOrphans,
        @NotNull SchemaChangesMode schemaChanges) {

    /** The registry name a database opens under when {@link #name} is not overridden. */
    public static final @NotNull String DEFAULT_NAME = "default";

    /**
     * The table-name prefix applied when {@link #tableNamePrefix} is not overridden:
     * {@code "kekrop_"}, so the ownership marker schema reconciliation relies on
     * (orphan-table dropping, {@link #tableNamePrefix}) exists out of the box. An application that
     * wants no prefix must configure {@code ""} <b>explicitly</b> — which also disables orphan-table
     * dropping.
     */
    public static final @NotNull String DEFAULT_TABLE_NAME_PREFIX = "kekrop_";

    /** The core-owned pool's maximum size when {@link #poolSize()} is not overridden. */
    public static final int DEFAULT_POOL_SIZE = 10;

    /** The schema-reconciliation orphan policy when {@link #schemaDropOrphans()} is not overridden. */
    public static final boolean DEFAULT_SCHEMA_DROP_ORPHANS = true;

    /**
     * The strict-reconciliation mode when {@link #schemaChanges} is not overridden — {@link
     * SchemaChangesMode#STRICT}: a caller wanting unconditional reconcile-and-drop must opt into
     * {@link SchemaChangesMode#AUTO} explicitly.
     */
    public static final @NotNull SchemaChangesMode DEFAULT_SCHEMA_CHANGES =
            SchemaChangesMode.STRICT;

    /**
     * Validates the components; never fills in a default for an omitted value (see the class Javadoc).
     *
     * @throws NullPointerException    if {@code url}, {@code name}, {@code tableNamePrefix} or
     *                                 {@code schemaChanges} is {@code null}
     * @throws KekropDatabaseException naming the component, if {@code url} or {@code name} is blank or
     *                                 {@code poolSize} is below 1
     */
    public KekropDatabaseConfig {
        Objects.requireNonNull(url, "url");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(tableNamePrefix, "tableNamePrefix");
        Objects.requireNonNull(schemaChanges, "schemaChanges");
        if (url.isBlank()) {
            throw new KekropDatabaseException("KekropDatabaseConfig.url must not be blank.");
        }
        if (name.isBlank()) {
            throw new KekropDatabaseException("KekropDatabaseConfig.name must not be blank.");
        }
        if (poolSize < 1) {
            throw new KekropDatabaseException(
                    "KekropDatabaseConfig.poolSize must be at least 1, got " + poolSize + ".");
        }
    }

    /**
     * Compatibility constructor for the eight components that predate {@link #schemaChanges}: a call
     * site that does not name it keeps compiling and keeps its behaviour, the same idiom {@code
     * org.kekrop.database.core.metadata.AttributeMeta}'s compatibility constructors use for an added
     * record component ({@code DATABASE-CORE-CONFIG-4}). The components are those of the canonical
     * constructor, minus {@code schemaChanges}.
     *
     * <p><b>Defaults to {@link SchemaChangesMode#AUTO}, deliberately NOT {@link
     * #DEFAULT_SCHEMA_CHANGES}.</b> Applying {@link #DEFAULT_SCHEMA_CHANGES} here would silently flip
     * the reconciliation behaviour of every caller still using this shape. {@link
     * KekropDatabaseConfigLoader} applies {@link #DEFAULT_SCHEMA_CHANGES} explicitly, through the
     * canonical (9-arg) constructor.
     *
     * @deprecated does NOT apply {@link #DEFAULT_SCHEMA_CHANGES} (the {@code STRICT}-by-default policy):
     *            it silently keeps {@link SchemaChangesMode#AUTO}. Use the canonical 9-arg constructor
     *            instead, naming {@link #schemaChanges} explicitly (even when the intended value is
     *            {@link SchemaChangesMode#AUTO}). Kept only so a call site outside this reactor, which
     *            this deprecation cannot reach at build time, still compiles; a call site inside it is
     *            expected to migrate or to justify staying with an explicit
     *            {@code @SuppressWarnings("deprecation")}.
     * @param url               the JDBC URL, never blank
     * @param user              the database user, or {@code null}
     * @param password          the database password
     * @param dialect           the configured dialect selection key, or {@code null} to auto-select
     * @param name              the registry name this database opens, never blank
     * @param tableNamePrefix   the runtime table-name prefix, never {@code null}
     * @param poolSize          the maximum pool size, at least 1
     * @param schemaDropOrphans the schema-reconciliation orphan policy
     * @throws NullPointerException    if {@code url}, {@code name} or {@code tableNamePrefix} is
     *                                 {@code null}
     * @throws KekropDatabaseException naming the component, if {@code url} or {@code name} is blank or
     *                                 {@code poolSize} is below 1
     */
    @Deprecated
    public KekropDatabaseConfig(
            @NotNull String url,
            @Nullable String user,
            @Nullable String password,
            @Nullable String dialect,
            @NotNull String name,
            @NotNull String tableNamePrefix,
            int poolSize,
            boolean schemaDropOrphans) {
        this(
                url,
                user,
                password,
                dialect,
                name,
                tableNamePrefix,
                poolSize,
                schemaDropOrphans,
                SchemaChangesMode.AUTO);
    }

    /**
     * Overrides the record-generated {@code toString} to mask {@link #password} — the
     * component-by-component default would print it in plain text into any log line, a failed AssertJ
     * assertion's message (it prints {@code actual} in full), or any other diagnostic this config reaches
     * (no hardcoded credentials, and by the same reasoning, no credential leakage through the
     * object's own text form either). Every other component is printed as-is.
     */
    @Override
    public @NotNull String toString() {
        return "KekropDatabaseConfig[url="
                + url
                + ", user="
                + user
                + ", password="
                + ((password != null) ? "***" : "null")
                + ", dialect="
                + dialect
                + ", name="
                + name
                + ", tableNamePrefix="
                + tableNamePrefix
                + ", poolSize="
                + poolSize
                + ", schemaDropOrphans="
                + schemaDropOrphans
                + ", schemaChanges="
                + schemaChanges
                + "]";
    }
}
