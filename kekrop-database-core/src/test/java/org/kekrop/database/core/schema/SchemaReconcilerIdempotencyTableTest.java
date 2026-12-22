package org.kekrop.database.core.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.metadata.TableMeta;

/**
 * The idempotency-key table of {@code kekrop-web-idempotency} is a known framework table to the schema
 * reconciler even though no entity declares it: its physical name, the configured prefix followed by
 * {@code idempotency_key}, is never an orphan, whatever the flag, the schema mode and the prefix, and is
 * never named in the kept-orphan warning. The reconciler is driven through its package-private seam with
 * a canned catalog, as {@link SchemaReconcilerTest} does, with no {@code kekrop-web-idempotency} class on
 * the classpath.
 */
// Pins DATABASE-CORE-ORPHAN-11
@DisplayName("SchemaReconciler: the idempotency_key table is a known framework table")
class SchemaReconcilerIdempotencyTableTest {

    private static final @NotNull String RECONCILER_LOGGER = SchemaReconciler.class.getName();

    private Logger julLogger;
    private CapturingHandler handler;
    private Level originalLevel;
    private boolean originalUseParentHandlers;

    /** Records the messages the reconciler logs, so the kept-orphan warning can be read. */
    private static final class CapturingHandler extends Handler {
        private final List<String> messages = new ArrayList<>();

        @Override
        public void publish(LogRecord logRecord) {
            messages.add(logRecord.getMessage());
        }

        @Override
        public void flush() {
            // Nothing is buffered.
        }

        @Override
        public void close() {
            // Nothing to release.
        }
    }

    @BeforeEach
    void captureReconcilerLog() {
        julLogger = Logger.getLogger(RECONCILER_LOGGER);
        originalLevel = julLogger.getLevel();
        originalUseParentHandlers = julLogger.getUseParentHandlers();
        handler = new CapturingHandler();
        handler.setLevel(Level.ALL);
        julLogger.setLevel(Level.ALL);
        julLogger.setUseParentHandlers(false);
        julLogger.addHandler(handler);
    }

    @AfterEach
    void restoreReconcilerLog() {
        julLogger.removeHandler(handler);
        julLogger.setLevel(originalLevel);
        julLogger.setUseParentHandlers(originalUseParentHandlers);
    }

    private static @NotNull KekropDatabaseConfig config(
            @NotNull String prefix, boolean dropOrphans, @NotNull SchemaChangesMode mode) {
        return new KekropDatabaseConfig(
                "jdbc:x", null, null, null, "test", prefix, 10, dropOrphans, mode);
    }

    private static @NotNull ActualTable actualTable(@NotNull String physicalName) {
        TableMeta meta = new TableMeta(physicalName, SchemaMode.MANAGED, List.of(), List.of());
        return new ActualTable(
                physicalName, meta, IdColumnState.OK, List.of(), List.of(), List.of());
    }

    private static @NotNull List<SchemaOperation> reconcile(
            @NotNull String prefix,
            boolean dropOrphans,
            @NotNull SchemaChangesMode mode,
            @NotNull ActualTable... actual) {
        RecordingDialect dialect = new RecordingDialect(List.of(actual));
        SchemaReconciler.reconcile(
                dialect,
                new FakeConnection().asConnection(),
                config(prefix, dropOrphans, mode),
                List.of());
        return dialect.recordedOperations();
    }

    @Test
    @DisplayName(
            "the table under the configured prefix is never dropped as an orphan in AUTO mode with "
                    + "schema-drop-orphans = true, while a real orphan beside it is")
    void tableIsNotDroppedInAutoModeWhenDroppingIsOn() {
        List<SchemaOperation> operations =
                reconcile(
                        "app_",
                        true,
                        SchemaChangesMode.AUTO,
                        actualTable("app_idempotency_key"),
                        actualTable("app_stray"));

        assertThat(operations).containsExactly(new SchemaOperation.DropTable("app_stray"));
    }

    @Test
    @DisplayName("the table under the default kekrop_ prefix is never dropped as an orphan")
    void tableIsNotDroppedUnderTheDefaultPrefix() {
        List<SchemaOperation> operations =
                reconcile(
                        KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX,
                        true,
                        SchemaChangesMode.AUTO,
                        actualTable("kekrop_idempotency_key"));

        assertThat(operations).isEmpty();
    }

    @Test
    @DisplayName(
            "the table is neither dropped nor planned for any change in STRICT mode, where an uncovered "
                    + "orphan drop would be refused")
    void tableCausesNoStrictModeRefusal() {
        assertThatCode(() ->
                        reconcile(
                                "app_",
                                true,
                                SchemaChangesMode.STRICT,
                                actualTable("app_idempotency_key")))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName(
            "with schema-drop-orphans = false the table is not named in the kept-orphan warning, "
                    + "while a real orphan is")
    void tableIsNotNamedInTheKeptOrphanWarning() {
        reconcile(
                "app_",
                false,
                SchemaChangesMode.AUTO,
                actualTable("app_idempotency_key"),
                actualTable("app_stray"));

        assertThat(handler.messages)
                .as("the warning for the real orphan is captured, so the check below is meaningful")
                .anyMatch(message -> message.contains("app_stray"));
        assertThat(handler.messages).noneMatch(message -> message.contains("app_idempotency_key"));
    }

    @Test
    @DisplayName(
            "with an explicitly empty prefix the plain name idempotency_key is known too and is not "
                    + "named in the kept-orphan warning")
    void plainNameIsKnownUnderAnEmptyPrefix() {
        List<SchemaOperation> operations =
                reconcile(
                        "",
                        true,
                        SchemaChangesMode.AUTO,
                        actualTable("idempotency_key"),
                        actualTable("some_foreign_table"));

        assertThat(operations).isEmpty();
        assertThat(handler.messages)
                .as(
                        "the warning for the foreign table is captured, so the check below is meaningful")
                .anyMatch(message -> message.contains("some_foreign_table"));
        assertThat(handler.messages).noneMatch(message -> message.contains("idempotency_key"));
    }

    @Test
    @DisplayName("the name is matched case-insensitively like every known physical name")
    void nameMatchIsCaseInsensitive() {
        List<SchemaOperation> operations =
                reconcile("app_", true, SchemaChangesMode.AUTO, actualTable("APP_IDEMPOTENCY_KEY"));

        assertThat(operations).isEmpty();
    }

    @Test
    @DisplayName("a table that merely contains idempotency_key in its name is still an orphan")
    void lookalikeNameIsStillAnOrphan() {
        List<SchemaOperation> operations =
                reconcile(
                        "app_",
                        true,
                        SchemaChangesMode.AUTO,
                        actualTable("app_idempotency_key_old"));

        assertThat(operations)
                .containsExactly(new SchemaOperation.DropTable("app_idempotency_key_old"));
    }
}
