package org.kekrop.database.core.crud;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropConstraintViolationException;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.dialect.Dialect;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;

// Pins DATABASE-CORE-CRUD-10, DATABASE-CORE-CRUD-20, DATABASE-CORE-CRUD-21, DATABASE-CORE-CRUD-8,
// DATABASE-EXCEPTION-3, DATABASE-CORE-HOOKS-2, DATABASE-TYPE-21, DATABASE-TYPE-22,
// DATABASE-TYPE-23.
/**
 * Pins how {@link CrudExecutor} treats a {@link ColumnType#BYTES} attribute on the write paths it drives
 * with a fake JDBC layer: the value binds as the caller's {@code byte[]} itself through the three-argument
 * {@code setObject} with {@link Types#BINARY} (a {@code null} through {@code setNull} with the same code);
 * the content never reaches the SQL text, a log record or an exception message; a declared size limit is
 * checked on insert and update before any SQL is built, after the lifecycle hook, and fails with {@link
 * KekropConstraintViolationException} naming entity, attribute, actual size and limit.
 */
@DisplayName("CrudExecutor BYTES attribute")
class CrudExecutorBytesTest {

    private static final int LIMIT = 4;

    private static final class BlobEntity implements KekropEntity {
        private @Nullable Long id;
        byte @Nullable [] free;
        byte @Nullable [] limited;
        byte @Nullable [] required = new byte[0];

        BlobEntity(@Nullable Long id) {
            this.id = id;
        }

        @Override
        public @Nullable Long id() {
            return id;
        }
    }

    private static final class BlobAccess implements EntityAccess<BlobEntity> {
        @Nullable Consumer<BlobEntity> insertHook;

        @Override
        public @Nullable Object attributeValue(
                @NotNull BlobEntity entity, @NotNull String attributeName) {
            return switch (attributeName) {
                case "free" -> entity.free;
                case "limited" -> entity.limited;
                case "required" -> entity.required;
                default ->
                        throw new IllegalStateException(
                                "no mapping for attribute '" + attributeName + "'");
            };
        }

        @Override
        public void writeId(@NotNull BlobEntity entity, long id) {
            entity.id = id;
        }

        @Override
        public @Nullable Long versionValue(@NotNull BlobEntity entity) {
            throw new AssertionError("this table has no version column");
        }

        @Override
        public void writeVersion(@NotNull BlobEntity entity, long version) {
            throw new AssertionError("this table has no version column");
        }

        @Override
        public @NotNull BlobEntity fromRow(@NotNull ResultSet row) throws SQLException {
            return new BlobEntity((Long) row.getObject("id"));
        }

        @Override
        public void beforeInsert(@NotNull BlobEntity entity) {
            Consumer<BlobEntity> hook = insertHook;
            if (hook != null) {
                hook.accept(entity);
            }
        }
    }

    private static final TableMeta META =
            new TableMeta(
                    "blob_contract",
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta("free", ColumnType.BYTES, -1, -1, -1, false, null),
                            new AttributeMeta(
                                    "limited", ColumnType.BYTES, LIMIT, -1, -1, false, null),
                            new AttributeMeta(
                                    "required", ColumnType.BYTES, -1, -1, -1, true, null)),
                    List.of());

    private static final BlobAccess ACCESS = new BlobAccess();

    @BeforeAll
    static void registerEntity() {
        EntityRegistry.register(BlobEntity.class, META);
        EntityRegistry.registerAccess(BlobEntity.class, ACCESS);
    }

    @BeforeEach
    void clearHook() {
        ACCESS.insertHook = null;
    }

    private static @NotNull Script script() {
        Script script = new Script();
        script.generatedKeyRows.add(Map.of("id", 1L));
        return script;
    }

    private static @NotNull CrudExecutor executor(
            @NotNull Dialect dialect, @NotNull Script script) {
        return new CrudExecutor(
                dialect, new TransactionContext(FakeConnection.dataSource(script)), "");
    }

    /** A {@link TestDialect} that counts every call that builds a write statement. */
    private static @NotNull Dialect countingDialect(@NotNull List<String> builtStatements) {
        Dialect delegate = new TestDialect();
        return (Dialect)
                Proxy.newProxyInstance(
                        Dialect.class.getClassLoader(),
                        new Class<?>[] {Dialect.class},
                        (proxy, method, args) -> {
                            String name = method.getName();
                            if (name.equals("insertSql")
                                    || name.equals("updateSql")
                                    || name.equals("upsertSql")) {
                                builtStatements.add(name);
                            }
                            return invoke(delegate, method, args);
                        });
    }

    private static Object invoke(Object target, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    // --- CRUD-10 / CRUD-21: binding

    @Test
    @DisplayName(
            "a null BYTES value binds through setNull with Types.BINARY and an empty one binds as itself")
    void nullBindsAsATypedBinaryNull() {
        Script script = script();
        BlobEntity entity = new BlobEntity(null);
        byte[] empty = entity.required;

        executor(new TestDialect(), script).save(entity);

        assertThat(script.lastBinds()).hasSize(3);
        assertThat(script.lastBinds().get(0)).isEqualTo(new NullBind(Types.BINARY));
        assertThat(script.lastBinds().get(1)).isEqualTo(new NullBind(Types.BINARY));
        assertThat(script.lastBinds().get(2)).isSameAs(empty);
        assertThat(script.setObjectSqlTypes).containsExactly(Types.BINARY);
    }

    @Test
    @DisplayName(
            "a non-null BYTES value binds as the caller's own array, never a copy, with Types.BINARY")
    void nonNullBindsTheCallersOwnArrayWithBinaryType() {
        Script script = script();
        BlobEntity entity = new BlobEntity(null);
        entity.free = new byte[] {1, 2, 3, 4, 5, 6, 7, 8};
        entity.limited = new byte[] {9, 9};

        executor(new TestDialect(), script).save(entity);

        assertThat(script.lastBinds().get(0)).isSameAs(entity.free);
        assertThat(script.lastBinds().get(1)).isSameAs(entity.limited);
        assertThat(script.setObjectSqlTypes)
                .containsExactly(Types.BINARY, Types.BINARY, Types.BINARY);
    }

    @Test
    @DisplayName(
            "the content of a BYTES value reaches no SQL text, log record or exception message")
    void theContentReachesNeitherSqlNorLogsNorMessages() {
        byte[] payload = "SECRET-PAYLOAD-4711-XYZ".getBytes(StandardCharsets.UTF_8);
        List<String> leaks = new ArrayList<>();
        List<String> texts = new ArrayList<>();

        List<LogRecord> logged =
                captureLogs(() -> {
                    Script inserting = script();
                    BlobEntity entity = new BlobEntity(null);
                    entity.free = payload;
                    executor(new TestDialect(), inserting).save(entity);
                    texts.addAll(inserting.executedSql);

                    Script updating = new Script();
                    BlobEntity persisted = new BlobEntity(7L);
                    persisted.free = payload;
                    executor(new TestDialect(), updating).save(persisted);
                    texts.addAll(updating.executedSql);

                    Script failing = new Script();
                    failing.failOnExecuteUpdate = new SQLException("connection reset");
                    BlobEntity failed = new BlobEntity(8L);
                    failed.free = payload;
                    Throwable thrown = null;
                    try {
                        executor(new TestDialect(), failing).save(failed);
                    } catch (KekropDatabaseException e) {
                        thrown = e;
                    }
                    assertThat(thrown).as("the failing write must fail").isNotNull();
                    for (Throwable t = thrown; t != null; t = t.getCause()) {
                        texts.add(String.valueOf(t.getMessage()));
                    }
                });
        for (LogRecord record : logged) {
            texts.add(record.getMessage());
            if (record.getParameters() != null) {
                for (Object parameter : record.getParameters()) {
                    texts.add(String.valueOf(parameter));
                }
            }
            if (record.getThrown() != null) {
                texts.add(String.valueOf(record.getThrown().getMessage()));
            }
        }
        for (String text : texts) {
            for (String form : contentForms(payload)) {
                if (text != null && text.contains(form)) {
                    leaks.add(form + " in " + text);
                }
            }
        }

        assertThat(texts).as("the writes ran").isNotEmpty();
        assertThat(leaks).as("no textual form of the content may appear anywhere").isEmpty();
        assertThat(texts).anyMatch(sql -> sql.contains("?"));
    }

    // --- CRUD-20: the declared size limit

    @Test
    @DisplayName("a value of exactly the limit, an empty array and a null are accepted on insert")
    void exactlyTheLimitIsAccepted() {
        for (byte[] accepted : new byte[][] {new byte[LIMIT], new byte[0], null}) {
            Script script = script();
            BlobEntity entity = new BlobEntity(null);
            entity.limited = accepted;

            executor(new TestDialect(), script).save(entity);

            assertThat(script.executedSql).hasSize(1);
        }
    }

    @Test
    @DisplayName(
            "a value one byte over the limit is refused on insert before any SQL is built or sent")
    void oneByteOverTheLimitIsRefusedOnInsert() {
        Script script = script();
        List<String> built = new ArrayList<>();
        BlobEntity entity = new BlobEntity(null);
        entity.limited = new byte[LIMIT + 1];

        assertThatThrownBy(() -> executor(countingDialect(built), script).save(entity))
                .isInstanceOf(KekropConstraintViolationException.class)
                .hasMessageContaining(BlobEntity.class.getName())
                .hasMessageContaining("limited")
                .hasMessageContaining(String.valueOf(LIMIT + 1))
                .hasMessageContaining(String.valueOf(LIMIT));

        assertThat(built).as("no statement may be built").isEmpty();
        assertThat(script.executedSql).as("nothing may be sent").isEmpty();
        assertThat(entity.id()).as("nothing may be written").isNull();
    }

    @Test
    @DisplayName("a value of exactly the limit is accepted and one byte over is refused on update")
    void theLimitIsCheckedOnUpdateToo() {
        Script accepted = new Script();
        BlobEntity atLimit = new BlobEntity(7L);
        atLimit.limited = new byte[LIMIT];
        executor(new TestDialect(), accepted).save(atLimit);

        Script refused = new Script();
        List<String> built = new ArrayList<>();
        BlobEntity over = new BlobEntity(7L);
        over.limited = new byte[LIMIT + 1];

        assertThat(accepted.executedSql).hasSize(1);
        assertThatThrownBy(() -> executor(countingDialect(built), refused).save(over))
                .isInstanceOf(KekropConstraintViolationException.class)
                .hasMessageContaining(BlobEntity.class.getName())
                .hasMessageContaining("limited")
                .hasMessageContaining(String.valueOf(LIMIT + 1))
                .hasMessageContaining(String.valueOf(LIMIT));
        assertThat(built).as("no statement may be built").isEmpty();
        assertThat(refused.executedSql).as("nothing may be sent").isEmpty();
    }

    @Test
    @DisplayName("an attribute with no declared limit accepts any size")
    void noDeclaredLimitMeansNoLimit() {
        Script script = script();
        BlobEntity entity = new BlobEntity(null);
        entity.free = new byte[256 * 1024];

        executor(new TestDialect(), script).save(entity);

        assertThat(script.executedSql).hasSize(1);
    }

    @Test
    @DisplayName("the refusal message names the sizes but never the content")
    void theRefusalMessageCarriesNoContent() {
        byte[] payload = "OVERSIZE-SECRET-VALUE".getBytes(StandardCharsets.UTF_8);
        BlobEntity entity = new BlobEntity(null);
        entity.limited = payload;

        assertThatThrownBy(() -> executor(new TestDialect(), script()).save(entity))
                .isInstanceOf(KekropConstraintViolationException.class)
                .hasMessageContaining(String.valueOf(payload.length))
                .satisfies(thrown -> {
                    for (String form : contentForms(payload)) {
                        assertThat(thrown.getMessage()).doesNotContain(form);
                    }
                });
    }

    @Test
    @DisplayName("the limit is checked after the lifecycle hook, which may shorten the value")
    void aHookThatShortensTheValueMakesItAcceptable() {
        Script script = script();
        ACCESS.insertHook = entity -> entity.limited = new byte[LIMIT - 1];
        BlobEntity entity = new BlobEntity(null);
        entity.limited = new byte[LIMIT * 3];

        executor(new TestDialect(), script).save(entity);

        assertThat(script.executedSql).hasSize(1);
        assertThat(script.lastBinds().get(1)).isSameAs(entity.limited);
        assertThat(((byte[]) script.lastBinds().get(1))).hasSize(LIMIT - 1);
    }

    @Test
    @DisplayName(
            "the limit is checked after the lifecycle hook, which may also lengthen the value past it")
    void aHookThatLengthensTheValueMakesItRefused() {
        Script script = script();
        ACCESS.insertHook = entity -> entity.limited = new byte[LIMIT + 10];
        BlobEntity entity = new BlobEntity(null);
        entity.limited = new byte[1];

        assertThatThrownBy(() -> executor(new TestDialect(), script).save(entity))
                .isInstanceOf(KekropConstraintViolationException.class)
                .hasMessageContaining("limited");
        assertThat(script.executedSql).isEmpty();
    }

    // --- TYPE-21: notNull

    @Test
    @DisplayName("notNull on a BYTES attribute is satisfied by an empty array and refused for null")
    void notNullAcceptsAnEmptyArrayAndRefusesNull() {
        Script script = script();
        BlobEntity empty = new BlobEntity(null);
        BlobEntity absent = new BlobEntity(null);
        absent.required = null;

        executor(new TestDialect(), script).save(empty);

        assertThat(script.executedSql).hasSize(1);
        assertThatThrownBy(() -> executor(new TestDialect(), script()).save(absent))
                .isInstanceOf(KekropConstraintViolationException.class)
                .hasMessageContaining("required");
    }

    // --- helpers

    /** Every textual shape in which a content could leak: the characters, the numbers, hex, Base64. */
    private static @NotNull List<String> contentForms(byte @NotNull [] payload) {
        return List.of(
                new String(payload, StandardCharsets.UTF_8),
                Arrays.toString(payload),
                HexFormat.of().formatHex(payload),
                HexFormat.of().withUpperCase().formatHex(payload),
                Base64.getEncoder().encodeToString(payload));
    }

    /**
     * Runs {@code action} with every record of the framework's own loggers ({@code org.kekrop}) captured
     * through a handler on the root logger; a driver's own trace output is not the framework's log.
     */
    private static @NotNull List<LogRecord> captureLogs(@NotNull Runnable action) {
        Logger root = Logger.getLogger("");
        Logger framework = Logger.getLogger("org.kekrop");
        List<LogRecord> records = new ArrayList<>();
        Handler handler =
                new Handler() {
                    @Override
                    public void publish(LogRecord record) {
                        String name = record.getLoggerName();
                        if (name != null && name.startsWith("org.kekrop")) {
                            records.add(record);
                        }
                    }

                    @Override
                    public void flush() {
                        // No buffering.
                    }

                    @Override
                    public void close() {
                        // No resources.
                    }
                };
        handler.setLevel(Level.ALL);
        Level previous = framework.getLevel();
        framework.setLevel(Level.ALL);
        root.addHandler(handler);
        try {
            action.run();
        } finally {
            root.removeHandler(handler);
            framework.setLevel(previous);
        }
        return records;
    }
}
