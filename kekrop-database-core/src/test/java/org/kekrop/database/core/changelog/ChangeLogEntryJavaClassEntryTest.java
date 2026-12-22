package org.kekrop.database.core.changelog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.SchemaChange;
import org.kekrop.database.core.metadata.AttributeMeta;

// Pins DATABASE-CORE-JAVAENTRY-2, DATABASE-CORE-JAVAENTRY-3.
/**
 * Bucket-A contract oracle for {@link ChangeLogEntry.JavaClassEntry} ({@code DATABASE-CORE-JAVAENTRY-1}): load, construct, run and
 * every documented failure path — driven against hand-written {@link SchemaChange} fixtures below, never a
 * real database (that end-to-end proof, converting a real column, is {@code kekrop-database-it}'s own
 * {@code JavaClassEntryIT}).
 */
@DisplayName("ChangeLogEntry.JavaClassEntry contract")
class ChangeLogEntryJavaClassEntryTest {

    private static @NotNull ChangeLogEntry.JavaClassEntry.AffectedColumn affects() {
        AttributeMeta resultingType =
                new AttributeMeta("quantity", ColumnType.INT, -1, -1, -1, false, null);
        return new ChangeLogEntry.JavaClassEntry.AffectedColumn(
                "kekrop_widget", "quantity", resultingType);
    }

    private static @NotNull ChangeLogEntry.JavaClassEntry entry(@NotNull String className) {
        return new ChangeLogEntry.JavaClassEntry(
                "java-entry", "checksum-of-class-name", className, affects());
    }

    /** A connection double that answers every call with a benign default - the failure-path tests below
     * never actually reach a JDBC call, since every one of them fails during class loading/construction,
     * strictly before {@link SchemaChange#apply} is ever invoked. */
    @SuppressWarnings("SuspiciousInvocationHandlerImplementation")
    private static @NotNull Connection dummyConnection() {
        return (Connection)
                Proxy.newProxyInstance(
                        Connection.class.getClassLoader(),
                        new Class<?>[] {Connection.class},
                        (proxy, method, args) -> null);
    }

    /** A dialect double {@link ChangeLogEntry.JavaClassEntry#apply} never actually calls (own
     * signature widening, ignored entirely by this entry kind - see {@link ChangeLogEntry#apply}'s own
     * Javadoc) - reused from {@link StubChangeLogDdlDialect} rather than a second, near-identical fixture,
     * since every method other than {@code changeLogDdl} already throws there and this suite never calls
     * any of them either. */
    private static @NotNull StubChangeLogDdlDialect dummyDialect() {
        return new StubChangeLogDdlDialect(List.of());
    }

    // --- AffectedColumn contract
    // ------------------------------------------------------------------------

    @Test
    @DisplayName(
            "AffectedColumn requires column to match resultingType.name() - the same cross-check "
                    + "ChangeLogOperation.ChangeType already applies between its own column and to.name()")
    void affectedColumnRequiresColumnToMatchResultingTypeName() {
        AttributeMeta resultingType =
                new AttributeMeta("quantity", ColumnType.INT, -1, -1, -1, false, null);

        assertThatThrownBy(() ->
                        new ChangeLogEntry.JavaClassEntry.AffectedColumn(
                                "kekrop_widget", "different", resultingType))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("different")
                .hasMessageContaining("quantity");
    }

    // --- load / construct / run
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("id(), checksum() and affects() are plain passthrough accessors")
    void exposesItsOwnFieldsVerbatim() {
        ChangeLogEntry.JavaClassEntry.AffectedColumn affects = affects();
        ChangeLogEntry.JavaClassEntry entry =
                new ChangeLogEntry.JavaClassEntry(
                        "id-1", "sum-1", RecordingSchemaChange.class.getName(), affects);

        assertThat(entry.id()).isEqualTo("id-1");
        assertThat(entry.checksum()).isEqualTo("sum-1");
        assertThat(entry.className()).isEqualTo(RecordingSchemaChange.class.getName());
        assertThat(entry.affects()).isEqualTo(affects);
    }

    @Test
    @DisplayName(
            "apply() loads the class from the application class loader, constructs it via its public "
                    + "no-arg constructor, and delegates to its own apply(Connection)")
    void loadsConstructsAndRunsTheDeclaredClass() throws SQLException {
        RecordingSchemaChange.invocationCount.set(0);
        ChangeLogEntry.JavaClassEntry entry = entry(RecordingSchemaChange.class.getName());
        Connection connection = dummyConnection();

        entry.apply(connection, dummyDialect());

        assertThat(RecordingSchemaChange.invocationCount.get()).isEqualTo(1);
        assertThat(RecordingSchemaChange.lastConnection).isSameAs(connection);
    }

    @Test
    @DisplayName(
            "a fresh instance is constructed on every apply() call - never cached across calls")
    void constructsAFreshInstanceEveryCall() throws SQLException {
        CountingSchemaChange.constructionCount.set(0);
        ChangeLogEntry.JavaClassEntry entry = entry(CountingSchemaChange.class.getName());
        Connection connection = dummyConnection();

        entry.apply(connection, dummyDialect());
        entry.apply(connection, dummyDialect());

        assertThat(CountingSchemaChange.constructionCount.get()).isEqualTo(2);
    }

    @Test
    @DisplayName(
            "apply() resolves the class from the application class loader, never the thread context "
                    + "class loader - correct even when the calling thread's own context loader could not see the "
                    + "class at all")
    void resolvesFromTheApplicationClassLoaderNeverTheThreadContextClassLoader()
            throws SQLException {
        RecordingSchemaChange.invocationCount.set(0);
        ChangeLogEntry.JavaClassEntry entry = entry(RecordingSchemaChange.class.getName());
        Connection connection = dummyConnection();
        ClassLoader originalContextLoader = Thread.currentThread().getContextClassLoader();
        // A parent-less (bootstrap-only) class loader can never see RecordingSchemaChange - if
        // apply()
        // ever consulted the thread context class loader instead of KekropDatabase's own, this
        // would fail
        // with ClassNotFoundException instead of succeeding.
        Thread.currentThread().setContextClassLoader(new ClassLoader(null) {});
        try {
            entry.apply(connection, dummyDialect());
        } finally {
            Thread.currentThread().setContextClassLoader(originalContextLoader);
        }

        assertThat(RecordingSchemaChange.invocationCount.get()).isEqualTo(1);
    }

    // --- failure paths
    // ----------------------------------------------------------------------------------

    @Test
    @DisplayName(
            "a class that does not exist fails with a KekropDatabaseException naming the class")
    void failsWhenTheClassDoesNotExist() {
        ChangeLogEntry.JavaClassEntry entry =
                entry("org.kekrop.database.core.changelog.NoSuchSchemaChange");

        assertThatThrownBy(() -> entry.apply(dummyConnection(), dummyDialect()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("org.kekrop.database.core.changelog.NoSuchSchemaChange")
                .hasCauseInstanceOf(ClassNotFoundException.class);
    }

    @Test
    @DisplayName(
            "a class that does not implement SchemaChange fails with a KekropDatabaseException "
                    + "naming the class - never a bare ClassCastException")
    void failsWhenTheClassDoesNotImplementSchemaChange() {
        ChangeLogEntry.JavaClassEntry entry = entry(NotASchemaChange.class.getName());

        assertThatThrownBy(() -> entry.apply(dummyConnection(), dummyDialect()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(NotASchemaChange.class.getName())
                .hasMessageContaining(SchemaChange.class.getName());
    }

    @Test
    @DisplayName(
            "a class with no public no-arg constructor fails with a KekropDatabaseException naming "
                    + "the class")
    void failsWhenTheClassHasNoPublicNoArgConstructor() {
        ChangeLogEntry.JavaClassEntry entry = entry(PrivateConstructorSchemaChange.class.getName());

        assertThatThrownBy(() -> entry.apply(dummyConnection(), dummyDialect()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(PrivateConstructorSchemaChange.class.getName())
                .hasCauseInstanceOf(ReflectiveOperationException.class);
    }

    @Test
    @DisplayName(
            "a constructor that itself throws fails with a KekropDatabaseException naming the class")
    void failsWhenTheConstructorItselfThrows() {
        ChangeLogEntry.JavaClassEntry entry =
                entry(ThrowingConstructorSchemaChange.class.getName());

        assertThatThrownBy(() -> entry.apply(dummyConnection(), dummyDialect()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(ThrowingConstructorSchemaChange.class.getName())
                .hasCauseInstanceOf(ReflectiveOperationException.class);
    }

    @Test
    @DisplayName(
            "a SQLException thrown from apply(Connection) propagates unwrapped, exactly like "
                    + "RawStatement's own contract")
    void propagatesASqlExceptionThrownByTheImplementation() {
        ChangeLogEntry.JavaClassEntry entry = entry(FailingSchemaChange.class.getName());

        assertThatThrownBy(() -> entry.apply(dummyConnection(), dummyDialect()))
                .isInstanceOf(SQLException.class)
                .hasMessage("simulated failure");
    }

    // --- fixtures
    // ---------------------------------------------------------------------------------------

    /** Records the exact {@link Connection} instance and how many times it was invoked. */
    public static final class RecordingSchemaChange implements SchemaChange {
        static final @NotNull AtomicInteger invocationCount = new AtomicInteger();
        static volatile @Nullable Connection lastConnection;

        @Override
        public void apply(@NotNull Connection connection) {
            invocationCount.incrementAndGet();
            lastConnection = connection;
        }
    }

    /** Counts how many TIMES it was constructed, proving apply() never reuses a cached instance. */
    public static final class CountingSchemaChange implements SchemaChange {
        static final @NotNull AtomicInteger constructionCount = new AtomicInteger();

        public CountingSchemaChange() {
            constructionCount.incrementAndGet();
        }

        @Override
        public void apply(@NotNull Connection connection) {
            // no-op
        }
    }

    /** A public class with a public no-arg constructor that does NOT implement {@link SchemaChange}. */
    public static final class NotASchemaChange {}

    /** Implements {@link SchemaChange} but exposes no PUBLIC no-arg constructor. */
    public static final class PrivateConstructorSchemaChange implements SchemaChange {
        private PrivateConstructorSchemaChange() {}

        @Override
        public void apply(@NotNull Connection connection) {
            // unreachable in these tests
        }
    }

    /** A public no-arg constructor that itself throws. */
    public static final class ThrowingConstructorSchemaChange implements SchemaChange {
        public ThrowingConstructorSchemaChange() {
            throw new IllegalStateException("simulated construction failure");
        }

        @Override
        public void apply(@NotNull Connection connection) {
            // unreachable in these tests
        }
    }

    /** {@link #apply} throws a plain {@link SQLException}. */
    public static final class FailingSchemaChange implements SchemaChange {
        @Override
        public void apply(@NotNull Connection connection) throws SQLException {
            throw new SQLException("simulated failure");
        }
    }
}
