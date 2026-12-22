package org.kekrop.database.handler.changelog;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.ColumnType;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.YAMLException;

/**
 * Reads and parses one database's {@code kekrop/schema-changes/<database name>/} directory
 * into a {@link ChangeLogYamlDatabase} — syntax-level validation only (a malformed YAML
 * document, a missing/blank required field, an unknown operation kind, a duplicate entry id within one
 * file); the DAG/existence checks that need more than one file's own content are
 * {@link SchemaChangeLogValidator}'s job, run afterward against the structures this class already built.
 * <p>
 * <b>Every violation is collected, never thrown per-file.</b> A malformed entry is skipped (never added to
 * the result) and its own violation recorded, so parsing continues over the rest of the tree — mirroring
 * this module's own {@code TableHandler} "complete report, not first-failure" idiom, scaled from one entity
 * to a whole database's own file tree.
 * <p>
 * <b>The Entry YAML syntax</b> (facts {@code DATABASE-HANDLER-YAML-4}, {@code DATABASE-HANDLER-YAML-5}):
 * one mapping per entry, an {@code id} plus EXACTLY one of {@link #OPERATION_KEYS}. The exact field shape
 * per operation kind, and the file-level schema for {@code current.yaml}/{@code v<version>.yaml}, are
 * recorded in full in facts DATABASE-HANDLER-YAML-1 to DATABASE-HANDLER-YAML-12 — this class is
 * that record's one implementation, kept in step by construction (no second, drifting copy of the schema).
 * <p>
 * <b>Nothing non-source ever lands in this directory.</b> An earlier
 * revision of {@link ForgottenEntryOracle} wrote its own diagnostic snapshot artifact into this SAME
 * directory via {@code Context#registerResource}, which required this parser to recognize and silently
 * skip that one reserved file name. That artifact now writes OUTSIDE {@code classesDir} entirely (via
 * {@code Context#registerBuildArtifact}, see fact DATABASE-HANDLER-ORACLE-11), so this directory carries
 * only {@code current.yaml}/{@code v<version>.yaml} again, exactly as this class's own file-level schema
 * states — no carve-out needed.
 */
final class SchemaChangeLogParser {

    private static final String CURRENT_FILE_NAME = "current.yaml";
    private static final Pattern RELEASE_FILE_PATTERN = Pattern.compile("^v.+\\.yaml$");
    private static final String YAML_SUFFIX = ".yaml";

    private static final Set<String> OPERATION_KEYS =
            Set.of(
                    "rename-column",
                    "rename-table",
                    "drop-column",
                    "drop-table",
                    "add-column",
                    "change-type",
                    "java");

    /** Distinguishes a genuinely empty YAML document ({@code null}) from one that failed to parse at all. */
    private static final Object SYNTAX_ERROR = new Object();

    private SchemaChangeLogParser() {}

    /**
     * Parses one database's schema-changes directory.
     *
     * @param source     the resource reads go through — either build-time ({@link ChangeLogSource#ofContext})
     *                   or release-time ({@link ChangeLogSource#ofDirectory}), never {@code null}
     * @param dbName     the database (directory) name, never {@code null}
     * @param violations the shared, run-wide violation collector, never {@code null}
     * @return the parsed database, or {@code null} if {@code dbName} does not actually name a directory
     *         (a stray file sitting directly under {@link SchemaChangeLogGenerator#SCHEMA_CHANGES_ROOT} —
     *         reported as a violation)
     */
    @Nullable
    static ChangeLogYamlDatabase parseDatabase(
            @NotNull ChangeLogSource source,
            @NotNull String dbName,
            @NotNull List<String> violations) {
        String dbPath = SchemaChangeLogGenerator.SCHEMA_CHANGES_ROOT + "/" + dbName;
        if (source.read(dbPath) != null) {
            violations.add(
                    "'"
                            + dbPath
                            + "': expected a database directory directly under '"
                            + SchemaChangeLogGenerator.SCHEMA_CHANGES_ROOT
                            + "', found a file instead");
            return null;
        }

        List<ChangeLogYamlEntry> current = List.of();
        List<ChangeLogYamlRelease> releases = new ArrayList<>();
        for (String child : source.list(dbPath)) {
            String childPath = dbPath + "/" + child;
            byte[] bytes = source.read(childPath);
            if (bytes == null) {
                violations.add(
                        "database '"
                                + dbName
                                + "': unexpected subdirectory '"
                                + child
                                + "' under its schema-changes directory — only 'current.yaml' and 'v<version>.yaml' "
                                + "files are expected there");
                continue;
            }
            if (child.equals(CURRENT_FILE_NAME)) {
                current = parseCurrentFile(bytes, dbName, childPath, violations);
            } else if (RELEASE_FILE_PATTERN.matcher(child).matches()) {
                String releaseId = child.substring(0, child.length() - YAML_SUFFIX.length());
                ChangeLogYamlRelease release =
                        parseReleaseFile(bytes, dbName, childPath, releaseId, violations);
                if (release != null) {
                    releases.add(release);
                }
            } else {
                violations.add(
                        "database '"
                                + dbName
                                + "': unexpected file '"
                                + child
                                + "' under its schema-changes directory — expected 'current.yaml' or 'v<version>.yaml'");
            }
        }
        releases.sort(Comparator.comparing(ChangeLogYamlRelease::id));
        return new ChangeLogYamlDatabase(dbName, releases, current);
    }

    @NotNull
    private static List<ChangeLogYamlEntry> parseCurrentFile(
            byte[] bytes,
            @NotNull String dbName,
            @NotNull String path,
            @NotNull List<String> violations) {
        String context = "database '" + dbName + "', file '" + path + "'";
        Object raw = loadYaml(bytes, context, violations);
        if (raw == SYNTAX_ERROR || raw == null) {
            // null = a genuinely empty current.yaml, treated exactly like an absent one — no
            // violation.
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            violations.add(
                    context
                            + ": current.yaml must be a YAML list of entries, found "
                            + describe(raw));
            return List.of();
        }
        return parseEntries(list, context, violations);
    }

    @Nullable
    private static ChangeLogYamlRelease parseReleaseFile(
            byte[] bytes,
            @NotNull String dbName,
            @NotNull String path,
            @NotNull String releaseId,
            @NotNull List<String> violations) {
        String context = "database '" + dbName + "', file '" + path + "'";
        Object raw = loadYaml(bytes, context, violations);
        if (raw == SYNTAX_ERROR) {
            return null;
        }
        if (!(raw instanceof Map<?, ?> node)) {
            violations.add(
                    context
                            + ": must be a YAML mapping with 'checksum', 'snapshot' and optionally "
                            + "'after'/'entries', found "
                            + describe(raw));
            return null;
        }

        List<String> after = optionalStringList(node, "after", context, violations);
        String checksum = requireString(node, "checksum", context, violations);
        Object snapshotRaw = node.get("snapshot");
        Map<?, ?> snapshotNode = snapshotRaw instanceof Map<?, ?> m ? m : null;
        if (snapshotNode == null) {
            violations.add(context + ": missing required 'snapshot' mapping");
        }
        Object entriesRaw = node.get("entries");
        List<?> entriesList;
        if (entriesRaw == null) {
            entriesList = List.of();
        } else if (entriesRaw instanceof List<?> l) {
            entriesList = l;
        } else {
            entriesList = null;
            violations.add(context + ": 'entries' must be a YAML list");
        }
        if (checksum == null || snapshotNode == null || entriesList == null) {
            return null;
        }

        Map<String, SnapshotTable> snapshot = parseSnapshot(snapshotNode, context, violations);
        List<ChangeLogYamlEntry> entries = parseEntries(entriesList, context, violations);

        // Checksum verification over the RAW parsed subtree — formatting must never matter, only
        // content.
        Map<String, Object> canonicalPayload = new LinkedHashMap<>();
        canonicalPayload.put("after", node.get("after") == null ? List.of() : node.get("after"));
        canonicalPayload.put("entries", entriesList);
        canonicalPayload.put("snapshot", snapshotNode);
        String recomputed = CanonicalJson.sha256Hex(CanonicalJson.canonicalize(canonicalPayload));
        if (!recomputed.equals(checksum)) {
            violations.add(
                    context
                            + ": recorded checksum '"
                            + checksum
                            + "' does not match its content "
                            + "(recomputed '"
                            + recomputed
                            + "') — this sealed release file was edited after it was sealed");
        }

        return new ChangeLogYamlRelease(releaseId, after, entries, checksum, snapshot);
    }

    @NotNull
    private static List<ChangeLogYamlEntry> parseEntries(
            @NotNull List<?> rawEntries,
            @NotNull String context,
            @NotNull List<String> violations) {
        List<ChangeLogYamlEntry> entries = new ArrayList<>();
        Set<String> seenIds = new HashSet<>();
        for (Object rawEntry : rawEntries) {
            ChangeLogYamlEntry entry = parseEntry(rawEntry, context, violations);
            if (entry == null) {
                continue;
            }
            if (!seenIds.add(entry.id())) {
                violations.add(context + ": duplicate entry id '" + entry.id() + "'");
                continue;
            }
            entries.add(entry);
        }
        return entries;
    }

    @Nullable
    private static ChangeLogYamlEntry parseEntry(
            Object rawEntry, @NotNull String fileContext, @NotNull List<String> violations) {
        if (!(rawEntry instanceof Map<?, ?> node)) {
            violations.add(
                    fileContext + ": entry must be a YAML mapping, found " + describe(rawEntry));
            return null;
        }
        String id = requireString(node, "id", fileContext, violations);
        if (id == null) {
            return null;
        }
        String entryContext = fileContext + ", entry '" + id + "'";

        List<String> operationKeysFound = new ArrayList<>();
        for (Object key : node.keySet()) {
            String keyName = String.valueOf(key);
            if (keyName.equals("id")) {
                continue;
            }
            if (!OPERATION_KEYS.contains(keyName)) {
                violations.add(
                        entryContext
                                + ": unknown key '"
                                + keyName
                                + "' — expected 'id' plus exactly one "
                                + "of "
                                + OPERATION_KEYS);
                return null;
            }
            operationKeysFound.add(keyName);
        }
        if (operationKeysFound.size() != 1) {
            violations.add(
                    entryContext
                            + ": must carry exactly one operation key (one of "
                            + OPERATION_KEYS
                            + "), found "
                            + operationKeysFound.size()
                            + ": "
                            + operationKeysFound);
            return null;
        }

        String operationKey = operationKeysFound.getFirst();
        Object operationNode = node.get(operationKey);
        if (!(operationNode instanceof Map<?, ?> operationMap)) {
            violations.add(
                    entryContext
                            + ": operation '"
                            + operationKey
                            + "' must be a YAML mapping, found "
                            + describe(operationNode));
            return null;
        }
        ChangeLogYamlEntryBody body =
                parseOperation(operationKey, operationMap, entryContext, violations);
        if (body == null) {
            return null;
        }
        String checksum = CanonicalJson.sha256Hex(CanonicalJson.canonicalize(node));
        return new ChangeLogYamlEntry(id, body, checksum);
    }

    @Nullable
    private static ChangeLogYamlEntryBody parseOperation(
            @NotNull String key,
            @NotNull Map<?, ?> node,
            @NotNull String context,
            @NotNull List<String> violations) {
        return switch (key) {
            case "rename-column" -> parseRenameColumn(node, context, violations);
            case "rename-table" -> parseRenameTable(node, context, violations);
            case "drop-column" -> parseDropColumn(node, context, violations);
            case "drop-table" -> parseDropTable(node, context, violations);
            case "add-column" -> parseAddColumn(node, context, violations);
            case "change-type" -> parseChangeType(node, context, violations);
            case "java" -> parseJavaClassEntry(node, context, violations);
            default ->
                    throw new IllegalStateException(
                            "unreachable: '"
                                    + key
                                    + "' already filtered against the known operation-key set");
        };
    }

    @Nullable
    private static ChangeLogYamlEntryBody parseRenameColumn(
            @NotNull Map<?, ?> node, @NotNull String context, @NotNull List<String> violations) {
        String table = requireString(node, "table", context, violations);
        String from = requireString(node, "from", context, violations);
        String to = requireString(node, "to", context, violations);
        if (table == null || from == null || to == null) {
            return null;
        }
        return new ChangeLogYamlEntryBody.Declarative(
                new ChangeLogYamlOperation.RenameColumn(table, from, to));
    }

    @Nullable
    private static ChangeLogYamlEntryBody parseRenameTable(
            @NotNull Map<?, ?> node, @NotNull String context, @NotNull List<String> violations) {
        String from = requireString(node, "from", context, violations);
        String to = requireString(node, "to", context, violations);
        if (from == null || to == null) {
            return null;
        }
        return new ChangeLogYamlEntryBody.Declarative(
                new ChangeLogYamlOperation.RenameTable(from, to));
    }

    @Nullable
    private static ChangeLogYamlEntryBody parseDropColumn(
            @NotNull Map<?, ?> node, @NotNull String context, @NotNull List<String> violations) {
        String table = requireString(node, "table", context, violations);
        String column = requireString(node, "column", context, violations);
        if (table == null || column == null) {
            return null;
        }
        return new ChangeLogYamlEntryBody.Declarative(
                new ChangeLogYamlOperation.DropColumn(table, column));
    }

    @Nullable
    private static ChangeLogYamlEntryBody parseDropTable(
            @NotNull Map<?, ?> node, @NotNull String context, @NotNull List<String> violations) {
        String table = requireString(node, "table", context, violations);
        if (table == null) {
            return null;
        }
        return new ChangeLogYamlEntryBody.Declarative(new ChangeLogYamlOperation.DropTable(table));
    }

    @Nullable
    private static ChangeLogYamlEntryBody parseAddColumn(
            @NotNull Map<?, ?> node, @NotNull String context, @NotNull List<String> violations) {
        String table = requireString(node, "table", context, violations);
        Object columnRaw = node.get("column");
        if (!(columnRaw instanceof Map<?, ?> columnNode)) {
            violations.add(context + ": add-column requires a 'column' mapping");
            return null;
        }
        ColumnShape column = parseColumnShape(columnNode, null, context, violations);
        Object fillRaw = node.get("fill");
        if (table == null || column == null || fillRaw == null) {
            if (fillRaw == null) {
                violations.add(context + ": add-column requires a 'fill' value");
            }
            return null;
        }
        ChangeLogYamlOperation.Fill fill = parseFill(fillRaw, column, context, violations);
        if (fill == null) {
            return null;
        }
        return new ChangeLogYamlEntryBody.Declarative(
                new ChangeLogYamlOperation.AddColumn(table, column, fill));
    }

    @Nullable
    private static ChangeLogYamlEntryBody parseChangeType(
            @NotNull Map<?, ?> node, @NotNull String context, @NotNull List<String> violations) {
        String table = requireString(node, "table", context, violations);
        String column = requireString(node, "column", context, violations);
        String using = requireString(node, "using", context, violations);
        Object toRaw = node.get("to");
        if (!(toRaw instanceof Map<?, ?> toNode)) {
            violations.add(context + ": change-type requires a 'to' mapping");
            return null;
        }
        if (table == null || column == null || using == null) {
            return null;
        }
        if (using.isBlank()) {
            violations.add(
                    context
                            + ": change-type 'using' must not be blank — the conversion expression is "
                            + "required for every change-type entry, narrowing included");
            return null;
        }
        ColumnShape to = parseColumnShape(toNode, column, context, violations);
        if (to == null) {
            return null;
        }
        return new ChangeLogYamlEntryBody.Declarative(
                new ChangeLogYamlOperation.ChangeType(table, column, to, using));
    }

    @Nullable
    private static ChangeLogYamlEntryBody parseJavaClassEntry(
            @NotNull Map<?, ?> node, @NotNull String context, @NotNull List<String> violations) {
        String className = requireString(node, "class", context, violations);
        Object affectsRaw = node.get("affects");
        if (!(affectsRaw instanceof Map<?, ?> affectsNode)) {
            violations.add(context + ": java requires an 'affects' mapping");
            return null;
        }
        String table = requireString(affectsNode, "table", context, violations);
        String column = requireString(affectsNode, "column", context, violations);
        if (className == null || table == null || column == null) {
            return null;
        }
        ColumnShape resultingType = parseColumnShape(affectsNode, column, context, violations);
        if (resultingType == null) {
            return null;
        }
        return new ChangeLogYamlEntryBody.JavaClass(className, table, resultingType);
    }

    /**
     * Parses a {@code column}/{@code to}/{@code affects} sub-mapping into a {@link ColumnShape}.
     *
     * @param forcedName when non-{@code null}, used as the column's own name outright (the {@code change-type}/{@code java}
     *                   shapes, where the name is already given by an outer field and
     *                   must equal it by construction — never re-read from a {@code name} key here); when
     *                   {@code null}, a {@code name} key is required in {@code node} (the {@code add-column}
     *                   shape, which introduces a brand-new column name)
     * @param node       the sub-mapping to read; its optional {@code collation} key is read as in
     *                   {@code DATABASE-HANDLER-YAML-17}
     * @param context    the entry description every violation message starts with
     * @param violations the collector a violation message is appended to
     * @return the parsed shape, or {@code null} after appending at least one violation (a missing or
     *         non-string member, an unknown type, or an invalid collation)
     */
    @Nullable
    private static ColumnShape parseColumnShape(
            @NotNull Map<?, ?> node,
            @Nullable String forcedName,
            @NotNull String context,
            @NotNull List<String> violations) {
        String name = forcedName;
        if (name == null) {
            name = requireString(node, "name", context, violations);
            if (name == null) {
                return null;
            }
        }
        String typeName = requireString(node, "type", context, violations);
        if (typeName == null) {
            return null;
        }
        ColumnType type;
        try {
            type = ColumnType.valueOf(typeName);
        } catch (IllegalArgumentException e) {
            violations.add(
                    context
                            + ": unknown column type '"
                            + typeName
                            + "' — expected one of "
                            + java.util.Arrays.toString(ColumnType.values()));
            return null;
        }
        int length =
                type.parameterKind() == ColumnType.ParameterKind.LENGTH
                        ? optionalInt(node, "length", type.defaultLength())
                        : -1;
        int precision =
                type.parameterKind() == ColumnType.ParameterKind.PRECISION_SCALE
                        ? optionalInt(node, "precision", type.defaultPrecision())
                        : -1;
        int scale =
                type.parameterKind() == ColumnType.ParameterKind.PRECISION_SCALE
                        ? optionalInt(node, "scale", type.defaultScale())
                        : -1;
        boolean notNull = optionalBoolean(node, "notNull", false);
        // DATABASE-HANDLER-YAML-6 / -17: an absent, empty or blank collation is none declared; a
        // non-string one, or a non-empty one on a type other than STRING / TEXT (the rule
        // DATABASE-HANDLER-VALIDATION-23 applies to an attribute), is a violation collected
        // with the rest.
        String collation = null;
        Object collationRaw = node.get("collation");
        if (collationRaw != null) {
            if (!(collationRaw instanceof String collationText)) {
                violations.add(
                        context
                                + ": column '"
                                + name
                                + "': 'collation' must be a string, found "
                                + describe(collationRaw)
                                + " (DATABASE-HANDLER-YAML-17)");
                return null;
            }
            if (!collationText.isBlank()) {
                if (type != ColumnType.STRING && type != ColumnType.TEXT) {
                    violations.add(
                            context
                                    + ": column '"
                                    + name
                                    + "' of type "
                                    + type
                                    + " declares collation '"
                                    + collationText
                                    + "' — a collation is allowed on STRING and TEXT only"
                                    + " (DATABASE-HANDLER-YAML-17)");
                    return null;
                }
                collation = collationText;
            }
        }
        return new ColumnShape(name, type, length, precision, scale, notNull, collation);
    }

    /**
     * Parses an {@code add-column} entry's own {@code fill} value: the bare string {@code "random-uuid"},
     * or a one-key mapping {@code {constant: <value>}}. {@code random-uuid} is only accepted for a
     * {@code STRING}- or {@code UUID}-typed column (the identical constraint the runtime
     * {@code Fill.RandomUuid} lives under); {@code constant} is accepted for a {@code LONG}, {@code INT},
     * {@code BOOL}, {@code STRING}, {@code TEXT} or {@code UUID} column, strictly typed
     * ({@code DATABASE-HANDLER-YAML-13} to {@code -15}, see {@link #parseFillConstant}).
     *
     * @param fillNode the raw {@code fill} value of the entry; never {@code null} (the caller reports a
     *                 missing one)
     * @param column   the entry's parsed column; its type and, for {@code STRING}, its length bound the fill
     * @param context  the entry's location, prefixed to every violation message
     * @param violations the shared violation list; one message is appended per rejected fill
     * @return the parsed fill, or {@code null} after a violation has been recorded
     */
    @Nullable
    private static ChangeLogYamlOperation.Fill parseFill(
            Object fillNode,
            @NotNull ColumnShape column,
            @NotNull String context,
            @NotNull List<String> violations) {
        ColumnType columnType = column.type();
        if ("random-uuid".equals(fillNode)) {
            if (columnType != ColumnType.STRING && columnType != ColumnType.UUID) {
                violations.add(
                        context
                                + ": fill 'random-uuid' is only supported for a STRING or UUID column, not "
                                + columnType);
                return null;
            }
            return new ChangeLogYamlOperation.Fill.RandomUuid();
        }
        if (fillNode instanceof Map<?, ?> map && map.size() == 1 && map.containsKey("constant")) {
            Object value = parseFillConstant(map.get("constant"), column, context, violations);
            return value == null ? null : new ChangeLogYamlOperation.Fill.Constant(value);
        }
        violations.add(
                context
                        + ": fill must be either the literal 'random-uuid' or a one-key mapping "
                        + "{constant: <value>}, found "
                        + describe(fillNode));
        return null;
    }

    /** The most bytes a class-file {@code CONSTANT_Utf8} entry holds (JVMS 4.4.7), so the longest constant text. */
    private static final int MAX_CONSTANT_UTF8_BYTES = 65535;

    /**
     * The canonical 8-4-4-4-12 hexadecimal UUID form, either letter case. {@code UUID.fromString} alone is
     * too lenient to validate with: it accepts a short group such as {@code 1-1-1-1-1}.
     */
    private static final java.util.regex.Pattern CANONICAL_UUID =
            java.util.regex.Pattern.compile(
                    "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    /**
     * Measures {@code text} in the JVM's modified UTF-8 (U+0000 takes 2 bytes, each surrogate half 3), the
     * encoding of a class-file string constant, so the result is comparable with
     * {@link #MAX_CONSTANT_UTF8_BYTES}.
     *
     * @param text the text to measure; never {@code null}
     * @return its length in bytes
     */
    private static long modifiedUtf8Length(@NotNull String text) {
        long bytes = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            bytes += c >= 0x0001 && c <= 0x007F ? 1 : c <= 0x07FF ? 2 : 3;
        }
        return bytes;
    }

    /**
     * Shortens a long value for a violation message.
     *
     * @param text the value to show; never {@code null}
     * @return {@code text} itself up to 80 UTF-16 units, otherwise its first 80 followed by {@code ...}
     */
    @NotNull
    private static String abbreviate(@NotNull String text) {
        return text.length() <= 80 ? text : text.substring(0, 80) + "...";
    }

    /**
     * Validates one {@code fill: {constant: ...}} value against its column and returns it as the column's
     * own Java type ({@code Long}, {@code Integer}, {@code Boolean}, {@code String}, {@code UUID}). The YAML
     * type must match the column type exactly and nothing is coerced between types
     * ({@code DATABASE-HANDLER-YAML-13}), so the column's runtime type check accepts the value. The one
     * leniency is a whole-valued number for {@code LONG}/{@code INT} ({@code 1.0}); a
     * fractional or out-of-range one is refused, never truncated or wrapped.
     *
     * <p>A text constant ({@code STRING}, {@code TEXT}, {@code UUID}) must also be free of U+0000, fit a
     * {@code STRING} column's length counted in code points, fit one class-file string constant, and, for
     * {@code UUID}, be in the canonical form ({@code DATABASE-HANDLER-YAML-14}, {@code -15}).
     *
     * @param raw        the YAML value under {@code constant}, as SnakeYAML produced it; may be {@code null}
     *                   (an empty value), which no column type accepts
     * @param column     the entry's column; its type selects the rule, its length bounds a {@code STRING}
     * @param context    the entry's location, prefixed to every violation message
     * @param violations the shared violation list; one message is appended per rejected value
     * @return the constant in the column's Java type, or {@code null} after a violation has been recorded
     *         (also for a column type that takes no constant)
     */
    @Nullable
    private static Object parseFillConstant(
            Object raw,
            @NotNull ColumnShape column,
            @NotNull String context,
            @NotNull List<String> violations) {
        ColumnType type = column.type();
        switch (type) {
            case LONG, INT -> {
                // A whole-valued number is accepted (1.0); a fractional one (1.5) or one outside
                // the
                // target range is rejected rather than truncated or wrapped (*ValueExact throws).
                if (raw instanceof Number n
                        && !(n instanceof Double d && !Double.isFinite(d))
                        && !(n instanceof Float f && !Float.isFinite(f))) {
                    try {
                        BigDecimal exact = new BigDecimal(n.toString());
                        return type == ColumnType.LONG
                                ? (Object) exact.longValueExact()
                                : (Object) exact.intValueExact();
                    } catch (ArithmeticException | NumberFormatException e) {
                        // A fractional or out-of-range value: reported below.
                    }
                }
                violations.add(
                        context
                                + ": fill constant value '"
                                + rawText(raw)
                                + "' is not a whole number "
                                + "within the "
                                + (type == ColumnType.LONG ? "long" : "int")
                                + " range");
                return null;
            }
            case BOOL -> {
                if (raw instanceof Boolean) {
                    return raw;
                }
                violations.add(
                        context
                                + ": fill constant value '"
                                + rawText(raw)
                                + "' for a BOOL column must be "
                                + "a YAML boolean (true or false), found "
                                + describe(raw));
                return null;
            }
            case STRING, TEXT, UUID -> {
                if (!(raw instanceof String text)) {
                    violations.add(
                            context
                                    + ": fill constant value '"
                                    + rawText(raw)
                                    + "' for a "
                                    + type
                                    + " column must be a YAML string, put the value in quotes (an unquoted number, "
                                    + "date or yes/no/on/off is not read as text), found "
                                    + describe(raw));
                    return null;
                }
                if (text.indexOf('\0') >= 0) {
                    violations.add(
                            context
                                    + ": fill constant value '"
                                    + text.replace("\0", "\\0")
                                    + "' contains the NUL character");
                    return null;
                }
                // Counted in code points like PostgreSQL varchar(n), never in UTF-16 code units
                // (YAML-15).
                if (type == ColumnType.STRING
                        && text.codePointCount(0, text.length()) > column.length()) {
                    violations.add(
                            context
                                    + ": fill constant value '"
                                    + abbreviate(text)
                                    + "' is longer than the "
                                    + "column length "
                                    + column.length());
                    return null;
                }
                // A CONSTANT_Utf8 entry holds at most 65535 bytes (JVMS 4.4.7); rejecting here
                // keeps the codegen
                // from failing with an unnamed class-file error (YAML-15, CHANGELOG-1).
                if (modifiedUtf8Length(text) > MAX_CONSTANT_UTF8_BYTES) {
                    violations.add(
                            context
                                    + ": fill constant value '"
                                    + abbreviate(text)
                                    + "' exceeds "
                                    + MAX_CONSTANT_UTF8_BYTES
                                    + " bytes in modified UTF-8, the class-file string limit");
                    return null;
                }
                if (type == ColumnType.UUID) {
                    // UUID.fromString is lenient (accepts 1-1-1-1-1 and rewrites it), so the
                    // canonical
                    // 8-4-4-4-12 hexadecimal form is checked first; the author's text is never
                    // normalized.
                    if (!CANONICAL_UUID.matcher(text).matches()) {
                        violations.add(
                                context
                                        + ": fill constant value '"
                                        + text
                                        + "' is not a UUID in the "
                                        + "canonical 8-4-4-4-12 hexadecimal form");
                        return null;
                    }
                    return java.util.UUID.fromString(text);
                }
                return text;
            }
            default -> {
                violations.add(
                        context
                                + ": fill 'constant' is only supported for a LONG, INT, BOOL, STRING, "
                                + "TEXT or UUID column, not "
                                + type
                                + " (constant value '"
                                + rawText(raw)
                                + "')");
                return null;
            }
        }
    }

    /**
     * Renders a YAML value for a violation message. A date scalar (SnakeYAML yields a {@code Date}) is
     * shown as its ISO instant, so the author recognizes what the unquoted text was read as.
     *
     * @param raw the YAML value; may be {@code null}
     * @return its text; {@code "null"} for {@code null}
     */
    @NotNull
    private static String rawText(@Nullable Object raw) {
        return raw instanceof java.util.Date date
                ? date.toInstant().toString()
                : String.valueOf(raw);
    }

    /**
     * Parses the release file's own {@code snapshot:} mapping into {@code table -> }{@link SnapshotTable}
     * (full column shapes, plus indexes/FKs recorded for completeness; {@code DATABASE-HANDLER-YAML-8}).
     * <p>
     * <b>Names-only format detection — refuses rather than guesses.</b> A table must map to a MAPPING
     * carrying a {@code columns} key. A table whose value is a bare LIST of column names (e.g. {@code
     * kekrop_user: [id, name]}) is refused by name rather than silently reinterpreted: a bare list handed
     * to the mapping-shaped parser could not honestly recover a column's
     * type/length/precision/scale/notNull from a name alone, and guessing them would invent data.
     */
    @NotNull
    static Map<String, SnapshotTable> parseSnapshot(
            @NotNull Map<?, ?> node, @NotNull String context, @NotNull List<String> violations) {
        Map<String, SnapshotTable> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : node.entrySet()) {
            String table = String.valueOf(entry.getKey());
            Object tableRaw = entry.getValue();
            if (tableRaw instanceof List<?>) {
                violations.add(
                        context
                                + ": snapshot table '"
                                + table
                                + "' uses the old, names-only column-list "
                                + "format — expected a mapping carrying a "
                                + "'columns' list of full column shapes; no file in this old format should exist yet "
                                + "(SE.8's own sealing action, the only writer, is not built) — reseal or fix this file "
                                + "by hand rather than relying on this parser to guess the missing type/length/"
                                + "precision/scale/notNull for each bare name");
                continue;
            }
            if (!(tableRaw instanceof Map<?, ?> tableNode)) {
                violations.add(
                        context
                                + ": snapshot table '"
                                + table
                                + "' must be a YAML mapping carrying a "
                                + "'columns' list (optionally 'indexes'/'foreignKeys'), found "
                                + describe(tableRaw));
                continue;
            }
            SnapshotTable parsed = parseSnapshotTable(tableNode, table, context, violations);
            if (parsed != null) {
                result.put(table, parsed);
            }
        }
        return result;
    }

    /**
     * The inverse of {@link #parseSnapshot} — renders a {@code table -> }{@link SnapshotTable} map into the
     * identical YAML-dumpable shape {@link #parseSnapshot} reads back: the sealing
     * action's own way to embed "the current-model snapshot" into a newly-sealed release, and the
     * SAME shape {@code ForgottenEntryOracle} persists as its own structured current-model build artifact —
     * so the ONE reader this class already owns for this format ({@link #parseSnapshot}) is reused rather
     * than a second, hand-written parser for a hand-written writer.
     * <p>
     * Sorted at every level (table names, then each table's own columns/indexes/foreign keys) — the same
     * "reproducibility over raw discovery order" principle {@code ForgottenEntryOracle#renderSnapshot}'s own
     * plain-text diagnostic format already applies, so two renders of the identical model produce identical
     * output regardless of the caller's own map/list iteration order.
     *
     * @param model the current model to render, keyed by physical table name, never {@code null}
     * @return the YAML-dumpable node (nested {@link Map}/{@link List}/{@link String}/{@link Integer}/
     *         {@link Boolean} values only — safe for {@code org.yaml.snakeyaml.Yaml#dump}), never
     *         {@code null}
     */
    @NotNull
    static Map<String, Object> renderSnapshotYaml(@NotNull Map<String, SnapshotTable> model) {
        Map<String, Object> result = new LinkedHashMap<>();
        List<String> tableNames = new ArrayList<>(model.keySet());
        Collections.sort(tableNames);
        for (String table : tableNames) {
            result.put(table, renderSnapshotTableYaml(model.get(table)));
        }
        return result;
    }

    @NotNull
    private static Map<String, Object> renderSnapshotTableYaml(@NotNull SnapshotTable table) {
        List<ColumnShape> columns = new ArrayList<>(table.columns());
        columns.sort(Comparator.comparing(ColumnShape::name));
        List<Map<String, Object>> columnNodes = new ArrayList<>();
        for (ColumnShape column : columns) {
            Map<String, Object> columnNode = new LinkedHashMap<>();
            columnNode.put("name", column.name());
            columnNode.put("type", column.type().name());
            columnNode.put("length", column.length());
            columnNode.put("precision", column.precision());
            columnNode.put("scale", column.scale());
            columnNode.put("notNull", column.notNull());
            // Only a declared collation is written, so a snapshot of a model without one stays
            // byte-for-byte what it was and every existing sealed checksum stays valid
            // (DATABASE-HANDLER-YAML-8).
            if (column.collation() != null) {
                columnNode.put("collation", column.collation());
            }
            columnNodes.add(columnNode);
        }

        List<SnapshotTable.Index> indexes = new ArrayList<>(table.indexes());
        indexes.sort(Comparator.comparing(index -> String.join(",", index.columns())));
        List<Map<String, Object>> indexNodes = new ArrayList<>();
        for (SnapshotTable.Index index : indexes) {
            Map<String, Object> indexNode = new LinkedHashMap<>();
            indexNode.put("columns", index.columns());
            indexNode.put("unique", index.unique());
            indexNode.put("where", index.where());
            indexNodes.add(indexNode);
        }

        List<SnapshotTable.ForeignKey> foreignKeys = new ArrayList<>(table.foreignKeys());
        foreignKeys.sort(Comparator.comparing(SnapshotTable.ForeignKey::column));
        List<Map<String, Object>> foreignKeyNodes = new ArrayList<>();
        for (SnapshotTable.ForeignKey foreignKey : foreignKeys) {
            Map<String, Object> foreignKeyNode = new LinkedHashMap<>();
            foreignKeyNode.put("column", foreignKey.column());
            foreignKeyNode.put("referencedTable", foreignKey.referencedTable());
            foreignKeyNodes.add(foreignKeyNode);
        }

        Map<String, Object> tableNode = new LinkedHashMap<>();
        tableNode.put("columns", columnNodes);
        tableNode.put("indexes", indexNodes);
        tableNode.put("foreignKeys", foreignKeyNodes);
        return tableNode;
    }

    @Nullable
    private static SnapshotTable parseSnapshotTable(
            @NotNull Map<?, ?> node,
            @NotNull String table,
            @NotNull String context,
            @NotNull List<String> violations) {
        String tableContext = context + ", snapshot table '" + table + "'";
        Object columnsRaw = node.get("columns");
        if (!(columnsRaw instanceof List<?> columnsList)) {
            violations.add(tableContext + ": missing required 'columns' list");
            return null;
        }
        List<ColumnShape> columns = new ArrayList<>();
        for (Object columnRaw : columnsList) {
            if (!(columnRaw instanceof Map<?, ?> columnNode)) {
                violations.add(
                        tableContext
                                + ": each 'columns' entry must be a YAML mapping, found "
                                + describe(columnRaw));
                continue;
            }
            ColumnShape column = parseColumnShape(columnNode, null, tableContext, violations);
            if (column != null) {
                columns.add(column);
            }
        }

        List<SnapshotTable.Index> indexes = new ArrayList<>();
        Object indexesRaw = node.get("indexes");
        if (indexesRaw != null) {
            if (!(indexesRaw instanceof List<?> indexesList)) {
                violations.add(tableContext + ": 'indexes' must be a YAML list");
            } else {
                for (Object indexRaw : indexesList) {
                    SnapshotTable.Index index =
                            parseSnapshotIndex(indexRaw, tableContext, violations);
                    if (index != null) {
                        indexes.add(index);
                    }
                }
            }
        }

        List<SnapshotTable.ForeignKey> foreignKeys = new ArrayList<>();
        Object foreignKeysRaw = node.get("foreignKeys");
        if (foreignKeysRaw != null) {
            if (!(foreignKeysRaw instanceof List<?> foreignKeysList)) {
                violations.add(tableContext + ": 'foreignKeys' must be a YAML list");
            } else {
                for (Object foreignKeyRaw : foreignKeysList) {
                    SnapshotTable.ForeignKey foreignKey =
                            parseSnapshotForeignKey(foreignKeyRaw, tableContext, violations);
                    if (foreignKey != null) {
                        foreignKeys.add(foreignKey);
                    }
                }
            }
        }

        return new SnapshotTable(columns, indexes, foreignKeys);
    }

    @Nullable
    private static SnapshotTable.Index parseSnapshotIndex(
            Object raw, @NotNull String context, @NotNull List<String> violations) {
        if (!(raw instanceof Map<?, ?> node)) {
            violations.add(
                    context
                            + ": each 'indexes' entry must be a YAML mapping, found "
                            + describe(raw));
            return null;
        }
        List<String> columns = optionalStringList(node, "columns", context, violations);
        boolean unique = optionalBoolean(node, "unique", false);
        String where = node.get("where") instanceof String s ? s : "";
        return new SnapshotTable.Index(columns, unique, where);
    }

    @Nullable
    private static SnapshotTable.ForeignKey parseSnapshotForeignKey(
            Object raw, @NotNull String context, @NotNull List<String> violations) {
        if (!(raw instanceof Map<?, ?> node)) {
            violations.add(
                    context
                            + ": each 'foreignKeys' entry must be a YAML mapping, found "
                            + describe(raw));
            return null;
        }
        String column = requireString(node, "column", context, violations);
        String referencedTable = requireString(node, "referencedTable", context, violations);
        if (column == null || referencedTable == null) {
            return null;
        }
        return new SnapshotTable.ForeignKey(column, referencedTable);
    }

    @NotNull
    private static List<String> optionalStringList(
            @NotNull Map<?, ?> node,
            @NotNull String key,
            @NotNull String context,
            @NotNull List<String> violations) {
        Object raw = node.get(key);
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            violations.add(
                    context
                            + ": '"
                            + key
                            + "' must be a YAML list of strings, found "
                            + describe(raw));
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (Object item : list) {
            result.add(String.valueOf(item));
        }
        return result;
    }

    @Nullable
    private static String requireString(
            @NotNull Map<?, ?> node,
            @NotNull String key,
            @NotNull String context,
            @NotNull List<String> violations) {
        Object raw = node.get(key);
        if (!(raw instanceof String s) || s.isBlank()) {
            violations.add(context + ": missing or blank required '" + key + "' field");
            return null;
        }
        return s;
    }

    private static int optionalInt(@NotNull Map<?, ?> node, @NotNull String key, int defaultValue) {
        Object raw = node.get(key);
        return raw instanceof Number n ? n.intValue() : defaultValue;
    }

    @SuppressWarnings("SameParameterValue")
    private static boolean optionalBoolean(
            @NotNull Map<?, ?> node, @NotNull String key, boolean defaultValue) {
        Object raw = node.get(key);
        return raw instanceof Boolean b ? b : defaultValue;
    }

    @NotNull
    private static String describe(@Nullable Object value) {
        return value == null ? "null" : value.getClass().getSimpleName() + " " + value;
    }

    /**
     * Loads one YAML document's raw value tree, reporting a syntax error into {@code violations} rather
     * than throwing — the caller distinguishes a genuine parse failure ({@link #SYNTAX_ERROR}) from a
     * legitimately empty document ({@code null}) by reference equality against the sentinel.
     */
    private static Object loadYaml(
            byte[] bytes, @NotNull String context, @NotNull List<String> violations) {
        String text = new String(bytes, StandardCharsets.UTF_8);
        try {
            return new Yaml().load(text);
        } catch (YAMLException e) {
            violations.add(context + ": malformed YAML syntax — " + e.getMessage());
            return SYNTAX_ERROR;
        }
    }
}
