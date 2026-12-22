package org.kekrop.database.core.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.BatchUpdateException;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.ColumnType;
import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.dialect.Dialect;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.IndexMeta;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.it.PostgresItExtension;
import org.kekrop.database.postgres.PostgresDialect;

/**
 * Live-PostgreSQL proof of {@code DATABASE-CORE-RECONCILE-10}: {@link SchemaReconciler} executes the whole
 * plan in one transaction on its connection, as a JDBC batch in plan order, all-or-nothing; a failure rolls
 * everything back and is a {@link KekropDatabaseException} naming the failing statement's exact SQL with the
 * driver's exception as cause; the connection's auto-commit state is restored on both paths; the trigram
 * support step stays outside the transaction and ahead of the plan ({@code DATABASE-CORE-RECONCILE-25},
 * {@code -27}); a strict refusal executes nothing ({@code DATABASE-CORE-STRICT-4}).
 *
 * <p>A statement of the plan is forced to fail through a {@link Dialect} proxy that delegates to the real
 * {@link PostgresDialect} and replaces the rendering of one chosen operation (same package/seam precedent as
 * {@link TrgmIndexReconciliationIT}: the package-private {@code reconcile(Dialect, Connection,
 * KekropDatabaseConfig, List)} overload). What the reconciler sends to the driver is observed through a
 * recording connection proxy: {@code Statement.execute*(String)} calls, {@code addBatch(String)} calls,
 * batch runs, {@code setAutoCommit}, {@code commit} and {@code rollback}.
 */
@ExtendWith(PostgresItExtension.class)
class SchemaReconcilerTransactionIT {

    private static final String MISSING_TYPE_SQL = "CREATE TABLE tx_b (id kekrop_missing_type)";

    private static final String MISSING_COLUMN_SQL =
            "CREATE INDEX tx_c_broken ON tx_c (kekrop_missing_column)";

    private static final List<String> PLAN_TABLES = List.of("tx_a", "tx_b", "tx_c");

    private static final AttributeMeta NAME =
            new AttributeMeta("name", ColumnType.STRING, 50, -1, -1, false, null);

    // Pins DATABASE-CORE-RECONCILE-10, DATABASE-CORE-RECONCILE-12.
    @Test
    void aFailingStatementInTheMiddleOfThePlanRollsEverythingBackAndNamesItsSql(
            Connection connection) throws SQLException {
        Dialect dialect = failingDialect(createTable("tx_b"), MISSING_TYPE_SQL);

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                dialect, connection, config(SchemaChangesMode.AUTO), planModel()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(MISSING_TYPE_SQL)
                .satisfies(SchemaReconcilerTransactionIT::assertDriverFailureInCauseChain);

        assertThat(existingTables(connection))
                .as(
                        "all-or-nothing: the tables the plan created before the failing statement are rolled back")
                .isEmpty();
    }

    // Pins DATABASE-CORE-RECONCILE-10, DATABASE-CORE-RECONCILE-12.
    @Test
    void aFailingFirstStatementOfThePlanLeavesNothingAndNamesItsSql(Connection connection)
            throws SQLException {
        String failing = "CREATE TABLE tx_a (id kekrop_missing_type)";
        Dialect dialect = failingDialect(createTable("tx_a"), failing);

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                dialect, connection, config(SchemaChangesMode.AUTO), planModel()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(failing)
                .satisfies(SchemaReconcilerTransactionIT::assertDriverFailureInCauseChain);

        assertThat(existingTables(connection)).isEmpty();
    }

    // Pins DATABASE-CORE-RECONCILE-10, DATABASE-CORE-RECONCILE-12.
    @Test
    void aFailingLastStatementOfThePlanRollsBackTheTablesAndIndexesCreatedBeforeIt(
            Connection connection) throws SQLException {
        Dialect dialect =
                failingDialect(
                        operation ->
                                operation instanceof SchemaOperation.CreateIndex index
                                        && index.table().equals("tx_c"),
                        MISSING_COLUMN_SQL);

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                dialect, connection, config(SchemaChangesMode.AUTO), planModel()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(MISSING_COLUMN_SQL)
                .satisfies(SchemaReconcilerTransactionIT::assertDriverFailureInCauseChain);

        assertThat(existingTables(connection)).isEmpty();
        assertThat(indexCount(connection)).as("no index of the plan survives").isZero();
    }

    // Pins DATABASE-CORE-RECONCILE-10, DATABASE-CORE-RECONCILE-12.
    @Test
    void theFailingStatementIsNamedExactlyEvenWhenTheDriverMessageIsTranslated(
            Connection connection) throws SQLException {
        Dialect dialect = failingDialect(createTable("tx_b"), MISSING_TYPE_SQL);

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                dialect,
                                translatingBatchFailures(connection),
                                config(SchemaChangesMode.AUTO),
                                planModel()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(MISSING_TYPE_SQL)
                .satisfies(thrown ->
                        assertThat(thrown.getMessage())
                                .as("the first plan statement is not the one named")
                                .doesNotContain("CREATE TABLE tx_a"))
                .satisfies(SchemaReconcilerTransactionIT::assertDriverFailureInCauseChain);

        assertThat(existingTables(connection)).isEmpty();
    }

    // Pins DATABASE-CORE-RECONCILE-10.
    @Test
    void aFailedOpenRollsBackAndNeverCommitsThePlan(Connection connection) throws SQLException {
        Dialect dialect = failingDialect(createTable("tx_b"), MISSING_TYPE_SQL);
        ConnectionLog log = new ConnectionLog();

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                dialect,
                                recording(connection, log),
                                config(SchemaChangesMode.AUTO),
                                planModel()))
                .isInstanceOf(KekropDatabaseException.class);

        assertThat(log.rollbacks).as("the failed plan transaction is rolled back").isPositive();
        assertThat(log.commits).as("a failed plan is never committed").isZero();
        assertThat(log.autoCommitCalls).as("the plan runs with auto-commit off").startsWith(false);
    }

    // Pins DATABASE-CORE-RECONCILE-10.
    @Test
    void theWholePlanIsSentAsABatchInPlanOrderNotAsSeparateStatements(Connection connection)
            throws SQLException {
        ConnectionLog log = new ConnectionLog();
        RenderedLog rendered = new RenderedLog();
        Dialect dialect = renderingDialect(rendered);

        SchemaReconciler.reconcile(
                dialect, recording(connection, log), config(SchemaChangesMode.AUTO), planModel());

        assertThat(rendered.statements)
                .as("precondition: the plan renders statements")
                .hasSizeGreaterThan(3);
        assertThat(log.batched)
                .as("every plan statement is queued with addBatch, in plan order")
                .containsExactlyElementsOf(rendered.statements);
        assertThat(log.batchRuns).as("the batch is run").isPositive();
        assertThat(log.executed).as("no plan statement is a round trip of its own").isEmpty();
        assertThat(log.commits).as("the plan commits as one transaction").isEqualTo(1);
        assertThat(log.rollbacks).isZero();
        assertThat(log.autoCommitCalls)
                .as("auto-commit is switched off for the plan, then restored")
                .startsWith(false)
                .endsWith(true);
    }

    // Pins DATABASE-CORE-RECONCILE-10, DATABASE-CORE-RECONCILE-1.
    @Test
    void anOpenOnAnEmptySchemaCreatesTheFullSchema(Connection connection) throws SQLException {
        SchemaReconciler.reconcile(
                new PostgresDialect(), connection, config(SchemaChangesMode.AUTO), planModel());

        assertThat(existingTables(connection)).containsExactlyInAnyOrderElementsOf(PLAN_TABLES);
        assertThat(indexCount(connection)).as("one explicit index per table").isEqualTo(3);
        assertThat(connection.getAutoCommit()).isTrue();
    }

    // Pins DATABASE-CORE-RECONCILE-10, DATABASE-CORE-RECONCILE-1.
    @Test
    void aSecondOpenFindsNothingToDo(Connection connection) throws SQLException {
        SchemaReconciler.reconcile(
                new PostgresDialect(), connection, config(SchemaChangesMode.AUTO), planModel());
        ConnectionLog log = new ConnectionLog();

        SchemaReconciler.reconcile(
                new PostgresDialect(),
                recording(connection, log),
                config(SchemaChangesMode.AUTO),
                planModel());

        assertThat(log.executed).isEmpty();
        assertThat(log.batched).isEmpty();
        assertThat(log.batchRuns).isZero();
        assertThat(log.commits).isZero();
        assertThat(existingTables(connection)).containsExactlyInAnyOrderElementsOf(PLAN_TABLES);
        assertThat(connection.getAutoCommit()).isTrue();
    }

    // Pins DATABASE-CORE-RECONCILE-10, DATABASE-CORE-STRICT-4.
    @Test
    void aStrictRefusalExecutesNothing(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE tx_a (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, name text)");
        }
        TableMeta typeChange =
                new TableMeta(
                        "tx_a",
                        SchemaMode.MANAGED,
                        List.of(new AttributeMeta("name", ColumnType.INT, -1, -1, -1, false, null)),
                        List.of());
        ConnectionLog log = new ConnectionLog();

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                new PostgresDialect(),
                                recording(connection, log),
                                config(SchemaChangesMode.STRICT),
                                List.of(typeChange, table("tx_b"))))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("strict");

        assertThat(log.executed).isEmpty();
        assertThat(log.batched).isEmpty();
        assertThat(log.batchRuns).isZero();
        assertThat(log.commits).isZero();
        assertThat(existingTables(connection)).containsExactly("tx_a");
        assertThat(connection.getAutoCommit()).isTrue();
    }

    // Pins DATABASE-CORE-RECONCILE-27, DATABASE-CORE-RECONCILE-25, DATABASE-CORE-RECONCILE-10.
    @Test
    void aFailingTrigramStatementFailsBeforeAnyPlanStatementOutsideTheTransaction(
            Connection connection) throws SQLException {
        String trigramSql = "CREATE EXTENSION kekrop_missing_extension";
        Dialect dialect = dialect(operation -> false, null, trigramSql, null);
        TableMeta trgmTable =
                new TableMeta(
                        "tx_a",
                        SchemaMode.MANAGED,
                        List.of(NAME),
                        List.of(
                                new IndexMeta(
                                        List.of("name"),
                                        false,
                                        "",
                                        IndexMethod.GIN,
                                        GinOperatorClass.TRGM_OPS)));
        ConnectionLog log = new ConnectionLog();

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                dialect,
                                recording(connection, log),
                                config(SchemaChangesMode.AUTO),
                                List.of(trgmTable, table("tx_b"))))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(trigramSql)
                .satisfies(SchemaReconcilerTransactionIT::assertDriverFailureInCauseChain);

        assertThat(log.executed)
                .as("the trigram statement ran on its own, with its own auto-commit")
                .containsExactly(trigramSql);
        assertThat(log.batched).as("no plan statement was sent").isEmpty();
        assertThat(log.batchRuns).isZero();
        assertThat(log.autoCommitCalls).as("the trigram step opens no transaction").isEmpty();
        assertThat(existingTables(connection)).isEmpty();
        assertThat(connection.getAutoCommit()).isTrue();
    }

    // Pins DATABASE-CORE-RECONCILE-10.
    @Test
    void autoCommitIsBackOnAfterASuccessfulOpenAndAfterAFailedOne(Connection connection)
            throws SQLException {
        SchemaReconciler.reconcile(
                new PostgresDialect(), connection, config(SchemaChangesMode.AUTO), planModel());
        assertThat(connection.getAutoCommit()).as("after a successful open").isTrue();
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE tx_a, tx_b, tx_c");
        }
        Dialect failing = failingDialect(createTable("tx_b"), MISSING_TYPE_SQL);

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                failing, connection, config(SchemaChangesMode.AUTO), planModel()))
                .isInstanceOf(KekropDatabaseException.class);

        assertThat(connection.getAutoCommit()).as("after a failed open").isTrue();
        assertThat(existingTables(connection)).isEmpty();
    }

    // Pins DATABASE-CORE-RECONCILE-10.
    @Test
    void aConnectionThatStartedWithAutoCommitOffGetsThatStateBackOnBothPaths(Connection connection)
            throws SQLException {
        connection.setAutoCommit(false);
        SchemaReconciler.reconcile(
                new PostgresDialect(), connection, config(SchemaChangesMode.AUTO), planModel());
        assertThat(connection.getAutoCommit()).as("after a successful open").isFalse();
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS tx_a, tx_b, tx_c");
        }
        connection.commit();
        Dialect failing = failingDialect(createTable("tx_b"), MISSING_TYPE_SQL);

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                failing, connection, config(SchemaChangesMode.AUTO), planModel()))
                .isInstanceOf(KekropDatabaseException.class);

        assertThat(connection.getAutoCommit()).as("after a failed open").isFalse();
    }

    // --------------------------------------------------------------------------------------------

    private static void assertDriverFailureInCauseChain(@NotNull Throwable thrown) {
        List<Throwable> chain = new ArrayList<>();
        for (Throwable cause = thrown.getCause(); cause != null; cause = cause.getCause()) {
            chain.add(cause);
        }
        assertThat(chain)
                .as("the driver's exception is the cause")
                .anyMatch(cause ->
                        cause instanceof SQLException
                                && cause.getMessage() != null
                                && cause.getMessage().contains("kekrop_missing"));
    }

    private static @NotNull Predicate<SchemaOperation> createTable(@NotNull String table) {
        return operation ->
                operation instanceof SchemaOperation.CreateTable(TableMeta created)
                        && created.name().equals(table);
    }

    private static @NotNull TableMeta table(@NotNull String name) {
        return new TableMeta(
                name,
                SchemaMode.MANAGED,
                List.of(NAME),
                List.of(new IndexMeta(List.of("name"), false, "")));
    }

    /** Three new tables with one index each: the plan is three table creates, then three index creates. */
    private static @NotNull List<@NotNull TableMeta> planModel() {
        return List.of(table("tx_a"), table("tx_b"), table("tx_c"));
    }

    private static @NotNull KekropDatabaseConfig config(@NotNull SchemaChangesMode mode) {
        return new KekropDatabaseConfig(
                "jdbc:postgresql://unused",
                null,
                null,
                PostgresDialect.NAME,
                "reconcile-transaction-it",
                "",
                1,
                true,
                mode);
    }

    private static @NotNull Dialect failingDialect(
            @NotNull Predicate<SchemaOperation> failing, @NotNull String failingSql) {
        return dialect(failing, failingSql, null, null);
    }

    private static @NotNull Dialect renderingDialect(@NotNull RenderedLog rendered) {
        return dialect(operation -> false, null, null, rendered);
    }

    /**
     * A {@link Dialect} delegating to the real {@link PostgresDialect}, except: the rendering of an operation
     * matching {@code failing} is replaced by {@code failingSql}; {@code trigramSql}, when given, replaces
     * the trigram support statement; every rendered statement is appended to {@code rendered}, when given.
     */
    private static @NotNull Dialect dialect(
            @NotNull Predicate<SchemaOperation> failing,
            String failingSql,
            String trigramSql,
            RenderedLog rendered) {
        PostgresDialect real = new PostgresDialect();
        return (Dialect)
                Proxy.newProxyInstance(
                        Dialect.class.getClassLoader(),
                        new Class<?>[] {Dialect.class},
                        (proxy, method, args) -> {
                            if (method.getName().equals("ddl")
                                    && args != null
                                    && args[0] instanceof SchemaOperation op) {
                                List<String> statements =
                                        failing.test(op) ? List.of(failingSql) : real.ddl(op);
                                if (rendered != null) {
                                    rendered.statements.addAll(statements);
                                }
                                return statements;
                            }
                            if (method.getName().equals("trigramSupportDdl")
                                    && trigramSql != null) {
                                return List.of(trigramSql);
                            }
                            return invoke(real, method, args);
                        });
    }

    private static @NotNull Connection recording(
            @NotNull Connection real, @NotNull ConnectionLog log) {
        return (Connection)
                Proxy.newProxyInstance(
                        Connection.class.getClassLoader(),
                        new Class<?>[] {Connection.class},
                        (proxy, method, args) -> {
                            switch (method.getName()) {
                                case "setAutoCommit" -> log.autoCommitCalls.add((Boolean) args[0]);
                                case "commit" -> log.commits++;
                                case "rollback" -> {
                                    if (args == null || args.length == 0) {
                                        log.rollbacks++;
                                    }
                                }
                                default -> {}
                            }
                            Object result = invoke(real, method, args);
                            if (method.getName().equals("createStatement")
                                    && result instanceof Statement statement) {
                                return recordingStatement(statement, log);
                            }
                            return result;
                        });
    }

    /**
     * A connection whose statements rethrow every {@link BatchUpdateException} of the real driver with the
     * message translated, as pgjdbc does under a non-English locale ("Batch entry N ..." becomes text in
     * the user's language), and everything else, update counts and cause included, unchanged. A reconciler
     * that locates the failed statement by parsing the English message finds nothing to parse.
     */
    private static @NotNull Connection translatingBatchFailures(@NotNull Connection real) {
        return (Connection)
                Proxy.newProxyInstance(
                        Connection.class.getClassLoader(),
                        new Class<?>[] {Connection.class},
                        (proxy, method, args) -> {
                            Object result = invoke(real, method, args);
                            if (method.getName().equals("createStatement")
                                    && result instanceof Statement statement) {
                                return Proxy.newProxyInstance(
                                        Statement.class.getClassLoader(),
                                        new Class<?>[] {Statement.class},
                                        (statementProxy, statementMethod, statementArgs) -> {
                                            try {
                                                return invoke(
                                                        statement, statementMethod, statementArgs);
                                            } catch (BatchUpdateException e) {
                                                throw new BatchUpdateException(
                                                        "Групповая команда была прервана: "
                                                                + e.getMessage()
                                                                        .replaceFirst(
                                                                                "^Batch entry \\d+",
                                                                                "запись"),
                                                        e.getSQLState(),
                                                        e.getErrorCode(),
                                                        e.getUpdateCounts(),
                                                        e.getCause());
                                            }
                                        });
                            }
                            return result;
                        });
    }

    private static @NotNull Statement recordingStatement(
            @NotNull Statement real, @NotNull ConnectionLog log) {
        InvocationHandler handler =
                (proxy, method, args) -> {
                    String name = method.getName();
                    boolean hasSql = args != null && args.length > 0 && args[0] instanceof String;
                    if (name.equals("addBatch") && hasSql) {
                        log.batched.add((String) args[0]);
                    } else if (name.equals("executeBatch") || name.equals("executeLargeBatch")) {
                        log.batchRuns++;
                    } else if (name.startsWith("execute")
                            && !name.equals("executeQuery")
                            && hasSql) {
                        log.executed.add((String) args[0]);
                    }
                    return invoke(real, method, args);
                };
        return (Statement)
                Proxy.newProxyInstance(
                        Statement.class.getClassLoader(),
                        new Class<?>[] {Statement.class},
                        handler);
    }

    private static Object invoke(@NotNull Object target, @NotNull Method method, Object[] args)
            throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private static @NotNull List<String> existingTables(@NotNull Connection connection)
            throws SQLException {
        List<String> tables = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet rs =
                        statement.executeQuery(
                                "SELECT tablename FROM pg_catalog.pg_tables WHERE schemaname = 'public' ORDER BY tablename")) {
            while (rs.next()) {
                tables.add(rs.getString(1));
            }
        }
        return tables;
    }

    private static long indexCount(@NotNull Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rs =
                        statement.executeQuery(
                                "SELECT count(*) FROM pg_catalog.pg_indexes "
                                        + "WHERE schemaname = 'public' AND indexdef NOT LIKE '%(id)%'")) {
            rs.next();
            return rs.getLong(1);
        }
    }

    /** What the reconciler sent to the driver, as seen through {@link #recording}. */
    private static final class ConnectionLog {
        final List<String> executed = new ArrayList<>();
        final List<String> batched = new ArrayList<>();
        final List<Boolean> autoCommitCalls = new ArrayList<>();
        int batchRuns;
        int commits;
        int rollbacks;
    }

    private static final class RenderedLog {
        final List<String> statements = new ArrayList<>();
    }
}
