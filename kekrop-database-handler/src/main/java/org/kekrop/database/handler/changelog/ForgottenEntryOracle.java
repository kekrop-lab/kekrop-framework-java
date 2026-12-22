package org.kekrop.database.handler.changelog;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.StrictSchemaClassifier;
import org.kekrop.database.StrictSchemaOperation;
import org.kekrop.engine.Context;
import org.yaml.snakeyaml.Yaml;

/**
 * The build-time forgotten-entry oracle, run once per database from {@code
 * TableHandler#runComplete} (never a {@code Handler} of its own — the identical "whole-build, no per-class
 * shape" reasoning {@link SchemaChangeLogGenerator}'s own Javadoc already states): computes "the parent
 * release snapshot(s) + {@code current.yaml}'s own entries → expected schema" and diffs it against the
 * CURRENT MODEL {@code TableHandler} accumulated across this run's own {@code handle} calls, using the
 * SAME classification and suggestion-text formatter the runtime reconciler uses ({@link
 * StrictSchemaClassifier}, {@code kekrop-database}) — never a forked copy. No database, no
 * connection: everything here is symbolic.
 * <p>Snapshot artifacts: {@code DATABASE-HANDLER-ORACLE-11}.
 * <p>Framework-owned columns: {@code DATABASE-HANDLER-ORACLE-7}.
 * <p>
 * <b>Three known, deliberate limitations, all recorded rather than silently assumed correct:</b>
 * <ul>
 *   <li><b>The physical table-name prefix is read from {@code kekrop.properties} when present on the
 *       build's own output</b> — {@link #resolveTableNamePrefix} reads
 *       {@code database.table-name-prefix} via {@link Context#readResource}, the SAME key {@code
 *       KekropDatabaseConfigLoader} reads at runtime, defaulting to {@link #DEFAULT_TABLE_NAME_PREFIX}
 *       when the file or the key is absent — a documented minimal mirror of that loader's own trivial
 *       string-with-default read (no compile dependency on {@code kekrop-database-core}, and
 *       {@code KekropConfigSource}'s own classloader-scanning/env-var machinery does not fit this
 *       {@code classesDir}-relative, single-location read model at all). <b>A prefix overridden ONLY at
 *       deploy time — an environment variable or a system property — is invisible at build time</b>: this
 *       oracle can only ever see what the project's own {@code kekrop.properties} file, copied into this
 *       build's {@code classesDir}, declares. A project relying on a deploy-time-only override must author
 *       its change-log entries using the PHYSICAL names that override actually produces, not the ones this
 *       oracle (or the file) would compute — a residual gap recorded here, not silently guessed around.</li>
 *   <li><b>A column's type/shape mismatch is now detected for EVERY column, touched by an entry or not
 *       (closes the format gap of name-only snapshots).</b> The
 *       release's own embedded {@code snapshot} now carries full column shapes ({@link SnapshotTable}), not only names, so a column carried forward untouched since before the change log
 *       began still has a real, known shape to compare the current model against.</li>
 *   <li><b>Only a genuine PHYSICAL TYPE difference is destructive — length/precision/scale/notNull-only
 *       differences are not.</b> Mirrors {@code SchemaReconciler#differentPhysicalType} (a
 *       same-type length/precision/scale difference is a widen/narrow the database itself arbitrates, never
 *       destructive; a lone {@code notNull} difference is a "relax/set NOT NULL" alter, also never
 *       destructive) — {@code STRING}/{@code ENUM} are the same physical type, the
 *       identical carve-out.</li>
 * </ul>
 */
public final class ForgottenEntryOracle {

    /**
     * The snapshot artifact's own bare name, joined onto {@code schema-changes/<database name>/} —
     * relative to {@link Context#registerBuildArtifact(String, byte[])}'s own {@code kekrop} sibling build
     * directory, never {@code classesDir} (see {@link #writeSnapshot}).
     */
    private static final String SNAPSHOT_FILE_NAME = "snapshot";

    /**
     * The STRUCTURED current-model artifact's own bare name, a sibling of {@link #SNAPSHOT_FILE_NAME} under
     * the SAME per-database directory — see {@link #writeStructuredSnapshot}'s own
     * Javadoc for why this is a SECOND artifact, never a replacement of the plain-text one.
     * <p>
     * Package-visible (not {@code private}): {@code SchemaChangesSealer} reads this SAME bare
     * name back, joined onto the identical {@link #SNAPSHOT_DIRECTORY}/{@code <database name>} path this
     * class itself writes to, but resolved against a PLAIN {@code target/kekrop/...} filesystem path rather
     * than through {@link Context} (a sealing action runs outside any engine run) — see that class's own
     * Javadoc for the full resolution.
     */
    static final String STRUCTURED_SNAPSHOT_FILE_NAME = "current-model.yaml";

    /**
     * The snapshot artifact's own directory, relative to {@link Context#registerBuildArtifact(String,
     * byte[])}'s {@code kekrop} sibling build directory — deliberately NOT {@link
     * SchemaChangeLogGenerator#SCHEMA_CHANGES_ROOT} (that constant is {@code classesDir}-relative, the root
     * {@code Context#readResource}/{@code listResourceNames} resolve the SOURCE {@code current.yaml}/
     * {@code v<version>.yaml} tree against; this artifact lives under a DIFFERENT root entirely),
     * even though both happen to share the literal segment {@code schema-changes}.
     * Package-visible for the identical reason {@link #STRUCTURED_SNAPSHOT_FILE_NAME} is.
     */
    static final String SNAPSHOT_DIRECTORY = "schema-changes";

    /**
     * The project resource {@link #resolveTableNamePrefix} reads, relative to {@code classesDir} — the
     * SAME {@code kekrop.properties} file {@code org.kekrop.lifecycle.KekropConfigSource} resolves via a
     * classloader scan at runtime (a different mechanism, not reachable/appropriate here — see this
     * class's own Javadoc). A project's {@code src/main/resources/kekrop.properties} lands here once
     * {@code process-resources} copies it into {@code classesDir}, the identical resource root the
     * schema-changes tree itself is read from.
     */
    static final String KEKROP_PROPERTIES_RESOURCE = "kekrop.properties";

    /**
     * The property key {@link #resolveTableNamePrefix} reads — the identical {@code prefix.key} shape
     * {@code KekropDatabaseConfigLoader}'s own {@code KEY_TABLE_NAME_PREFIX} ({@code "table-name-prefix"})
     * resolves under its {@code "database"} prefix.
     */
    static final String TABLE_NAME_PREFIX_KEY = "database.table-name-prefix";

    /**
     * The framework's own default {@code database.table-name-prefix} — the literal value {@code
     * org.kekrop.database.core.config.KekropDatabaseConfig#DEFAULT_TABLE_NAME_PREFIX} carries, copied by
     * value (no compile dependency on {@code kekrop-database-core}), used when {@code kekrop.properties}
     * is absent, or present but silent on this key.
     */
    static final String DEFAULT_TABLE_NAME_PREFIX = "kekrop_";

    /**
     * Every {@code kekrop}-prefixed member name {@code TableHandler} reserves UNCONDITIONALLY for a
     * framework-owned column (mirrored here by value, — the identical literal set {@code
     * TableHandler#VERSION_ATTRIBUTE_NAME}/{@code CREATED_AT_ATTRIBUTE_NAME}/{@code
     * UPDATED_AT_ATTRIBUTE_NAME}/{@code EXTERNAL_ID_ATTRIBUTE_NAME} carry). {@link #buildPlan} never
     * classifies a newly-added column of one of these names as a plain destructive {@code NOT NULL}
     * {@code AddColumn} — see {@link #planFrameworkOwnedColumnAdd}.
     * <p>
     * <p>Runtime agreement: {@code DATABASE-HANDLER-ORACLE-8}.
     */
    static final Set<String> FRAMEWORK_OWNED_COLUMNS =
            Set.of("version", "created_at", "updated_at", "external_id");

    /** The one framework-owned column whose runtime triple uses a GENERATED per-row value, never a seed. */
    private static final String EXTERNAL_ID_COLUMN = "external_id";

    private ForgottenEntryOracle() {}

    /**
     * Resolves {@code logicalTableName} (as {@code TableHandler.tableLogicalName} computes it) into the
     * physical name this oracle diffs against — {@link #resolveTableNamePrefix}'s own prefix, prepended.
     *
     * @param ctx               the current run's mediator, never {@code null}
     * @param logicalTableName  the entity's own logical (prefix-free) table name, never {@code null}
     * @return the resolved physical table name, never {@code null}
     */
    @NotNull
    public static String assumedPhysicalTableName(
            @NotNull Context ctx, @NotNull String logicalTableName) {
        return resolveTableNamePrefix(ctx) + logicalTableName;
    }

    /**
     * Reads {@code database.table-name-prefix} from {@value #KEKROP_PROPERTIES_RESOURCE} in this build's
     * own output ({@link Context#readResource}), defaulting to {@link #DEFAULT_TABLE_NAME_PREFIX} when the
     * file or the key is absent — see this class's own Javadoc for the file-only-source limitation.
     */
    @NotNull
    private static String resolveTableNamePrefix(@NotNull Context ctx) {
        byte[] content = ctx.readResource(KEKROP_PROPERTIES_RESOURCE);
        if (content == null) {
            return DEFAULT_TABLE_NAME_PREFIX;
        }
        Properties properties = new Properties();
        try (ByteArrayInputStream in = new ByteArrayInputStream(content)) {
            properties.load(in);
        } catch (IOException | IllegalArgumentException e) {
            // Properties.load signals a malformed unicode escape with IllegalArgumentException, not
            // IOException.
            throw new KekropDatabaseException(
                    "failed to parse '"
                            + KEKROP_PROPERTIES_RESOURCE
                            + "' while "
                            + "resolving '"
                            + TABLE_NAME_PREFIX_KEY
                            + "' for the SE.7 forgotten-entry oracle",
                    e);
        }
        return properties.getProperty(TABLE_NAME_PREFIX_KEY, DEFAULT_TABLE_NAME_PREFIX);
    }

    /**
     * The single entry point {@code TableHandler#runComplete} calls: reads/validates/bakes the WHOLE
     * {@code kekrop/schema-changes/} tree ({@link SchemaChangeLogGenerator#generateAll}) and runs {@link
     * #check} for every database found — {@code ChangeLogYamlDatabase} itself stays package-private
     * ('s own "no public parsed-tree type" posture), so this is the ONLY method a caller outside this
     * package ever needs.
     *
     * @param ctx          the current run's mediator, never {@code null}
     * @param currentModel every {@code @Table} entity's own full table shape this run, keyed by the
     *                     resolved physical table name ({@link #assumedPhysicalTableName}), never
     *                     {@code null}
     * @throws KekropDatabaseException naming every schema-changes syntax/validation violation, or
     * every unexplained destructive difference and suggested
     *                                 entry text, or a head-release convergence conflict
     */
    public static void checkAll(
            @NotNull Context ctx,
            @NotNull Map<@NotNull String, @NotNull SnapshotTable> currentModel) {
        for (ChangeLogYamlDatabase database : SchemaChangeLogGenerator.generateAll(ctx)) {
            check(ctx, database, currentModel);
        }
    }

    /**
     * Runs the whole check for one already-parsed, already-validated database: writes the current
     * model's own deterministic snapshots (both artifacts, § "snapshot writing" below), then delegates the
     * actual green/red decision to {@link #evaluate} — the Context-free half a caller with no live engine
     * run reuses directly (own sealing action).
     */
    private static void check(
            @NotNull Context ctx,
            @NotNull ChangeLogYamlDatabase database,
            @NotNull Map<@NotNull String, @NotNull SnapshotTable> currentModel) {
        writeSnapshot(ctx, database, currentModel);
        writeStructuredSnapshot(ctx, database, currentModel);

        if (database.releases().isEmpty()) {
            ctx.log()
                    .info(
                            "schema-changes: database '"
                                    + database.name()
                                    + "' has no sealed release yet "
                                    + "— the forgotten-entry oracle is vacuous until the first release.");
            return;
        }

        evaluate(database, currentModel);
    }

    /**
     * The Context-free half of {@link #check} — the SAME green/red classification, factored out
     * so a caller with no live {@link Context}/engine run (the sealing action, which runs at a
     * consumer's own release step, entirely outside any {@link org.kekrop.engine.KekropEngine} run) reuses
     * the identical logic rather than a second, forked copy of it. Vacuous — returns normally, without
     * reading anything else — when {@code database} has no sealed release yet,
     * mirroring {@link #check}'s own early return for that case (minus the informational log line, which
     * needs a {@link Context} this method deliberately does not take).
     *
     * @param database     the already-parsed, already-validated database, never {@code null}
     * @param currentModel every {@code @Table} entity's own full table shape, keyed by the resolved
     *                     physical table name ({@link #assumedPhysicalTableName}), never {@code null}
     * @throws KekropDatabaseException naming every unexplained destructive difference and suggested entry
     *                                 text, or a head-release convergence conflict
     */
    static void evaluate(
            @NotNull ChangeLogYamlDatabase database,
            @NotNull Map<@NotNull String, @NotNull SnapshotTable> currentModel) {
        if (database.releases().isEmpty()) {
            return;
        }

        List<String> conflicts = new ArrayList<>();
        Map<String, SnapshotTable> parentSnapshot = convergedHeadSnapshot(database, conflicts);
        if (!conflicts.isEmpty()) {
            StringBuilder message =
                    new StringBuilder(
                            "schema-changes forgotten-entry check for database '"
                                    + database.name()
                                    + "': its head releases do not converge on a single expected schema:\n");
            for (String conflict : conflicts) {
                message.append("  - ").append(conflict).append('\n');
            }
            throw new KekropDatabaseException(message.toString());
        }
        if (parentSnapshot == null) {
            // Every head named in 'after' failed to resolve — already reported by
            // SchemaChangeLogValidator
            // against this SAME database's tree; nothing further this oracle can honestly check.
            return;
        }

        Map<String, Map<String, ColumnShape>> expected =
                applyCurrentEntries(database, parentSnapshot);
        List<StrictSchemaOperation> plan = buildPlan(expected, currentModel);
        List<StrictSchemaOperation> destructive = new ArrayList<>();
        for (StrictSchemaOperation operation : plan) {
            if (StrictSchemaClassifier.isDestructive(operation, plan)) {
                destructive.add(operation);
            }
        }
        if (!destructive.isEmpty()) {
            throw new KekropDatabaseException(refusalMessage(database.name(), plan, destructive));
        }
    }

    // --- snapshot writing
    // -------------------------------------------------------------------------------

    private static void writeSnapshot(
            @NotNull Context ctx,
            @NotNull ChangeLogYamlDatabase database,
            @NotNull Map<String, SnapshotTable> currentModel) {
        byte[] content = renderSnapshot(currentModel);
        String relativePath = SNAPSHOT_DIRECTORY + "/" + database.name() + "/" + SNAPSHOT_FILE_NAME;
        // RegisterBuildArtifact overwrites unconditionally (no collision
        // guard beyond overwrite-own-output, Context#registerBuildArtifact's own documented
        // contract), so
        // the read-before-write "skip when byte-identical" idiom this call used to need — back when
        // it went
        // through registerResource's own unconditional-collision guard — is no longer necessary at
        // all.
        ctx.registerBuildArtifact(relativePath, content);
    }

    /**
     * Writes the SAME current model a SECOND time, in the STRUCTURED YAML shape {@link
     * SchemaChangeLogParser#renderSnapshotYaml}/{@link SchemaChangeLogParser#parseSnapshot} already own —
     * the identical shape a sealed release's own embedded {@code snapshot:} field carries — to {@link
     * #STRUCTURED_SNAPSHOT_FILE_NAME}, a sibling of {@link #SNAPSHOT_FILE_NAME} under the SAME per-database
     * directory.
     * <p>
     * <b>Why a second artifact, never a replacement of {@link #renderSnapshot}'s own plain-text one.</b>
     * The plain-text format is this class's own internal diagnostic rendering (a human-readable one-off,
     * never re-parsed by anything) and stays exactly as it was, unchanged, so its own byte-stability tests
     * keep pinning it. The sealing action needs the current model back in STRUCTURED form —
     * "the current-model snapshot embedded (full column shapes)", per its
     * requirement — so it can embed it, and independently re-run {@link #evaluate} against it,
     * without forking either {@link SchemaChangeLogParser}'s own snapshot format or this class's own
     * classification logic. Written on EVERY build, exactly like {@link #renderSnapshot}'s own artifact,
     * regardless of whether any release exists yet — the sealing action's own precondition on it (a prior
     * {@code compile}/{@code process-classes} must have produced it) holds the moment ANY build reaches
     * this point, release or no release.
     */
    private static void writeStructuredSnapshot(
            @NotNull Context ctx,
            @NotNull ChangeLogYamlDatabase database,
            @NotNull Map<String, SnapshotTable> currentModel) {
        Map<String, Object> node = SchemaChangeLogParser.renderSnapshotYaml(currentModel);
        byte[] content = new Yaml().dump(node).getBytes(StandardCharsets.UTF_8);
        String relativePath =
                SNAPSHOT_DIRECTORY + "/" + database.name() + "/" + STRUCTURED_SNAPSHOT_FILE_NAME;
        ctx.registerBuildArtifact(relativePath, content);
    }

    /**
     * Deterministic, formatting-stable text serialization: table names sorted, column/index/foreign-key
     * lines sorted within each table — two runs over an unchanged model produce byte-identical content
     * regardless of the per-run entity-processing order (the engine's own file-walk order is not
     * guaranteed stable). Carries full column shapes plus indexes/foreign keys (this format's own stated
     * scope) — indexes/FKs are recorded for completeness only, never read back by {@link #buildPlan}
     * (never destructive).
     */
    static byte @NotNull [] renderSnapshot(@NotNull Map<String, SnapshotTable> currentModel) {
        List<String> tableNames = new ArrayList<>(currentModel.keySet());
        Collections.sort(tableNames);
        StringBuilder text = new StringBuilder();
        for (String table : tableNames) {
            text.append("table ").append(table).append('\n');
            SnapshotTable tableShape = currentModel.get(table);

            List<ColumnShape> columns = new ArrayList<>(tableShape.columns());
            columns.sort(Comparator.comparing(ColumnShape::name));
            for (ColumnShape column : columns) {
                text.append("  column ")
                        .append(column.name())
                        .append(" type=")
                        .append(column.type())
                        .append(" length=")
                        .append(column.length())
                        .append(" precision=")
                        .append(column.precision())
                        .append(" scale=")
                        .append(column.scale())
                        .append(" notNull=")
                        .append(column.notNull());
                // Only a declared collation is written (DATABASE-HANDLER-ORACLE-2), so a model
                // without one renders exactly as before.
                if (column.collation() != null) {
                    text.append(" collation=").append(column.collation());
                }
                text.append('\n');
            }

            List<SnapshotTable.Index> indexes = new ArrayList<>(tableShape.indexes());
            indexes.sort(
                    Comparator.comparing(
                            (SnapshotTable.Index index) -> String.join(",", index.columns())));
            for (SnapshotTable.Index index : indexes) {
                text.append("  index columns=")
                        .append(index.columns())
                        .append(" unique=")
                        .append(index.unique())
                        .append(" where=")
                        .append(index.where())
                        .append('\n');
            }

            List<SnapshotTable.ForeignKey> foreignKeys = new ArrayList<>(tableShape.foreignKeys());
            foreignKeys.sort(Comparator.comparing(SnapshotTable.ForeignKey::column));
            for (SnapshotTable.ForeignKey foreignKey : foreignKeys) {
                text.append("  foreignKey column=")
                        .append(foreignKey.column())
                        .append(" referencedTable=")
                        .append(foreignKey.referencedTable())
                        .append('\n');
            }
        }
        return text.toString().getBytes(StandardCharsets.UTF_8);
    }

    // --- head convergence
    // --------------------------------------------------------------------------------

    /**
     * Merges every head release's own DECLARED {@code snapshot} (never a recomputation — {@link
     * SchemaChangeLogValidator}'s own Javadoc states why) requiring every head to declare the EXACT SAME
     * schema (own "two heads must converge" requirement — a stricter posture than {@link
     * SchemaChangeLogValidator}'s own permissive per-entry existence check, which only ever unions heads
     * for a narrower purpose). A head named in some release's {@code after} but itself unresolvable is
     * skipped — {@link SchemaChangeLogValidator} already reported that as its own violation against this
     * database's tree.
     *
     * @param conflicts appended with one message per disagreeing head pair, naming the conflicting
     *                  table/columns
     * @return the single agreed-upon snapshot (table → its {@link SnapshotTable}), or {@code null} when no
     *         head resolved at all
     */
    @Nullable
    private static Map<String, SnapshotTable> convergedHeadSnapshot(
            @NotNull ChangeLogYamlDatabase database, @NotNull List<String> conflicts) {
        Map<String, ChangeLogYamlRelease> byId = new LinkedHashMap<>();
        for (ChangeLogYamlRelease release : database.releases()) {
            byId.put(release.id(), release);
        }
        List<String> heads = database.heads();

        Map<String, SnapshotTable> merged = null;
        String mergedFromHead = null;
        for (String headId : heads) {
            ChangeLogYamlRelease head = byId.get(headId);
            if (head == null) {
                continue;
            }
            Map<String, SnapshotTable> thisSnapshot = head.snapshot();
            if (merged == null) {
                merged = thisSnapshot;
                mergedFromHead = headId;
            } else {
                String conflict = describeSnapshotConflict(thisSnapshot, merged);
                if (conflict != null) {
                    conflicts.add(
                            "head '"
                                    + mergedFromHead
                                    + "' and head '"
                                    + headId
                                    + "' disagree: "
                                    + conflict);
                }
            }
        }
        return merged;
    }

    /**
     * Names the FIRST table (in sorted order, for determinism) whose column NAME set disagrees between the
     * two heads, or {@code null} when both declare the identical column set for every table. Compares
     * column NAMES only (never full shapes) — two heads independently sealing the SAME column with a
     * genuinely different type is already an authored, reviewable YAML difference a human sealing two
     * branches would notice; this check exists to catch the structural case (a column present under one
     * head and absent under the other), which the DAG walk itself cannot otherwise detect.
     */
    @Nullable
    private static String describeSnapshotConflict(
            @NotNull Map<String, SnapshotTable> a, @NotNull Map<String, SnapshotTable> b) {
        Set<String> tables = new TreeSet<>();
        tables.addAll(a.keySet());
        tables.addAll(b.keySet());
        for (String table : tables) {
            Set<String> columnsA = columnNamesOf(a.get(table));
            Set<String> columnsB = columnNamesOf(b.get(table));
            if (!columnsA.equals(columnsB)) {
                Set<String> onlyInA = new TreeSet<>(columnsA);
                onlyInA.removeAll(columnsB);
                Set<String> onlyInB = new TreeSet<>(columnsB);
                onlyInB.removeAll(columnsA);
                return "table '"
                        + table
                        + "': only in the first head "
                        + onlyInA
                        + ", only in the second head "
                        + onlyInB;
            }
        }
        return null;
    }

    @NotNull
    private static Set<String> columnNamesOf(@Nullable SnapshotTable table) {
        if (table == null) {
            return Set.of();
        }
        Set<String> names = new LinkedHashSet<>();
        for (ColumnShape column : table.columns()) {
            names.add(column.name());
        }
        return names;
    }

    // --- applying current.yaml on top of the converged parent snapshot
    // -----------------------------------

    /**
     * Applies {@code database.current}'s entries, in order, on top of the converged head snapshot —
     * {@code table -> (column name -> its full, always-known shape)}. Unlike the original landing,
     * there is no "unknown type" state any more: every column's shape is known from the START (the
     * embedded release snapshot now carries full shapes), so a column never touched by
     * any entry still carries a real shape to diff the current model against.
     */
    @NotNull
    private static Map<String, Map<String, ColumnShape>> applyCurrentEntries(
            @NotNull ChangeLogYamlDatabase database,
            @NotNull Map<String, SnapshotTable> parentSnapshot) {
        Map<String, Map<String, ColumnShape>> state = new LinkedHashMap<>();
        for (Map.Entry<String, SnapshotTable> entry : parentSnapshot.entrySet()) {
            Map<String, ColumnShape> columns = new LinkedHashMap<>();
            for (ColumnShape column : entry.getValue().columns()) {
                columns.put(column.name(), column);
            }
            state.put(entry.getKey(), columns);
        }
        for (ChangeLogYamlEntry entry : database.current()) {
            applyEntry(entry, state);
        }
        return state;
    }

    private static void applyEntry(
            @NotNull ChangeLogYamlEntry entry,
            @NotNull Map<String, Map<String, ColumnShape>> state) {
        switch (entry.body()) {
            case ChangeLogYamlEntryBody.Declarative declarative ->
                    applyOperation(declarative.operation(), state);
            case ChangeLogYamlEntryBody.JavaClass javaClass -> {
                // Mirrors change-type: a Java-class entry's own `affects` never alters the column
                // SET
                // (SchemaChangeLogValidator's own comment), only the shape this oracle now knows
                // for it.
                Map<String, ColumnShape> columns = state.get(javaClass.table());
                if (columns != null) {
                    columns.put(javaClass.affects().name(), javaClass.affects());
                }
            }
        }
    }

    private static void applyOperation(
            @NotNull ChangeLogYamlOperation operation,
            @NotNull Map<String, Map<String, ColumnShape>> state) {
        switch (operation) {
            case ChangeLogYamlOperation.RenameColumn renameColumn -> {
                Map<String, ColumnShape> columns = state.get(renameColumn.table());
                if (columns != null) {
                    ColumnShape shape = columns.remove(renameColumn.from());
                    if (shape != null) {
                        columns.put(
                                renameColumn.to(),
                                new ColumnShape(
                                        renameColumn.to(),
                                        shape.type(),
                                        shape.length(),
                                        shape.precision(),
                                        shape.scale(),
                                        shape.notNull(),
                                        // A rename keeps the collation (RENAME COLUMN does,
                                        // DATABASE-HANDLER-ORACLE-4).
                                        shape.collation()));
                    }
                }
            }
            case ChangeLogYamlOperation.RenameTable renameTable -> {
                Map<String, ColumnShape> columns = state.remove(renameTable.from());
                state.put(renameTable.to(), columns == null ? new LinkedHashMap<>() : columns);
            }
            case ChangeLogYamlOperation.DropColumn dropColumn -> {
                Map<String, ColumnShape> columns = state.get(dropColumn.table());
                if (columns != null) {
                    columns.remove(dropColumn.column());
                }
            }
            case ChangeLogYamlOperation.DropTable dropTable -> state.remove(dropTable.table());
            case ChangeLogYamlOperation.AddColumn addColumn ->
                    state.computeIfAbsent(addColumn.table(), ignored -> new LinkedHashMap<>())
                            .put(addColumn.column().name(), addColumn.column());
            case ChangeLogYamlOperation.ChangeType changeType -> {
                Map<String, ColumnShape> columns = state.get(changeType.table());
                if (columns != null) {
                    columns.put(changeType.column(), changeType.to());
                }
            }
        }
    }

    // --- diffing expected schema against the current model
    // -----------------------------------------------

    /**
     * Builds the synthetic {@link StrictSchemaOperation} plan {@link StrictSchemaClassifier} classifies —
     * only the four kinds it (and its own suggestion formatter) actually act on: {@code CreateTable}/{@code
     * AddColumn}/{@code DropColumn}/{@code DropTable}. A brand-new table (absent from {@code expected}) is
     * never diffed column-by-column — a whole new table is never destructive, the identical
     * exemption {@code SchemaReconciler#planNewTable} already applies at runtime.
     */
    @NotNull
    private static List<StrictSchemaOperation> buildPlan(
            @NotNull Map<String, Map<String, ColumnShape>> expected,
            @NotNull Map<String, SnapshotTable> currentModel) {
        List<StrictSchemaOperation> plan = new ArrayList<>();

        for (Map.Entry<String, Map<String, ColumnShape>> entry : expected.entrySet()) {
            String table = entry.getKey();
            Map<String, ColumnShape> expectedColumns = entry.getValue();
            SnapshotTable currentTable = currentModel.get(table);
            if (currentTable == null) {
                plan.add(new StrictSchemaOperation.DropTable(table));
                continue;
            }
            Map<String, ColumnShape> currentByName = byName(currentTable.columns());
            for (Map.Entry<String, ColumnShape> expectedColumn : expectedColumns.entrySet()) {
                ColumnShape currentShape = currentByName.get(expectedColumn.getKey());
                if (currentShape == null) {
                    plan.add(new StrictSchemaOperation.DropColumn(table, expectedColumn.getKey()));
                    continue;
                }
                // A type mismatch is modelled as the identical drop+recreate pair the runtime
                // diff uses, over the SAME table/column name — StrictSchemaClassifier's own pairing
                // detection (hasMatchingDropColumn/hasMatchingAddColumn) then recognizes it and
                // suggests
                // change-type, never a stray rename/add-column, exactly as it does for the
                // runtime's own
                // genuine pair. Only a genuine PHYSICAL type difference counts (mirrors
                // SchemaReconciler#differentPhysicalType) — length/precision/scale/notNull-only
                // differences
                // are never destructive ('s own AlterColumnLength/AlterColumnNotNull carve-outs)
                // and are therefore never represented in this synthetic plan at all.
                if (differentPhysicalType(currentShape.type(), expectedColumn.getValue().type())) {
                    plan.add(new StrictSchemaOperation.DropColumn(table, expectedColumn.getKey()));
                    plan.add(
                            new StrictSchemaOperation.AddColumn(
                                    table, expectedColumn.getKey(), currentShape.notNull()));
                }
            }
        }

        for (Map.Entry<String, SnapshotTable> entry : currentModel.entrySet()) {
            String table = entry.getKey();
            Map<String, ColumnShape> expectedColumns = expected.get(table);
            if (expectedColumns == null) {
                plan.add(new StrictSchemaOperation.CreateTable(table));
                continue;
            }
            for (ColumnShape column : entry.getValue().columns()) {
                if (expectedColumns.containsKey(column.name())) {
                    continue;
                }
                if (FRAMEWORK_OWNED_COLUMNS.contains(column.name())) {
                    planFrameworkOwnedColumnAdd(table, column, plan);
                } else {
                    plan.add(
                            new StrictSchemaOperation.AddColumn(
                                    table, column.name(), column.notNull()));
                }
            }
        }

        return plan;
    }

    /**
     * Models a newly-added framework-owned column ({@link #FRAMEWORK_OWNED_COLUMNS}) the same
     * nullable-add-then-tighten way the runtime reconciler's own seeding triple does (Decision
     * 1's "Framework-owned exemption") — never a single {@code NOT NULL} {@code AddColumn}, which {@link
     * StrictSchemaClassifier#isDestructive} would otherwise flag. {@code external_id} gets its own
     * generated-backfill member ({@link StrictSchemaOperation.BackfillGeneratedExternalId}, mirroring
     * {@code SchemaReconciler#planGeneratedExternalIdColumnAdd}); every other framework-owned name gets the
     * plain seeded-backfill member ({@link StrictSchemaOperation.BackfillColumn}, mirroring {@code
     * SchemaReconciler#planSeededColumnAdd}). The runtime uses a timestamp backfill for {@code
     * created_at}/{@code updated_at}; the model's shared member gives the same verdict
     * (see {@link #FRAMEWORK_OWNED_COLUMNS}).
     * None of the three synthesized operations is ever destructive: the {@code AddColumn} is forced
     * nullable, and neither {@code BackfillColumn}/{@code BackfillGeneratedExternalId} nor {@code
     * SetNotNull} is ever classified destructive by {@link StrictSchemaClassifier#isDestructive}.
     */
    private static void planFrameworkOwnedColumnAdd(
            @NotNull String table,
            @NotNull ColumnShape column,
            @NotNull List<StrictSchemaOperation> plan) {
        plan.add(new StrictSchemaOperation.AddColumn(table, column.name(), false));
        if (EXTERNAL_ID_COLUMN.equals(column.name())) {
            plan.add(new StrictSchemaOperation.BackfillGeneratedExternalId(table));
        } else {
            plan.add(new StrictSchemaOperation.BackfillColumn(table));
        }
        plan.add(new StrictSchemaOperation.SetNotNull(table));
    }

    /**
     * Mirrors {@code SchemaReconciler#differentPhysicalType} verbatim: {@code
     * STRING}/{@code ENUM} are the SAME physical type — a dialect renders both as {@code varchar(length)}
     * and introspection can only ever report {@code STRING} back — so neither direction is ever a mismatch.
     * Duplicated rather than shared (unlike {@link StrictSchemaClassifier}'s own classification/formatter,
     * explicit "share, do not fork" requirement): this is a tiny, stable, dependency-free pure
     * predicate over {@link ColumnType} alone, not the deep classification logic that requirement targets.
     */
    private static boolean differentPhysicalType(
            @NotNull ColumnType actual, @NotNull ColumnType desired) {
        if (actual == desired) {
            return false;
        }
        return !((actual == ColumnType.STRING && desired == ColumnType.ENUM)
                || (actual == ColumnType.ENUM && desired == ColumnType.STRING));
    }

    @NotNull
    private static Map<String, ColumnShape> byName(@NotNull List<ColumnShape> columns) {
        Map<String, ColumnShape> result = new LinkedHashMap<>();
        for (ColumnShape column : columns) {
            result.put(column.name(), column);
        }
        return result;
    }

    /**
     * Builds the {@link KekropDatabaseException} message {@link #check} throws — the SAME shape {@code
     * SchemaReconciler#strictRefusalMessage} builds at runtime, sharing {@link
     * StrictSchemaClassifier#describeDestructiveOperation}/{@link StrictSchemaClassifier#suggestEntries}
     * verbatim (own "share the formatter" requirement) — worded for a build-time failure with
     * no plan ever executed, rather than a refused runtime reconcile.
     */
    @NotNull
    private static String refusalMessage(
            @NotNull String databaseName,
            @NotNull List<StrictSchemaOperation> plan,
            @NotNull List<StrictSchemaOperation> destructive) {
        StringBuilder message =
                new StringBuilder(
                        "Schema-changes forgotten-entry check failed for database '"
                                + databaseName
                                + "': the "
                                + "current model holds "
                                + destructive.size()
                                + " destructive difference(s) against "
                                + "the change log, not covered by a change-log entry. "
                                + "Offending difference(s):\n");
        for (StrictSchemaOperation operation : destructive) {
            message.append("  - ")
                    .append(StrictSchemaClassifier.describeDestructiveOperation(operation))
                    .append('\n');
        }
        message.append(
                "Suggested change-log entry text (one suggestion per plausible intent — paste the "
                        + "one(s) matching your actual intent into current.yaml):\n");
        for (String suggestion : StrictSchemaClassifier.suggestEntries(plan, destructive)) {
            message.append(suggestion).append('\n');
        }
        return message.toString();
    }
}
