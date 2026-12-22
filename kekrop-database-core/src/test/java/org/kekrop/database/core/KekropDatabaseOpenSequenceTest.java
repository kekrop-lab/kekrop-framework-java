package org.kekrop.database.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.dialect.Dialect;
import org.kekrop.database.core.dialect.FakeServiceLoaderDialect;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;

/**
 * Pins DATABASE-CORE-OPEN-6 (the enum-value scan runs after schema reconciliation, on the same connection, and
 * before the database is registered; a stored value matching no constant aborts {@code open(...)}) and the
 * connection handling of DATABASE-CORE-OPEN-2 (a failure to obtain the reconciliation connection and a failure to
 * release it are diagnosed separately).
 */
@DisplayName(
        "KekropDatabase open sequence (enum scan ordering, reconciliation connection handling)")
class KekropDatabaseOpenSequenceTest {

    private enum Status {
        ACTIVE,
        DELETED
    }

    private static final class EnumScanProbeEntity implements KekropEntity {}

    @BeforeAll
    static void registerAnEntityWithAnEnumColumn() {
        AttributeMeta status =
                new AttributeMeta(
                        "status", ColumnType.ENUM, 255, -1, -1, false, null, Status.class);
        EntityRegistry.register(
                EnumScanProbeEntity.class,
                new TableMeta("enum_scan_probe", SchemaMode.MANAGED, List.of(status), List.of()));
    }

    @BeforeEach
    void resetLatch() {
        KekropDatabase.resetRegistrarLatch();
    }

    @AfterEach
    void resetDatabaseRegistry() {
        KekropDatabase.resetRegistry();
        KekropDatabase.resetRegistrarLatch();
    }

    @Test
    @DisplayName(
            "the scan runs after reconciliation, on the same connection, and its failure aborts the open")
    void scanRunsAfterReconciliationOnTheSameConnection() {
        List<String> events = new ArrayList<>();
        DataSource dataSource = dataSource(connection(events, "BOGUS"));

        assertThatThrownBy(() ->
                        KekropDatabase.reconcileSchema(
                                recordingDialect(events), dataSource, config("enum-scan-order")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("BOGUS")
                .hasMessageContaining("enum_scan_probe");

        assertThat(events)
                .containsExactly(
                        "reconcile:introspect", "scan:" + selectDistinct(), "connection:close");
    }

    @Test
    @DisplayName("an unknown stored value fails open(...) and the database is never registered")
    void unknownStoredValueFailsTheOpenWithoutRegistering() {
        DataSource dataSource = dataSource(connection(new ArrayList<>(), "BOGUS"));

        assertThatThrownBy(() ->
                        KekropDatabase.openInternal(dataSource, config("enum-scan-open"), null)
                                .close())
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("BOGUS");

        assertThatThrownBy(() -> KekropDatabase.get("enum-scan-open"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("No database is open");
    }

    @Test
    @DisplayName(
            "a failure to obtain the reconciliation connection is diagnosed as such, with the cause, and "
                    + "the database is not registered")
    void obtainFailureIsDiagnosedSeparately() {
        java.sql.SQLException failure = new java.sql.SQLException("no connection");
        DataSource broken =
                (DataSource)
                        Proxy.newProxyInstance(
                                DataSource.class.getClassLoader(),
                                new Class<?>[] {DataSource.class},
                                (proxy, method, args) -> {
                                    if ("getConnection".equals(method.getName())) {
                                        throw failure;
                                    }
                                    return defaultValue(method);
                                });

        assertThatThrownBy(() ->
                        KekropDatabase.openInternal(broken, config("open-obtain-failure"), null)
                                .close())
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessage("Failed to obtain a connection for schema reconciliation at open().")
                .hasCause(failure);

        assertThatThrownBy(() -> KekropDatabase.get("open-obtain-failure"))
                .isInstanceOf(KekropDatabaseException.class);
    }

    @Test
    @DisplayName(
            "a failure to release the connection after a successful reconciliation is diagnosed as a "
                    + "release failure, never as a borrow failure")
    void releaseFailureIsDiagnosedSeparately() {
        java.sql.SQLException failure = new java.sql.SQLException("close failed");
        DataSource dataSource = dataSource(connection(new ArrayList<>(), "ACTIVE", failure));

        assertThatThrownBy(() ->
                        KekropDatabase.openInternal(
                                        dataSource, config("open-release-failure"), null)
                                .close())
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessage(
                        "Failed to release the connection after schema reconciliation at open().")
                .hasCause(failure);

        assertThatThrownBy(() -> KekropDatabase.get("open-release-failure"))
                .isInstanceOf(KekropDatabaseException.class);
    }

    private static String selectDistinct() {
        return "SELECT DISTINCT status FROM kekrop_enum_scan_probe WHERE status IS NOT NULL";
    }

    private static @NotNull KekropDatabaseConfig config(@NotNull String name) {
        return new KekropDatabaseConfig(
                "jdbc:x", null, null, null, name, "kekrop_", 10, true, SchemaChangesMode.AUTO);
    }

    /** The auto-selected fake dialect, recording the moment reconciliation first asks it to introspect. */
    private static @NotNull Dialect recordingDialect(@NotNull List<String> events) {
        Dialect delegate = new FakeServiceLoaderDialect();
        return (Dialect)
                Proxy.newProxyInstance(
                        Dialect.class.getClassLoader(),
                        new Class<?>[] {Dialect.class},
                        (proxy, method, args) -> {
                            if ("introspect".equals(method.getName())) {
                                events.add("reconcile:introspect");
                            }
                            return invoke(delegate, method, args);
                        });
    }

    private static @NotNull Connection connection(
            @NotNull List<String> events, @NotNull String storedValue) {
        return connection(events, storedValue, null);
    }

    private static @NotNull Connection connection(
            @NotNull List<String> events,
            @NotNull String storedValue,
            java.sql.SQLException closeFailure) {
        DatabaseMetaData metaData =
                (DatabaseMetaData)
                        Proxy.newProxyInstance(
                                DatabaseMetaData.class.getClassLoader(),
                                new Class<?>[] {DatabaseMetaData.class},
                                (proxy, method, args) ->
                                        "getDatabaseMajorVersion".equals(method.getName())
                                                ? (Object)
                                                        FakeServiceLoaderDialect.FAKE_MAJOR_VERSION
                                                : defaultValue(method));
        return (Connection)
                Proxy.newProxyInstance(
                        Connection.class.getClassLoader(),
                        new Class<?>[] {Connection.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "getMetaData" -> metaData;
                                    case "createStatement" -> statement(events, storedValue);
                                    case "close" -> {
                                        events.add("connection:close");
                                        if (closeFailure != null) {
                                            throw closeFailure;
                                        }
                                        yield null;
                                    }
                                    case "equals" -> proxy == args[0];
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    default -> defaultValue(method);
                                });
    }

    private static @NotNull Statement statement(
            @NotNull List<String> events, @NotNull String storedValue) {
        return (Statement)
                Proxy.newProxyInstance(
                        Statement.class.getClassLoader(),
                        new Class<?>[] {Statement.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "executeQuery" -> {
                                        events.add("scan:" + args[0]);
                                        yield resultSet(storedValue);
                                    }
                                    case "equals" -> proxy == args[0];
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    default -> defaultValue(method);
                                });
    }

    private static @NotNull ResultSet resultSet(@NotNull String storedValue) {
        boolean[] consumed = {false};
        return (ResultSet)
                Proxy.newProxyInstance(
                        ResultSet.class.getClassLoader(),
                        new Class<?>[] {ResultSet.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "next" -> {
                                        boolean hasRow = !consumed[0];
                                        consumed[0] = true;
                                        yield hasRow;
                                    }
                                    case "getString" -> storedValue;
                                    case "equals" -> proxy == args[0];
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    default -> defaultValue(method);
                                });
    }

    private static @NotNull DataSource dataSource(@NotNull Connection connection) {
        return (DataSource)
                Proxy.newProxyInstance(
                        DataSource.class.getClassLoader(),
                        new Class<?>[] {DataSource.class},
                        (proxy, method, args) ->
                                "getConnection".equals(method.getName())
                                        ? connection
                                        : defaultValue(method));
    }

    private static Object invoke(Object target, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private static Object defaultValue(Method method) {
        Class<?> type = method.getReturnType();
        if (!type.isPrimitive() || type == void.class) {
            return null;
        }
        return type == boolean.class ? false : 0;
    }
}
