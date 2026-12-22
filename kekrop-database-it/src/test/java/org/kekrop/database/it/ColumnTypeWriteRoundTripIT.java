package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.ColumnType;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.crud.CrudExecutor;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.schema.SchemaOperation;
import org.kekrop.database.postgres.PostgresDialect;

/**
 * Write-side round-trip coverage for every {@link ColumnType} constant, closing the coverage gap
 * exposed: {@code CrudExecutor.bindSlots} bound every non-{@code null} attribute value with an
 * untyped {@code setObject}, so PgJDBC could not infer a SQL type for {@link Instant} (the Java type
 * behind {@link ColumnType#TIMESTAMP}) and every {@code TIMESTAMP} write failed — a defect only the
 * {@code kekrop-database-e2e} sandbox caught, because this rig's CRUD write coverage never exercised
 * {@code TIMESTAMP} at all (it occurred in exactly one file, {@code SchemaIntrospectionColumnsIT}, and
 * only for introspection).
 *
 * <p><b>Per-{@link ColumnType} round trip, not a single {@code TIMESTAMP} case (planning decision,
 * 2026-08-17).</b> The failure was never specific to {@link Instant}: it is a property of how
 * {@code bindSlots} hands a Java value to the driver, so any {@link ColumnType} whose Java type the
 * driver cannot infer natively fails the same way. One table, one attribute per {@link ColumnType}
 * constant, one dedicated {@code @Test} per constant — every write goes through the ordinary CRUD path
 * ({@link CrudExecutor#save}/{@link CrudExecutor#get}), never a hand-built statement.
 *
 * <p><b>Coverage completeness is asserted, not merely hoped for.</b> {@link
 * #everyColumnTypeIsCoveredByARoundTripCaseAbove} compares {@link #COVERED_BY_A_ROUND_TRIP_CASE} (kept in
 * sync by hand, one entry per {@code @Test} method above it) against {@link EnumSet#allOf} of {@link
 * ColumnType} itself: {@link ColumnType} is additive-only, so a constant added later without a
 * matching entry here turns this one assertion red instead of leaving the new type silently uncovered.
 *
 * <p><b>No {@code kekrop-database-handler} in this module.</b> {@link ColumnTypeRoundTripEntity} and
 * {@link ColumnTypeRoundTripEntityAccess} are hand-written, exactly the same idiom {@code
 * kekrop-database-core}'s own {@code CrudExecutorTest} uses for its {@code TestEntity}/{@code
 * TestEntityAccess} — standing in for what the handler would generate. {@link ItDataSource} opens one
 * fresh physical connection per {@link TransactionContext#withConnection} borrow, independent of {@link
 * PostgresItExtension}'s own per-test {@link Connection} (used here only to (re)create the round-trip
 * table after each schema reset).
 */
@ExtendWith(PostgresItExtension.class)
class ColumnTypeWriteRoundTripIT {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    // Non-default length/precision/scale (STRING's framework default is 255, DECIMAL's is 19/4),
    // chosen
    // so a passing test isn't merely the framework default coincidentally working. That
    // AttributeMeta.length()/precision()/scale() render correctly into the physical DDL is proven
    // independently and exactly by PostgresDialectTest's string assertions; what the round trips
    // below
    // demonstrate is that a value written through the ordinary CrudExecutor path comes back
    // unchanged.
    // Only DECIMAL_SCALE is additionally discriminated by an assertion here (decimalVal().scale())
    // —
    // neither STRING_LENGTH nor DECIMAL_PRECISION is: a 50-char string round-trips the same under
    // length=50 or the default 255, and a 6-digit integer part fits under precision=10 or the
    // default 19.
    private static final int STRING_LENGTH = 50;
    private static final int DECIMAL_PRECISION = 10;
    private static final int DECIMAL_SCALE = 2;

    private static final TableMeta TABLE =
            new TableMeta(
                    "column_type_round_trip",
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta(
                                    "str_val",
                                    ColumnType.STRING,
                                    STRING_LENGTH,
                                    -1,
                                    -1,
                                    false,
                                    null),
                            new AttributeMeta("text_val", ColumnType.TEXT, -1, -1, -1, false, null),
                            new AttributeMeta("int_val", ColumnType.INT, -1, -1, -1, false, null),
                            new AttributeMeta("long_val", ColumnType.LONG, -1, -1, -1, false, null),
                            new AttributeMeta("bool_val", ColumnType.BOOL, -1, -1, -1, false, null),
                            new AttributeMeta(
                                    "decimal_val",
                                    ColumnType.DECIMAL,
                                    -1,
                                    DECIMAL_PRECISION,
                                    DECIMAL_SCALE,
                                    false,
                                    null),
                            new AttributeMeta(
                                    "timestamp_val", ColumnType.TIMESTAMP, -1, -1, -1, false, null),
                            new AttributeMeta("date_val", ColumnType.DATE, -1, -1, -1, false, null),
                            // enumClass is supplied, not left null: this hand-written TableMeta
                            // stands in for
                            // what the handler would generate, and a generated registrar always
                            // carries it for
                            // a ColumnType.ENUM attribute. Omitting it left the shared,
                            // process-wide EntityRegistry in a state that EnumColumnValidator
                            // rejects, so any
                            // KekropDatabase.open(...) later in the same failsafe JVM failed -
                            // which is exactly
                            // what KekropDatabaseExtensionIT does.
                            new AttributeMeta(
                                    "enum_val",
                                    ColumnType.ENUM,
                                    255,
                                    -1,
                                    -1,
                                    false,
                                    null,
                                    ColumnTypeRoundTripEntity.SampleEnumVal.class),
                            new AttributeMeta(
                                    "jsonb_val", ColumnType.JSONB, -1, -1, -1, false, null),
                            new AttributeMeta("uuid_val", ColumnType.UUID, -1, -1, -1, false, null),
                            new AttributeMeta(
                                    "bytes_val", ColumnType.BYTES, -1, -1, -1, false, null)),
                    List.of());

    // The set of ColumnType constants this suite explicitly exercises above via a dedicated
    // round-trip
    // @Test method, one entry per constant — see everyColumnTypeIsCoveredByARoundTripCaseAbove().
    private static final Set<ColumnType> COVERED_BY_A_ROUND_TRIP_CASE =
            EnumSet.of(
                    ColumnType.STRING,
                    ColumnType.TEXT,
                    ColumnType.INT,
                    ColumnType.LONG,
                    ColumnType.BOOL,
                    ColumnType.DECIMAL,
                    ColumnType.TIMESTAMP,
                    ColumnType.DATE,
                    ColumnType.ENUM,
                    ColumnType.JSONB,
                    ColumnType.UUID,
                    ColumnType.BYTES);

    private static CrudExecutor executor;

    @BeforeAll
    static void registerEntityAndBuildExecutor() {
        EntityRegistry.register(ColumnTypeRoundTripEntity.class, TABLE);
        EntityRegistry.registerAccess(
                ColumnTypeRoundTripEntity.class, new ColumnTypeRoundTripEntityAccess());
        executor = new CrudExecutor(DIALECT, new TransactionContext(new ItDataSource()), "");
    }

    @BeforeEach
    void recreateRoundTripTable(@NotNull Connection connection) throws SQLException {
        // PostgresItExtension already dropped and recreated the whole "public" schema for this test
        // method; the table itself must be recreated on top of that empty schema before every test,
        // via
        // the same dialect-rendered DDL SmokeIT's own CREATE TABLE test exercises (never a
        // hand-written
        // DDL string, so the physical shape stays exactly what CrudExecutor's bindSlots() will
        // target).
        try (Statement statement = connection.createStatement()) {
            for (String ddl : DIALECT.ddl(new SchemaOperation.CreateTable(TABLE))) {
                statement.execute(ddl);
            }
        }
    }

    @Test
    void stringRoundTripsAtItsConfiguredLength() {
        ColumnTypeRoundTripEntity entity = new ColumnTypeRoundTripEntity();
        entity.setStrVal("x".repeat(STRING_LENGTH));

        ColumnTypeRoundTripEntity persisted = saveAndReload(entity);

        assertThat(persisted.strVal()).isEqualTo("x".repeat(STRING_LENGTH));
    }

    @Test
    void textRoundTripsWithNoLengthLimit() {
        ColumnTypeRoundTripEntity entity = new ColumnTypeRoundTripEntity();
        entity.setTextVal(
                "kekrop unbounded text value, well past varchar("
                        + STRING_LENGTH
                        + ")'s own limit");

        ColumnTypeRoundTripEntity persisted = saveAndReload(entity);

        assertThat(persisted.textVal())
                .isEqualTo(
                        "kekrop unbounded text value, well past varchar("
                                + STRING_LENGTH
                                + ")'s own limit");
    }

    @Test
    void intRoundTrips() {
        ColumnTypeRoundTripEntity entity = new ColumnTypeRoundTripEntity();
        entity.setIntVal(-123456);

        ColumnTypeRoundTripEntity persisted = saveAndReload(entity);

        assertThat(persisted.intVal()).isEqualTo(-123456);
    }

    @Test
    void longRoundTrips() {
        ColumnTypeRoundTripEntity entity = new ColumnTypeRoundTripEntity();
        entity.setLongVal(9_876_543_210L);

        ColumnTypeRoundTripEntity persisted = saveAndReload(entity);

        assertThat(persisted.longVal()).isEqualTo(9_876_543_210L);
    }

    @Test
    void boolRoundTrips() {
        ColumnTypeRoundTripEntity entity = new ColumnTypeRoundTripEntity();
        entity.setBoolVal(true);

        ColumnTypeRoundTripEntity persisted = saveAndReload(entity);

        assertThat(persisted.boolVal()).isTrue();
    }

    @Test
    void decimalRoundTripsAtItsConfiguredPrecisionAndScale() {
        // "123456.78" has 6 integer digits + 2 fractional digits — well under the configured
        // precision=10. The scale assertion below discriminates DECIMAL_SCALE from the framework
        // default
        // (4), but this value does not discriminate DECIMAL_PRECISION from its own default (19);
        // see the
        // class-level comment on DECIMAL_PRECISION/DECIMAL_SCALE above.
        BigDecimal value = new BigDecimal("123456.78");
        ColumnTypeRoundTripEntity entity = new ColumnTypeRoundTripEntity();
        entity.setDecimalVal(value);

        ColumnTypeRoundTripEntity persisted = saveAndReload(entity);

        BigDecimal decimalVal =
                Objects.requireNonNull(
                        persisted.decimalVal(),
                        "decimalVal was just written and reloaded — it must round-trip non-null");
        assertThat(decimalVal).isEqualByComparingTo(value);
        assertThat(decimalVal.scale()).isEqualTo(DECIMAL_SCALE);
    }

    @Test
    void timestampRoundTripsAnInstantBoundThroughTheRealWritePath() {
        // Reproduces the shape exactly: an Instant value, bound through CrudExecutor's ordinary
        // save() path against real PostgreSQL. Truncated to microseconds — PostgreSQL's own
        // timestamptz
        // resolution — so the round trip is an exact equality, not a tolerance-based comparison.
        Instant value = Instant.now().truncatedTo(ChronoUnit.MICROS);
        ColumnTypeRoundTripEntity entity = new ColumnTypeRoundTripEntity();
        entity.setTimestampVal(value);

        ColumnTypeRoundTripEntity persisted = saveAndReload(entity);

        assertThat(persisted.timestampVal()).isEqualTo(value);
    }

    @Test
    void dateRoundTrips() {
        LocalDate value = LocalDate.of(2026, 8, 17);
        ColumnTypeRoundTripEntity entity = new ColumnTypeRoundTripEntity();
        entity.setDateVal(value);

        ColumnTypeRoundTripEntity persisted = saveAndReload(entity);

        assertThat(persisted.dateVal()).isEqualTo(value);
    }

    @Test
    void enumRoundTripsAsItsOwnName() {
        // Stored as the constant's own name, never ordinal — the round trip through the
        // real varchar column is what proves ColumnType.ENUM's write (CrudExecutor#bindableValueOf)
        // and
        // read (JdbcValues#enumValue) conversions actually agree with each other against
        // PostgreSQL.
        ColumnTypeRoundTripEntity.SampleEnumVal value =
                ColumnTypeRoundTripEntity.SampleEnumVal.SECOND;
        ColumnTypeRoundTripEntity entity = new ColumnTypeRoundTripEntity();
        entity.setEnumVal(value);

        ColumnTypeRoundTripEntity persisted = saveAndReload(entity);

        assertThat(persisted.enumVal()).isEqualTo(value);
    }

    // Pins DATABASE-TYPE-16, DATABASE-TYPE-17.
    @Test
    void jsonbRoundTripsAJsonDocumentThroughTheRealWritePath(Connection connection)
            throws SQLException {
        ColumnTypeRoundTripEntity entity = new ColumnTypeRoundTripEntity();
        entity.setJsonbVal("{\"b\":[1,2],  \"a\": 1}");

        ColumnTypeRoundTripEntity persisted = saveAndReload(entity);

        // PostgreSQL normalizes a stored jsonb value, so the text may differ; the JSON value may
        // not.
        try (PreparedStatement statement =
                connection.prepareStatement("SELECT ?::jsonb = ?::jsonb")) {
            statement.setString(1, "{\"a\": 1, \"b\": [1, 2]}");
            statement.setString(2, Objects.requireNonNull(persisted.jsonbVal()));
            try (ResultSet rs = statement.executeQuery()) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getBoolean(1)).isTrue();
            }
        }
    }

    // Pins DATABASE-TYPE-16.
    @Test
    void jsonbJavaNullIsSqlNullAndTheJsonLiteralNullIsAValue() {
        ColumnTypeRoundTripEntity absent = new ColumnTypeRoundTripEntity();
        ColumnTypeRoundTripEntity literal = new ColumnTypeRoundTripEntity();
        literal.setJsonbVal("null");

        ColumnTypeRoundTripEntity persistedAbsent = saveAndReload(absent);
        ColumnTypeRoundTripEntity persistedLiteral = saveAndReload(literal);

        assertThat(persistedAbsent.jsonbVal()).isNull();
        assertThat(persistedLiteral.jsonbVal()).isEqualTo("null");
    }

    // Pins DATABASE-TYPE-19, DATABASE-CORE-VALUES-1.
    @Test
    void uuidRoundTripsAsTheSameJavaUtilUuid() {
        UUID value = UUID.fromString("0b6d1c1e-5c1f-4f0e-9a52-3f7a9d2e8c41");
        ColumnTypeRoundTripEntity entity = new ColumnTypeRoundTripEntity();
        entity.setUuidVal(value);

        ColumnTypeRoundTripEntity persisted = saveAndReload(entity);

        assertThat(persisted.uuidVal()).isEqualTo(value);
    }

    // Pins DATABASE-TYPE-19, DATABASE-CORE-VALUES-1.
    @Test
    void uuidJavaNullIsSqlNullAndReadsBackNull() {
        ColumnTypeRoundTripEntity entity = new ColumnTypeRoundTripEntity();

        ColumnTypeRoundTripEntity persisted = saveAndReload(entity);

        assertThat(persisted.uuidVal()).isNull();
    }

    // Pins DATABASE-TYPE-21, DATABASE-CORE-VALUES-10, DATABASE-CORE-CRUD-10.
    @Test
    void bytesRoundTripsAsTheSameContent() {
        byte[] value = {0, 1, 2, (byte) 0x7f, (byte) 0x80, (byte) 0xff};
        ColumnTypeRoundTripEntity entity = new ColumnTypeRoundTripEntity();
        entity.setBytesVal(value);

        ColumnTypeRoundTripEntity persisted = saveAndReload(entity);

        assertThat(persisted.bytesVal()).isEqualTo(value);
    }

    // Pins DATABASE-TYPE-21, DATABASE-CORE-CRUD-10.
    @Test
    void bytesJavaNullIsSqlNullAndAnEmptyArrayIsADistinctValue() {
        ColumnTypeRoundTripEntity absent = new ColumnTypeRoundTripEntity();
        ColumnTypeRoundTripEntity empty = new ColumnTypeRoundTripEntity();
        empty.setBytesVal(new byte[0]);

        ColumnTypeRoundTripEntity persistedAbsent = saveAndReload(absent);
        ColumnTypeRoundTripEntity persistedEmpty = saveAndReload(empty);

        assertThat(persistedAbsent.bytesVal()).isNull();
        assertThat(persistedEmpty.bytesVal()).isNotNull().isEmpty();
    }

    @Test
    void everyColumnTypeIsCoveredByARoundTripCaseAbove() {
        assertThat(COVERED_BY_A_ROUND_TRIP_CASE)
                .containsExactlyInAnyOrderElementsOf(EnumSet.allOf(ColumnType.class));
    }

    private static @NotNull ColumnTypeRoundTripEntity saveAndReload(
            @NotNull ColumnTypeRoundTripEntity entity) {
        executor.save(entity);
        Long id = Objects.requireNonNull(entity.id(), "save() must have assigned an id by now");
        return executor.get(ColumnTypeRoundTripEntity.class, id)
                .orElseThrow(
                        () -> new AssertionError("Just-saved entity not found by id " + id + "."));
    }
}
