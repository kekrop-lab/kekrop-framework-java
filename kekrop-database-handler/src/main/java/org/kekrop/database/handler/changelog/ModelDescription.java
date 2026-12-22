package org.kekrop.database.handler.changelog;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.engine.ClasspathResource;
import org.kekrop.engine.Context;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.YAMLException;

/**
 * The generated, packaged description of one module's table shapes and the build-time merge of the
 * descriptions of all its dependency modules into the module's own model ({@code DATABASE-HANDLER-MODEL-1}
 * to {@code DATABASE-HANDLER-MODEL-7}).
 * <p>
 * A module that declares at least one {@code @Table} entity publishes {@link #RESOURCE_PATH} in its output,
 * so the file ships in its jar; the shape is the one a release's embedded snapshot already has
 * ({@link SchemaChangeLogParser#renderSnapshotYaml}/{@link SchemaChangeLogParser#parseSnapshot}), keyed by
 * the LOGICAL (prefix-free) table name. The module that assembles the application applies its own table-name
 * prefix to the logical names, as the runtime does.
 * <p>
 * The only source of a dependency's shapes is that file, read as raw bytes from the compile classpath: no
 * dependency class file is scanned and no dependency registrar is loaded or run ({@code
 * DATABASE-HANDLER-MODEL-7}).
 */
public final class ModelDescription {

    /**
     * The description's path in a module's output, relative to the compiled-output folder. Copied by value
     * into {@code KekropMojo#SCANNED_SPIS} (the Maven plugin has no dependency on this module), which removes
     * the file together with the module's last registrar ({@code DATABASE-HANDLER-MODEL-3}).
     */
    public static final String RESOURCE_PATH = "META-INF/kekrop/database-tables.yaml";

    /**
     * The service file a module that registers entities carries; a dependency with it and without {@link
     * #RESOURCE_PATH} was built by a framework version that published no description
     * ({@code DATABASE-HANDLER-MODEL-6}). The SPI name is copied by value ({@code kekrop-database-core} is
     * not a dependency of this build-time module).
     */
    static final String ENTITY_REGISTRAR_SERVICE_FILE =
            "META-INF/services/org.kekrop.database.core.metadata.KekropEntityRegistrar";

    private ModelDescription() {}

    /**
     * Renders {@code logicalModel} as the packaged description: sorted at every level, so two builds of an
     * unchanged module are byte-identical whatever the engine's per-run entity order
     * ({@code DATABASE-HANDLER-MODEL-2}).
     *
     * @param logicalModel the module's own tables keyed by LOGICAL (prefix-free) table name, never {@code null}
     * @return the file content, never {@code null}
     */
    public static byte @NotNull [] render(
            @NotNull Map<@NotNull String, @NotNull SnapshotTable> logicalModel) {
        Map<String, Object> node = SchemaChangeLogParser.renderSnapshotYaml(logicalModel);
        return new Yaml().dump(node).getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Merges the module's own model with the descriptions of every dependency on the compile classpath
     * ({@code DATABASE-HANDLER-MODEL-4}), applying the module's own table-name prefix to the dependencies'
     * logical names.
     *
     * @param ctx            the run's mediator, never {@code null}
     * @param own            the module's own tables keyed by physical table name, never {@code null}
     * @param ownEntityNames the qualified name of the entity behind each key of {@code own}, never {@code null}
     * @return the merged model keyed by physical table name — {@code own} first, then each dependency in
     *         classpath order; never {@code null}
     * @throws KekropDatabaseException if a dependency registers entities but publishes no description
     *                                 ({@code DATABASE-HANDLER-MODEL-6}), if a description is malformed, or if
     *                                 one physical table comes from two origins
     *                                 ({@code DATABASE-HANDLER-MODEL-5})
     */
    @NotNull
    public static Map<@NotNull String, @NotNull SnapshotTable> merge(
            @NotNull Context ctx,
            @NotNull Map<@NotNull String, @NotNull SnapshotTable> own,
            @NotNull Map<@NotNull String, @NotNull String> ownEntityNames) {
        Map<String, byte[]> descriptions = new LinkedHashMap<>();
        for (ClasspathResource resource : ctx.readClasspathResources(RESOURCE_PATH)) {
            descriptions.put(resource.origin(), resource.content());
        }
        requireDescriptionForEveryRegistrar(ctx, descriptions.keySet());

        Map<String, SnapshotTable> merged = new LinkedHashMap<>(own);
        Map<String, String> originOfTable = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : ownEntityNames.entrySet()) {
            originOfTable.put(
                    entry.getKey(), "the entity '" + entry.getValue() + "' of this module");
        }
        String prefix = ForgottenEntryOracle.assumedPhysicalTableName(ctx, "");
        for (Map.Entry<String, byte[]> description : descriptions.entrySet()) {
            String origin = "the dependency '" + description.getKey() + "'";
            for (Map.Entry<String, SnapshotTable> table :
                    parse(description.getKey(), description.getValue()).entrySet()) {
                String physicalName = prefix + table.getKey();
                String firstOrigin = originOfTable.putIfAbsent(physicalName, origin);
                if (firstOrigin != null) {
                    // One line on purpose: the table and both origins stay on the first line of the
                    // build failure.
                    throw new KekropDatabaseException(
                            "Duplicate table '"
                                    + physicalName
                                    + "' in the build-time "
                                    + "model (DATABASE-HANDLER-MODEL-5): it is declared by "
                                    + firstOrigin
                                    + " and by "
                                    + origin
                                    + ". Give one of the two entities another table name.");
                }
                merged.put(physicalName, table.getValue());
            }
        }
        return merged;
    }

    private static void requireDescriptionForEveryRegistrar(
            @NotNull Context ctx, @NotNull Set<String> originsWithDescription) {
        for (ClasspathResource registrar :
                ctx.readClasspathResources(ENTITY_REGISTRAR_SERVICE_FILE)) {
            if (!originsWithDescription.contains(registrar.origin())) {
                throw new KekropDatabaseException(
                        "The dependency '"
                                + registrar.origin()
                                + "' registers "
                                + "Kekrop entities but ships no table model description ('"
                                + RESOURCE_PATH
                                + "'): it was "
                                + "built by a Kekrop version that did not publish one (0.26.0 or earlier). Rebuild that "
                                + "artifact with the current Kekrop version (DATABASE-HANDLER-MODEL-6).");
            }
        }
    }

    @NotNull
    private static Map<String, SnapshotTable> parse(
            @NotNull String origin, byte @NotNull [] content) {
        String context = "table model description of the dependency '" + origin + "'";
        Object root;
        try {
            root = new Yaml().load(new String(content, StandardCharsets.UTF_8));
        } catch (YAMLException e) {
            throw new KekropDatabaseException(
                    "Malformed "
                            + context
                            + " ('"
                            + RESOURCE_PATH
                            + "'): "
                            + e.getMessage()
                            + ". Rebuild that artifact with the current Kekrop version.",
                    e);
        }
        if (root == null) {
            return Map.of();
        }
        if (!(root instanceof Map<?, ?> node)) {
            throw new KekropDatabaseException(
                    "Malformed "
                            + context
                            + " ('"
                            + RESOURCE_PATH
                            + "'): expected a "
                            + "mapping of table name to table shape. Rebuild that artifact with the current Kekrop "
                            + "version.");
        }
        List<String> violations = new ArrayList<>();
        Map<String, SnapshotTable> tables =
                SchemaChangeLogParser.parseSnapshot(node, context, violations);
        if (!violations.isEmpty()) {
            throw new KekropDatabaseException(
                    "Malformed "
                            + context
                            + " ('"
                            + RESOURCE_PATH
                            + "'): "
                            + String.join("; ", violations)
                            + ". Rebuild that artifact with the current Kekrop version.");
        }
        return tables;
    }
}
