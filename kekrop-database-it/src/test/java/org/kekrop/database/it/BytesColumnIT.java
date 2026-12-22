package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.PrintWriter;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import javax.sql.DataSource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropCondition;
import org.kekrop.database.KekropConstraintViolationException;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.KekropEntities;
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.crud.CrudExecutor;
import org.kekrop.database.core.crud.TableController;
import org.kekrop.database.core.dialect.Dialect;
import org.kekrop.database.core.dialect.DmlStatement;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.IndexMeta;
import org.kekrop.database.core.metadata.JdbcValues;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.schema.SchemaOperation;
import org.kekrop.database.postgres.PostgresDialect;

// Pins DATABASE-TYPE-21, DATABASE-TYPE-22, DATABASE-TYPE-23, DATABASE-TYPE-24,
// DATABASE-POSTGRES-TYPES-1, DATABASE-CORE-VALUES-10, DATABASE-CORE-CRUD-10, DATABASE-CORE-CRUD-8,
// DATABASE-CORE-CRUD-20, DATABASE-CORE-CRUD-21, DATABASE-EXCEPTION-3, DATABASE-CORE-HOOKS-9,
// DATABASE-HANDLER-HYDRATION-3, DATABASE-HANDLER-SNAPSHOT-11, DATABASE-CORE-WHERE-22,
// DATABASE-QUERY-26, DATABASE-CORE-CRUD-22.
/**
 * Live-database coverage of {@link ColumnType#BYTES} against real PostgreSQL: the physical column is
 * {@code bytea}; 5 MiB of random bytes, an empty array and a {@code null} round-trip unchanged, the empty
 * array and the {@code null} as distinct values; {@code notNull} behaves as for every other type; a
 * declared size limit accepts a value of exactly the limit and refuses one byte more on insert, update and
 * every upsert terminal before any SQL is sent, leaving the row unchanged; the content of a value reaches
 * neither the SQL text nor the log; an in-place change of the entity's array is reported by {@code
 * changedAttributes} against a snapshot copy and an equal-content new array is not; and a sort or a
 * condition over a {@code BYTES} attribute is refused before any connection is borrowed.
 *
 * <p>The entity and its {@link EntityAccess} are hand-written nested types standing in for handler output,
 * the idiom {@link UuidColumnIT} uses; the generated snapshot copy and hydration are pinned at build time
 * by the handler's own engine-integration suite. Reconciliation of the column is covered by {@code
 * BytesColumnReconciliationIT}.
 */
@ExtendWith(PostgresItExtension.class)
class BytesColumnIT {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    private static final String PHYSICAL_TABLE = "bytes_probe";

    private static final int LIMIT = 16;

    private static final int FIVE_MIB = 5 * 1024 * 1024;

    private static final TableMeta TABLE =
            new TableMeta(
                    PHYSICAL_TABLE,
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta("label", ColumnType.STRING, 50, -1, -1, true, null),
                            new AttributeMeta("data", ColumnType.BYTES, -1, -1, -1, false, null),
                            new AttributeMeta(
                                    "limited", ColumnType.BYTES, LIMIT, -1, -1, false, null),
                            new AttributeMeta(
                                    "required", ColumnType.BYTES, -1, -1, -1, true, null)),
                    List.of(new IndexMeta(List.of("label"), true, "")));

    private static final AtomicInteger CONNECTIONS_BORROWED = new AtomicInteger();

    private static volatile @Nullable Consumer<ProbeEntity> insertHook;

    private static TableController<ProbeEntity> controller;
    private static CrudExecutor executor;

    @BeforeAll
    static void registerEntityAndBuildExecutor() {
        EntityRegistry.register(ProbeEntity.class, TABLE);
        EntityRegistry.registerAccess(ProbeEntity.class, new ProbeAccess());
        EntityRegistry.registerFieldNames(
                ProbeEntity.class,
                Map.of(
                        "label",
                        "label",
                        "data",
                        "data",
                        "limited",
                        "limited",
                        "required",
                        "required"));
        executor = new CrudExecutor(DIALECT, new TransactionContext(new CountingDataSource()), "");
        controller = new TableController<>(ProbeEntity.class, executor);
    }

    @BeforeEach
    void createTable(@NotNull Connection connection) throws SQLException {
        insertHook = null;
        try (Statement statement = connection.createStatement()) {
            for (String ddl : DIALECT.ddl(new SchemaOperation.CreateTable(TABLE))) {
                statement.execute(ddl);
            }
            for (IndexMeta index : TABLE.indexes()) {
                for (String ddl :
                        DIALECT.ddl(new SchemaOperation.CreateIndex(PHYSICAL_TABLE, index))) {
                    statement.execute(ddl);
                }
            }
        }
    }

    // ---- physical type ----

    @Test
    void theColumnIsByteaWithNoLengthWhateverTheDeclaredLimit(Connection connection)
            throws SQLException {
        assertThat(physicalType(connection, "data")).isEqualTo("bytea");
        assertThat(physicalType(connection, "limited")).isEqualTo("bytea");
        assertThat(physicalType(connection, "required")).isEqualTo("bytea");
    }

    // ---- save / load ----

    @Test
    void fiveMibOfRandomBytesRoundTripUnchanged() {
        byte[] payload = new byte[FIVE_MIB];
        new Random(20261217L).nextBytes(payload);
        ProbeEntity saved = probe("big", payload);

        executor.save(saved);
        ProbeEntity loaded =
                executor.get(ProbeEntity.class, Objects.requireNonNull(saved.id())).orElseThrow();

        assertThat(loaded.data).isNotNull();
        assertThat(Arrays.equals(payload, loaded.data))
                .as("the 5 MiB read back must equal the 5 MiB written")
                .isTrue();
    }

    @Test
    void theEntityKeepsTheCallersArrayOnSaveAndNeverCopiesIt() {
        byte[] held = {1, 2, 3, 4, 5};
        ProbeEntity entity = probe("held", held);

        executor.save(entity);

        assertThat(entity.data).as("no copy on insert").isSameAs(held);
    }

    @Test
    void anEmptyArrayAndANullAreDistinctValuesThatBothRoundTrip(Connection connection)
            throws SQLException {
        ProbeEntity empty = probe("empty", new byte[0]);
        ProbeEntity absent = probe("absent", null);

        executor.save(empty);
        executor.save(absent);
        ProbeEntity loadedEmpty =
                executor.get(ProbeEntity.class, Objects.requireNonNull(empty.id())).orElseThrow();
        ProbeEntity loadedAbsent =
                executor.get(ProbeEntity.class, Objects.requireNonNull(absent.id())).orElseThrow();

        assertThat(loadedEmpty.data).isNotNull().isEmpty();
        assertThat(loadedAbsent.data).isNull();
        assertThat(isSqlNull(connection, "empty", "data")).isFalse();
        assertThat(isSqlNull(connection, "absent", "data")).isTrue();
    }

    @Test
    void updatingToNullToAnotherSizeAndBackRoundTrips() {
        ProbeEntity entity = probe("toggle", new byte[] {1, 2, 3});
        executor.save(entity);
        Long id = Objects.requireNonNull(entity.id());

        entity.data = null;
        executor.save(entity);
        ProbeEntity cleared = executor.get(ProbeEntity.class, id).orElseThrow();
        entity.data = new byte[1024];
        Arrays.fill(entity.data, (byte) 0xAB);
        executor.save(entity);
        ProbeEntity grown = executor.get(ProbeEntity.class, id).orElseThrow();

        assertThat(cleared.data).isNull();
        assertThat(grown.data).hasSize(1024).containsOnly((byte) 0xAB);
    }

    @Test
    void everyByteValueSurvivesTheRoundTrip() {
        byte[] all = new byte[256];
        for (int i = 0; i < all.length; i++) {
            all[i] = (byte) i;
        }
        ProbeEntity entity = probe("all-bytes", all);

        executor.save(entity);
        ProbeEntity loaded =
                executor.get(ProbeEntity.class, Objects.requireNonNull(entity.id())).orElseThrow();

        assertThat(loaded.data).containsExactly(all);
    }

    @Test
    void aNotNullBytesAttributeRejectsNullAsEveryNotNullAttributeDoesAndAcceptsEmpty() {
        ProbeEntity missing = probe("missing", null);
        missing.required = null;
        ProbeEntity empty = probe("empty-required", null);
        empty.required = new byte[0];

        assertThatThrownBy(() -> executor.save(missing))
                .isInstanceOf(KekropConstraintViolationException.class)
                .hasMessageContaining("required");
        executor.save(empty);

        assertThat(controller.count()).isEqualTo(1);
    }

    // ---- change detection against the snapshot ----

    @Test
    void anInPlaceChangeOfTheArrayIsReportedAgainstTheSnapshotAndAnEqualNewArrayIsNot() {
        ProbeEntity entity = probe("watched", new byte[] {1, 2, 3, 4});
        executor.save(entity);

        byte[] held = Objects.requireNonNull(entity.data, "the saved probe holds its array");
        held[1] = 42;
        executor.save(entity);
        Set<String> afterInPlaceChange = entity.lastChanged;
        entity.data = entity.data.clone();
        executor.save(entity);
        Set<String> afterEqualNewArray = entity.lastChanged;
        entity.data = new byte[] {9};
        executor.save(entity);
        Set<String> afterNewContent = entity.lastChanged;

        assertThat(afterInPlaceChange)
                .as("the snapshot holds a copy, so the in-place change shows")
                .containsExactly("data");
        assertThat(afterEqualNewArray).as("equal content is no change").isEmpty();
        assertThat(afterNewContent).containsExactly("data");
    }

    // ---- the size limit ----

    @Test
    void aValueOfExactlyTheLimitIsStoredOnInsertAndUpdate(Connection connection)
            throws SQLException {
        byte[] atLimit = new byte[LIMIT];
        Arrays.fill(atLimit, (byte) 7);
        ProbeEntity entity = probe("at-limit", null);
        entity.limited = atLimit;

        executor.save(entity);
        entity.limited = new byte[LIMIT];
        Arrays.fill(entity.limited, (byte) 8);
        executor.save(entity);

        assertThat(rawBytes(connection, "at-limit", "limited"))
                .hasSize(LIMIT)
                .containsOnly((byte) 8);
    }

    @Test
    void aValueOneByteOverTheLimitIsRefusedOnInsertBeforeAnySqlAndNothingIsWritten() {
        ProbeEntity entity = probe("over", null);
        entity.limited = new byte[LIMIT + 1];
        int before = CONNECTIONS_BORROWED.get();

        assertThatThrownBy(() -> executor.save(entity))
                .isInstanceOf(KekropConstraintViolationException.class)
                .hasMessageContaining(ProbeEntity.class.getName())
                .hasMessageContaining("limited")
                .hasMessageContaining(String.valueOf(LIMIT + 1))
                .hasMessageContaining(String.valueOf(LIMIT));

        assertThat(CONNECTIONS_BORROWED.get()).as("no SQL may be sent").isEqualTo(before);
        assertThat(entity.id()).isNull();
        assertThat(controller.count()).isZero();
    }

    @Test
    void aValueOneByteOverTheLimitIsRefusedOnUpdateAndTheRowIsUnchanged(Connection connection)
            throws SQLException {
        ProbeEntity entity = probe("update-over", null);
        entity.limited = new byte[] {1, 2, 3};
        executor.save(entity);
        entity.limited = new byte[LIMIT + 1];
        int before = CONNECTIONS_BORROWED.get();

        assertThatThrownBy(() -> executor.save(entity))
                .isInstanceOf(KekropConstraintViolationException.class)
                .hasMessageContaining(ProbeEntity.class.getName())
                .hasMessageContaining("limited")
                .hasMessageContaining(String.valueOf(LIMIT + 1))
                .hasMessageContaining(String.valueOf(LIMIT));

        assertThat(CONNECTIONS_BORROWED.get()).as("no SQL may be sent").isEqualTo(before);
        assertThat(rawBytes(connection, "update-over", "limited")).containsExactly(1, 2, 3);
    }

    @Test
    void aColumnWithNoDeclaredLimitAcceptsAnySize() {
        ProbeEntity entity = probe("unbounded", new byte[FIVE_MIB]);

        executor.save(entity);

        assertThat(controller.count()).isEqualTo(1);
    }

    @Test
    void ignoreAndReplaceRefuseAnOverLimitCandidateAndLeaveTheRowUnchanged(Connection connection)
            throws SQLException {
        ProbeEntity existing = probe("keyed", null);
        existing.limited = new byte[] {5, 5};
        executor.save(existing);
        int before = CONNECTIONS_BORROWED.get();
        ProbeEntity ignored = probe("keyed", null);
        ignored.limited = new byte[LIMIT + 1];
        ProbeEntity replaced = probe("keyed", null);
        replaced.limited = new byte[LIMIT + 1];

        assertThatThrownBy(() -> controller.upsert(ignored).onConflict("label").ignore())
                .as("ignore()")
                .isInstanceOf(KekropConstraintViolationException.class)
                .hasMessageContaining("limited")
                .hasMessageContaining(String.valueOf(LIMIT + 1));
        assertThatThrownBy(() -> controller.upsert(replaced).onConflict("label").replace())
                .as("replace()")
                .isInstanceOf(KekropConstraintViolationException.class)
                .hasMessageContaining("limited")
                .hasMessageContaining(String.valueOf(LIMIT + 1));

        assertThat(CONNECTIONS_BORROWED.get()).as("no SQL may be sent").isEqualTo(before);
        assertThat(rawBytes(connection, "keyed", "limited")).containsExactly(5, 5);
    }

    @Test
    void updateInsertsNothingWhenTheOverLimitCandidateIsRefused() {
        ProbeEntity candidate = probe("fresh", null);
        candidate.limited = new byte[LIMIT + 1];

        assertThatThrownBy(() -> controller.upsert(candidate).onConflict("label").update(row -> {}))
                .isInstanceOf(KekropConstraintViolationException.class)
                .hasMessageContaining("limited")
                .hasMessageContaining(String.valueOf(LIMIT + 1));

        assertThat(controller.count()).isZero();
    }

    @Test
    void aChangeOfAnUpsertUpdateThatGrowsTheValueOverTheLimitIsRefusedAndTheRowIsUnchanged(
            Connection connection) throws SQLException {
        ProbeEntity existing = probe("changed", null);
        existing.limited = new byte[] {5, 5};
        executor.save(existing);

        assertThatThrownBy(() ->
                        controller
                                .upsert(probe("changed", null))
                                .onConflict("label")
                                .update(row -> row.limited = new byte[LIMIT + 1]))
                .isInstanceOf(KekropConstraintViolationException.class)
                .hasMessageContaining("limited");

        assertThat(rawBytes(connection, "changed", "limited")).containsExactly(5, 5);
    }

    @Test
    void anUpsertWithinTheLimitStoresTheValueOnInsertAndReplace(Connection connection)
            throws SQLException {
        ProbeEntity first = probe("keyed", null);
        first.limited = new byte[LIMIT];
        ProbeEntity second = probe("keyed", null);
        second.limited = new byte[] {3, 3, 3};

        boolean inserted = controller.upsert(first).onConflict("label").ignore();
        controller.upsert(second).onConflict("label").replace();

        assertThat(inserted).isTrue();
        assertThat(rawBytes(connection, "keyed", "limited")).containsExactly(3, 3, 3);
    }

    // Pins DATABASE-CORE-CRUD-22, DATABASE-CORE-CRUD-20.
    @Test
    void aBeforeInsertHookCannotShortenAnOverLimitUpsertCandidate() {
        insertHook = row -> row.limited = new byte[1];
        ProbeEntity candidate = probe("hooked", null);
        candidate.limited = new byte[LIMIT + 1];

        assertThatThrownBy(() -> controller.upsert(candidate).onConflict("label").ignore())
                .isInstanceOf(KekropConstraintViolationException.class)
                .hasMessageContaining("limited")
                .hasMessageContaining(String.valueOf(LIMIT + 1));

        assertThat(controller.count()).isZero();
    }

    // Pins DATABASE-CORE-CRUD-22.
    @Test
    void anUpsertCandidateWithinTheLimitStillWorksOnTheHookCapablePath() {
        insertHook = row -> row.required = new byte[] {1};
        ProbeEntity candidate = probe("hooked-ok", null);
        candidate.limited = new byte[LIMIT];

        boolean inserted = controller.upsert(candidate).onConflict("label").ignore();

        assertThat(inserted).isTrue();
    }

    // ---- binding: the value is a parameter and never appears as content ----

    @Test
    void theContentOfAValueReachesNeitherTheSqlTextNorTheLog() {
        byte[] marker = "KEKROP-BYTES-MARKER-".getBytes(StandardCharsets.UTF_8);
        byte[] payload = new byte[1024 * 1024];
        for (int i = 0; i < payload.length; i++) {
            payload[i] = marker[i % marker.length];
        }
        List<String> sqlTexts = new ArrayList<>();
        Dialect recording = recordingDialect(sqlTexts);
        CrudExecutor recordingExecutor =
                new CrudExecutor(recording, new TransactionContext(new ItDataSource()), "");
        ProbeEntity entity = probe("bound", payload);
        List<String> logged = new ArrayList<>();

        List<LogRecord> records =
                captureLogs(() -> {
                    recordingExecutor.save(entity);
                    entity.data = payload.clone();
                    recordingExecutor.save(entity);
                    recordingExecutor
                            .get(ProbeEntity.class, Objects.requireNonNull(entity.id()))
                            .orElseThrow();
                });
        for (LogRecord record : records) {
            logged.add(String.valueOf(record.getMessage()));
            if (record.getParameters() != null) {
                for (Object parameter : record.getParameters()) {
                    logged.add(String.valueOf(parameter));
                }
            }
        }

        assertThat(sqlTexts).as("the write statements were built").isNotEmpty();
        for (String text : sqlTexts) {
            assertThat(text).as("SQL text").hasSizeLessThan(4096).contains("?");
            for (String form : contentForms(marker)) {
                assertThat(text).as("SQL text").doesNotContain(form);
            }
        }
        for (String text : logged) {
            for (String form : contentForms(marker)) {
                assertThat(text).as("log record").doesNotContain(form);
            }
        }
    }

    // ---- sort and filter are refused at the call, before any SQL ----

    @Test
    void sortedByOverABytesAttributeIsRefusedAtTheSortedByCallBeforeAnyConnectionIsBorrowed() {
        int before = CONNECTIONS_BORROWED.get();

        assertThatThrownBy(() -> controller.sortedBy("data"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(ProbeEntity.class.getName())
                .hasMessageContaining("data");

        assertThat(CONNECTIONS_BORROWED.get())
                .as("no SQL may run for a refused sort")
                .isEqualTo(before);
    }

    @Test
    void aConditionOverABytesAttributeIsRefusedAtTheWhereCallBeforeAnyConnectionIsBorrowed() {
        int before = CONNECTIONS_BORROWED.get();

        assertThatThrownBy(() -> controller.where(KekropCondition.field("data").isNull()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(ProbeEntity.class.getName())
                .hasMessageContaining("data");
        assertThatThrownBy(
                        () -> controller.where(KekropCondition.field("data").eq(new byte[] {1, 2})))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("data");
        assertThatThrownBy(() -> controller.where(KekropCondition.field("limited").like("%a%")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("limited");

        assertThat(CONNECTIONS_BORROWED.get())
                .as("no SQL may run for a refused condition")
                .isEqualTo(before);
    }

    // ---- helpers ----

    private static @NotNull ProbeEntity probe(@NotNull String label, byte @Nullable [] data) {
        ProbeEntity entity = new ProbeEntity();
        entity.label = label;
        entity.data = data;
        return entity;
    }

    private static @NotNull List<String> contentForms(byte @NotNull [] marker) {
        return List.of(
                new String(marker, StandardCharsets.UTF_8),
                Arrays.toString(marker),
                HexFormat.of().formatHex(marker),
                HexFormat.of().withUpperCase().formatHex(marker),
                Base64.getEncoder().encodeToString(marker));
    }

    /** Wraps the real dialect and records the SQL text of every statement it builds. */
    private static @NotNull Dialect recordingDialect(@NotNull List<String> sqlTexts) {
        return (Dialect)
                Proxy.newProxyInstance(
                        Dialect.class.getClassLoader(),
                        new Class<?>[] {Dialect.class},
                        (proxy, method, args) -> {
                            Object result = invoke(DIALECT, method, args);
                            if (result instanceof DmlStatement statement) {
                                sqlTexts.add(statement.sql());
                            }
                            return result;
                        });
    }

    private static Object invoke(Object target, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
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

    private static @NotNull String physicalType(
            @NotNull Connection connection, @NotNull String column) throws SQLException {
        try (PreparedStatement statement =
                connection.prepareStatement(
                        "SELECT format_type(atttypid, atttypmod) FROM pg_attribute "
                                + "WHERE attrelid = ?::regclass AND attname = ?")) {
            statement.setString(1, PHYSICAL_TABLE);
            statement.setString(2, column);
            try (ResultSet rs = statement.executeQuery()) {
                assertThat(rs.next()).as("column " + column + " must exist").isTrue();
                return rs.getString(1);
            }
        }
    }

    private static boolean isSqlNull(
            @NotNull Connection connection, @NotNull String label, @NotNull String column)
            throws SQLException {
        try (PreparedStatement statement =
                connection.prepareStatement(
                        "SELECT "
                                + column
                                + " IS NULL FROM "
                                + PHYSICAL_TABLE
                                + " WHERE label = ?")) {
            statement.setString(1, label);
            try (ResultSet rs = statement.executeQuery()) {
                assertThat(rs.next()).as("row " + label + " must exist").isTrue();
                return rs.getBoolean(1);
            }
        }
    }

    private static byte @Nullable [] rawBytes(
            @NotNull Connection connection, @NotNull String label, @NotNull String column)
            throws SQLException {
        try (PreparedStatement statement =
                connection.prepareStatement(
                        "SELECT " + column + " FROM " + PHYSICAL_TABLE + " WHERE label = ?")) {
            statement.setString(1, label);
            try (ResultSet rs = statement.executeQuery()) {
                assertThat(rs.next()).as("row " + label + " must exist").isTrue();
                return rs.getBytes(1);
            }
        }
    }

    /** Counts every borrowed connection, so a refusal that happens "before any SQL" is observable. */
    private static final class CountingDataSource implements DataSource {
        private final ItDataSource delegate = new ItDataSource();

        @Override
        public @NotNull Connection getConnection() throws SQLException {
            CONNECTIONS_BORROWED.incrementAndGet();
            return delegate.getConnection();
        }

        @Override
        public @NotNull Connection getConnection(String username, String password)
                throws SQLException {
            return getConnection();
        }

        @Override
        public PrintWriter getLogWriter() {
            return null;
        }

        @Override
        public void setLogWriter(PrintWriter out) {
            // Not needed by this fixture.
        }

        @Override
        public void setLoginTimeout(int seconds) {
            // Not needed by this fixture.
        }

        @Override
        public int getLoginTimeout() {
            return 0;
        }

        @Override
        public Logger getParentLogger() throws SQLFeatureNotSupportedException {
            throw new SQLFeatureNotSupportedException(
                    "CountingDataSource does not support java.util.logging");
        }

        @Override
        public <T> T unwrap(Class<T> iface) throws SQLException {
            throw new SQLException("CountingDataSource wraps nothing: " + iface);
        }

        @Override
        public boolean isWrapperFor(Class<?> iface) {
            return false;
        }
    }

    static final class ProbeEntity implements KekropEntity {
        private @Nullable Long id;
        @Nullable String label;
        byte @Nullable [] data;
        byte @Nullable [] limited;
        byte @Nullable [] required = new byte[0];
        @Nullable ProbeEntity snapshot;
        @Nullable Set<String> lastChanged;

        @Override
        public @Nullable Long id() {
            return id;
        }
    }

    private static final class ProbeAccess implements EntityAccess<ProbeEntity> {

        @Override
        public @Nullable Object attributeValue(
                @NotNull ProbeEntity entity, @NotNull String attributeName) {
            return switch (attributeName) {
                case "label" -> entity.label;
                case "data" -> entity.data;
                case "limited" -> entity.limited;
                case "required" -> entity.required;
                default ->
                        throw new IllegalStateException(
                                "no mapping for attribute '" + attributeName + "'");
            };
        }

        @Override
        public void writeId(@NotNull ProbeEntity entity, long id) {
            entity.id = id;
        }

        @Override
        public @Nullable Long versionValue(@NotNull ProbeEntity entity) {
            throw new UnsupportedOperationException(
                    "not exercised: this table has no version column");
        }

        @Override
        public void writeVersion(@NotNull ProbeEntity entity, long version) {
            throw new UnsupportedOperationException(
                    "not exercised: this table has no version column");
        }

        @Override
        public boolean declaresBeforeInsert() {
            return insertHook != null;
        }

        @Override
        public void beforeInsert(@NotNull ProbeEntity entity) {
            Consumer<ProbeEntity> hook = insertHook;
            if (hook != null) {
                hook.accept(entity);
            }
        }

        @Override
        public @NotNull ProbeEntity fromRow(@NotNull ResultSet row) throws SQLException {
            ProbeEntity entity = new ProbeEntity();
            entity.id = row.getLong("id");
            entity.label = JdbcValues.string(row, "label");
            entity.data = JdbcValues.bytes(row, "data");
            entity.limited = JdbcValues.bytes(row, "limited");
            entity.required = JdbcValues.bytes(row, "required");
            return entity;
        }

        /** What generated code does: a copy that clones every array, so the entity's array stays its own. */
        @Override
        public void refreshSnapshot(@NotNull ProbeEntity entity) {
            ProbeEntity copy = new ProbeEntity();
            copy.id = entity.id;
            copy.label = entity.label;
            copy.data = entity.data == null ? null : entity.data.clone();
            copy.limited = entity.limited == null ? null : entity.limited.clone();
            copy.required = entity.required == null ? null : entity.required.clone();
            entity.snapshot = copy;
        }

        @Override
        public @Nullable ProbeEntity snapshot(@NotNull ProbeEntity entity) {
            return entity.snapshot;
        }

        @Override
        public void beforeUpdate(@NotNull ProbeEntity entity, @Nullable ProbeEntity snapshot) {
            entity.lastChanged =
                    snapshot == null ? null : KekropEntities.changedAttributes(snapshot, entity);
        }
    }
}
