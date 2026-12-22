package org.kekrop.database.handler.changelog;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.engine.Context;

/**
 * The build-time entry point for schema-evolution change log: scans {@code
 * kekrop/schema-changes/} for a per-database directory, reads and validates its {@code current.yaml} plus
 * every {@code v<version>.yaml} sealed release ({@link SchemaChangeLogParser}, {@link
 * SchemaChangeLogValidator}), and — only once every database's tree is violation-free — generates one
 * {@code ChangeLogRegistrar} implementation per database ({@link SchemaChangeLogCodegen}), the change-log
 * sibling of {@code KekropEntityRegistrar} (see facts {@code DATABASE-CORE-EVOLUTION-5}
 * and {@code DATABASE-CORE-RUNNER-2}).
 * <p>
 * <b>Called from {@code TableHandler#runComplete}, not a {@code Handler} of its own — and not from {@code
 * handle} any more.</b> This is a whole-build, once-per-run concern —
 * reading a resource TREE, never one class's own annotation — and the engine's "one annotation, one
 * handler" rule already gives {@code @Table} to {@code TableHandler} alone, leaving no second handler free
 * to also own it. Before this ran from the FIRST {@code @Table} dispatch this run reached
 * (an instance-level idempotent latch, since the engine offered no genuine once-per-run hook), with one
 * recorded consequence: a database whose migration story was entirely change-log-driven, with zero
 * {@code @Table} entities anywhere in the build, never triggered a dispatch at all. {@code
 * Handler#runComplete(Context)} ({@code kekrop-engine}) closes that gap — it fires for EVERY
 * loaded handler exactly once per run, whether or not it ever matched a class — so this call moved there
 * and the limitation above no longer applies. {@link #generateAll} now RETURNS every parsed database
 * (rather than a bare {@code void}) so {@code TableHandler#runComplete} can hand each one, together with
 * this run's own accumulated current-model snapshot, to {@link ForgottenEntryOracle} without
 * re-parsing the tree a second time (facts {@code DATABASE-HANDLER-CHANGELOG-16} and {@code
 * DATABASE-HANDLER-CHANGELOG-16}).
 */
public final class SchemaChangeLogGenerator {

    /**
     * The fixed resource root every database's change-log directory lives directly under ({@code src/main/resources/kekrop/schema-changes/<database name>/}).
     */
    static final String SCHEMA_CHANGES_ROOT = "kekrop/schema-changes";

    /**
     * The {@code META-INF/services} resource {@code ServiceLoader} needs to discover every generated
     * {@code ChangeLogRegistrar} at runtime. {@code
     * kekrop-maven-plugin}'s own {@code RegistrarServiceFileWriter}/{@code KekropMojo.SCANNED_SPIS}
     * mechanism does not (yet) know about {@code ChangeLogRegistrar} — extending it is a second module,
     * out of scope (fact DATABASE-HANDLER-CHANGELOG-13) — so
     * this handler emits the identical resource itself, via {@link Context#registerResource}, the moment
     * every database in this run is known (unlike the per-entity registrar problem, this whole tree is
     * read in one call, so there is no run-order reason this can't happen here). Named after the exact
     * interface {@code ServiceLoader} looks up, mirroring the file {@code RegistrarServiceFileWriter}
     * itself would emit for the same SPI.
     */
    static final String CHANGE_LOG_REGISTRAR_SERVICES_PATH =
            "META-INF/services/org.kekrop.database.core.changelog.ChangeLogRegistrar";

    private SchemaChangeLogGenerator() {}

    /**
     * Reads and validates every database found under {@link #SCHEMA_CHANGES_ROOT}, through {@code source} —
     * the SAME parse-then-validate sequence {@link #generateAll(Context)} runs, factored out
     * so the release-time sealing action reuses it too, over a {@link ChangeLogSource#ofDirectory}
     * reading the project's SOURCE tree directly, never a {@link Context} (a sealing action runs outside any
     * {@link org.kekrop.engine.KekropEngine} run). Performs no codegen and registers no resource — the
     * sealing action needs the parsed, validated structures only, never a baked {@code ChangeLogRegistrar}.
     *
     * @param source the resource reads go through, never {@code null}
     * @return every parsed, already-validated database found under {@link #SCHEMA_CHANGES_ROOT}, never
     *         {@code null}; empty when the root is absent
     * @throws KekropDatabaseException naming every violation found across every database's tree — see
     *                                 {@link #generateAll(Context)}'s own Javadoc for the full, recorded list
     */
    @NotNull
    static List<@NotNull ChangeLogYamlDatabase> parseAndValidateAll(
            @NotNull ChangeLogSource source) {
        List<String> databaseNames = source.list(SCHEMA_CHANGES_ROOT);
        List<String> violations = new ArrayList<>();
        List<ChangeLogYamlDatabase> databases = new ArrayList<>();
        for (String databaseName : databaseNames) {
            ChangeLogYamlDatabase database =
                    SchemaChangeLogParser.parseDatabase(source, databaseName, violations);
            if (database == null) {
                continue;
            }
            databases.add(database);
            SchemaChangeLogValidator.validate(database, violations);
        }
        failIfAnyViolation(violations);
        return databases;
    }

    private static void failIfAnyViolation(@NotNull List<String> violations) {
        if (violations.isEmpty()) {
            return;
        }
        StringBuilder message =
                new StringBuilder("schema-changes validation failed with ")
                        .append(violations.size())
                        .append(" violation(s):");
        for (String violation : violations) {
            message.append("\n  - ").append(violation);
        }
        throw new KekropDatabaseException(message.toString());
    }

    /**
     * Reads, validates and bakes every database found under {@link #SCHEMA_CHANGES_ROOT}. A build with no
     * such directory at all (the common case: a project not yet using schema evolution) does nothing —
     * {@link Context#listResourceNames} answers an empty list, never an exception, for an absent root.
     *
     * @param ctx the current run's mediator, never {@code null}
     * @return every parsed, already-validated database found under {@link #SCHEMA_CHANGES_ROOT} (handed to {@link ForgottenEntryOracle} by the caller), never {@code null}; empty when the root
     *         is absent
     * @throws KekropDatabaseException naming every violation found across every database's tree — syntax
     *                                 and unknown operation kinds; a reference to a table/column absent at
     *                                 that point of history; a duplicate entry id within a release; a
     *                                 sealed release whose recorded checksum no longer matches its content;
     *                                 a missing {@code after} parent; a cycle in {@code after} — see
     *                                 facts DATABASE-HANDLER-YAML-1 to DATABASE-HANDLER-YAML-12 and
     *                                 DATABASE-HANDLER-CHANGELOG-1 to DATABASE-HANDLER-CHANGELOG-8
     *                                 for the full, recorded list
     */
    @NotNull
    static List<@NotNull ChangeLogYamlDatabase> generateAll(@NotNull Context ctx) {
        List<ChangeLogYamlDatabase> databases = parseAndValidateAll(ChangeLogSource.ofContext(ctx));

        if (databases.isEmpty()) {
            return databases;
        }

        List<String> registrarQNames = new ArrayList<>();
        for (ChangeLogYamlDatabase database : databases) {
            registrarQNames.add(SchemaChangeLogCodegen.generate(ctx, database));
        }

        // One call, full content, from the single point that already knows every database this run
        // generated a registrar for — the exact
        // "accumulate-then-register-once" shape Context#registerResource's own Javadoc describes.
        // Sorted for a deterministic, diff-stable services file, independent of directory-listing
        // order.
        Collections.sort(registrarQNames);
        byte[] content =
                (String.join("\n", registrarQNames) + "\n").getBytes(StandardCharsets.UTF_8);

        // Read-before-write (review due diligence): Context#registerResource's
        // own on-disk collision guard rejects a pre-existing file at the target path that the
        // engine did
        // not itself write (the "a build artifact is produced exactly once" posture
        // Context#createClass applies to a class). Skipping the call when the file already holds
        // byte-identical content is a cheap early-out for the common "nothing changed" rerun. It is
        // not
        // what makes an unclean second engine run over the SAME classesDir (no intervening `clean`,
        // succeed: since the engine recognizes its own earlier output through a
        // hashed manifest and lets the registration through, so a changed set of schema-changes
        // databases succeeds as well (facts ENGINE-MANIFEST-2, ENGINE-MANIFEST-3,
        // DATABASE-HANDLER-CHANGELOG-14, DATABASE-HANDLER-CHANGELOG-14).
        byte[] existing = ctx.readResource(CHANGE_LOG_REGISTRAR_SERVICES_PATH);
        if (existing == null || !Arrays.equals(existing, content)) {
            ctx.registerResource(CHANGE_LOG_REGISTRAR_SERVICES_PATH, content);
        }

        return databases;
    }
}
