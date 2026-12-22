package org.kekrop.database.core.dialect;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.ServiceConfigurationError;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.changelog.AppliedChangeLogEntry;
import org.kekrop.database.core.changelog.ChangeLogOperation;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.schema.ActualTable;
import org.kekrop.database.core.schema.SchemaOperation;

// Pins DATABASE-CORE-DIALECT-4, DATABASE-CORE-DIALECT-5, DATABASE-CORE-DIALECT-6,
// DATABASE-CORE-DIALECT-7,
// DATABASE-CORE-DIALECT-8.
/**
 * Bucket-A contract oracle for {@link DialectResolver}, pinning the contract:
 * selection by name, auto-select-single, and the full fail-fast matrix (unknown name, duplicate name,
 * none present, ambiguous-unconfigured). The fail-fast matrix runs through the package-private {@code
 * resolve(name, candidates)} test seam; the {@code ServiceLoader}-backed public path is covered
 * separately with a real {@code META-INF/services} registration ({@link FakeServiceLoaderDialect}).
 */
@DisplayName("DialectResolver contract")
class DialectResolverTest {

    /**
     * Shared no-op base for the name-only {@link Dialect} stubs below: this test exercises selection by
     * {@link Dialect#name()} only, never DML generation (precedent: {@link FakeServiceLoaderDialect}).
     */
    private abstract static class NameOnlyDialectStub implements Dialect {
        @Override
        public int supportedServerMajorVersion() {
            throw new UnsupportedOperationException(
                    "Selection-only stub: version guard is out of scope.");
        }

        @Override
        public @NotNull DmlStatement insertSql(
                @NotNull String physicalTableName, @NotNull TableMeta table) {
            throw new UnsupportedOperationException(
                    "Selection-only stub: DML generation is out of scope.");
        }

        @Override
        public @NotNull DmlStatement updateSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @Nullable WherePredicate versionPredicate) {
            throw new UnsupportedOperationException(
                    "Selection-only stub: DML generation is out of scope.");
        }

        @Override
        public @NotNull DmlStatement selectByIdSql(
                @NotNull String physicalTableName, @NotNull TableMeta table) {
            throw new UnsupportedOperationException(
                    "Selection-only stub: DML generation is out of scope.");
        }

        @Override
        public @NotNull DmlStatement countSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @Nullable WherePredicate where) {
            throw new UnsupportedOperationException(
                    "Selection-only stub: DML generation is out of scope.");
        }

        @Override
        public @NotNull DmlStatement deleteSql(
                @NotNull String physicalTableName, @NotNull TableMeta table) {
            throw new UnsupportedOperationException(
                    "Selection-only stub: DML generation is out of scope.");
        }

        @Override
        public @NotNull DmlStatement upsertSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @NotNull List<@NotNull String> keyColumns,
                boolean overwrite) {
            throw new UnsupportedOperationException(
                    "not exercised: this dialect does not cover upsert");
        }

        @Override
        public @NotNull DmlStatement deleteWhereSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @NotNull WherePredicate where) {
            throw new UnsupportedOperationException(
                    "not exercised: this dialect does not cover delete by predicate");
        }

        @Override
        public @NotNull DmlStatement lockedBatchSelectSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @NotNull WherePredicate where,
                int limit) {
            throw new UnsupportedOperationException(
                    "not exercised: this dialect does not cover batched locking reads");
        }

        @Override
        public @NotNull DmlStatement lockedSelectSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @NotNull WherePredicate where) {
            throw new UnsupportedOperationException(
                    "not exercised: this dialect does not cover upsert");
        }

        @Override
        public @NotNull List<@NotNull ActualTable> introspect(
                @NotNull Connection connection, @NotNull String tableNamePrefix) {
            throw new UnsupportedOperationException(
                    "Selection-only stub: schema reconciliation is out of scope.");
        }

        @Override
        public @NotNull List<@NotNull String> ddl(@NotNull SchemaOperation operation) {
            throw new UnsupportedOperationException(
                    "Selection-only stub: schema reconciliation is out of scope.");
        }

        @Override
        public @NotNull List<@NotNull String> externalIdBackfillDdl(
                @NotNull String physicalTableName, @NotNull AttributeMeta column) {
            throw new UnsupportedOperationException(
                    "Selection-only stub: schema reconciliation is out of scope.");
        }

        @Override
        public @NotNull List<@NotNull String> timestampBackfillDdl(
                @NotNull String physicalTableName, @NotNull AttributeMeta column) {
            throw new UnsupportedOperationException(
                    "Selection-only stub: schema reconciliation is out of scope.");
        }

        @Override
        public @NotNull DmlStatement pagedSelectSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @NotNull List<@NotNull SortKey> sortKeys,
                boolean paged,
                @Nullable WherePredicate where) {
            throw new UnsupportedOperationException(
                    "Selection-only stub: DML generation is out of scope.");
        }

        @Override
        public @NotNull DmlStatement pagedSelectWithTotalSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @NotNull List<@NotNull SortKey> sortKeys,
                @Nullable WherePredicate where) {
            throw new UnsupportedOperationException(
                    "Selection-only stub: DML generation is out of scope.");
        }

        @Override
        public void lockChangeLog(
                @NotNull Connection connection,
                @NotNull String databaseName,
                @NotNull String tableNamePrefix) {
            throw new UnsupportedOperationException(
                    "Selection-only stub: change-log runtime is out of scope.");
        }

        @Override
        public void unlockChangeLog(
                @NotNull Connection connection,
                @NotNull String databaseName,
                @NotNull String tableNamePrefix) {
            throw new UnsupportedOperationException(
                    "Selection-only stub: change-log runtime is out of scope.");
        }

        @Override
        public void ensureChangeLogHistoryTable(
                @NotNull Connection connection, @NotNull String tableNamePrefix) {
            throw new UnsupportedOperationException(
                    "Selection-only stub: change-log runtime is out of scope.");
        }

        @Override
        public @NotNull List<@NotNull AppliedChangeLogEntry> appliedChangeLogEntries(
                @NotNull Connection connection, @NotNull String tableNamePrefix) {
            throw new UnsupportedOperationException(
                    "Selection-only stub: change-log runtime is out of scope.");
        }

        @Override
        public void recordChangeLogApplied(
                @NotNull Connection connection,
                @NotNull String tableNamePrefix,
                @NotNull String id,
                @NotNull String checksum,
                boolean baseline) {
            throw new UnsupportedOperationException(
                    "Selection-only stub: change-log runtime is out of scope.");
        }

        @Override
        public @NotNull List<@NotNull String> changeLogDdl(@NotNull ChangeLogOperation operation) {
            throw new UnsupportedOperationException(
                    "Selection-only stub: change-log runtime is out of scope.");
        }
    }

    private static final class PostgresStub extends NameOnlyDialectStub {
        @Override
        public @NotNull String name() {
            return "postgres";
        }
    }

    private static final class MysqlStub extends NameOnlyDialectStub {
        @Override
        public @NotNull String name() {
            return "mysql";
        }
    }

    /** A second, distinct implementation class sharing the same {@link #name()} as {@link PostgresStub}. */
    private static final class DuplicatePostgresStub extends NameOnlyDialectStub {
        @Override
        public @NotNull String name() {
            return "postgres";
        }
    }

    /**
     * A rogue implementation violating the {@code @NotNull} contract of {@link Dialect#name()} by
     * returning {@code null}. Used to pin that the resolver validates every candidate's name eagerly,
     * regardless of which selection branch (configured-name or auto-select) would otherwise run.
     */
    private static final class NullNamedDialect extends NameOnlyDialectStub {
        @Override
        @SuppressWarnings("DataFlowIssue") // intentional contract violation, asserting the guard
        // (INFRA-SUPPRESS-9)
        public @NotNull String name() {
            return null;
        }
    }

    /** A legally-typed but empty selection key: nothing in the contract forbids it. */
    private static final class EmptyNamedDialect extends NameOnlyDialectStub {
        @Override
        public @NotNull String name() {
            return "";
        }
    }

    /**
     * A class loader that serves a single, caller-supplied URL for one service-registration resource
     * name and otherwise delegates. Class loading itself delegates to the parent (standard delegation),
     * so the listed provider class resolves against the real test classpath; only the
     * {@code META-INF/services} lookup is overridden. This isolates the broken-registration scenario
     * from the real {@link FakeServiceLoaderDialect} registration on the shared test classpath.
     * (Precedent: {@code kekrop-engine}'s {@code HandlerLoaderTest.SingleServiceClassLoader}.)
     */
    private static final class SingleServiceClassLoader extends ClassLoader {
        private final @NotNull String serviceResourceName;
        private final @NotNull URL serviceUrl;

        SingleServiceClassLoader(
                @NotNull ClassLoader parent,
                @NotNull String serviceResourceName,
                @NotNull URL serviceUrl) {
            super(parent);
            this.serviceResourceName = serviceResourceName;
            this.serviceUrl = serviceUrl;
        }

        @Override
        public Enumeration<URL> getResources(String name) throws IOException {
            if (serviceResourceName.equals(name)) {
                return Collections.enumeration(Collections.singletonList(serviceUrl));
            }
            return super.getResources(name);
        }
    }

    /**
     * A registered provider whose construction always fails, so {@code ServiceLoader} wraps it in a
     * {@link ServiceConfigurationError} on instantiation — the failure {@link
     * DialectResolver#resolve(String)} must catch and wrap into a {@link KekropDatabaseException}.
     */
    public static final class BrokenDialect extends NameOnlyDialectStub {
        public BrokenDialect() {
            throw new IllegalStateException("boom: this dialect cannot be constructed");
        }

        @Override
        public @NotNull String name() {
            return "broken";
        }
    }

    @Test
    @DisplayName("resolve(name, candidates) returns the candidate matching the configured name")
    void resolveByConfiguredNameReturnsMatchingCandidate() {
        PostgresStub postgres = new PostgresStub();
        MysqlStub mysql = new MysqlStub();

        Dialect resolved = DialectResolver.resolve("mysql", List.of(postgres, mysql));

        assertThat(resolved).isSameAs(mysql);
    }

    @Test
    @DisplayName("resolve(null, candidates) auto-selects the sole candidate")
    void resolveWithNullNameAutoSelectsSingleCandidate() {
        PostgresStub postgres = new PostgresStub();

        Dialect resolved = DialectResolver.resolve(null, List.of(postgres));

        assertThat(resolved).isSameAs(postgres);
    }

    @Test
    @DisplayName("unknown configured name fails fast, naming it and listing the available dialects")
    void unknownConfiguredNameFailsFastListingAvailableDialects() {
        assertThatThrownBy(() ->
                        DialectResolver.resolve(
                                "oracle", List.of(new PostgresStub(), new MysqlStub())))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("oracle")
                .hasMessageContaining("postgres")
                .hasMessageContaining("mysql");
    }

    @Test
    @DisplayName(
            "two discovered dialects sharing a name fail fast, naming both implementation classes")
    void duplicateDialectNameFailsFastNamingBothClasses() {
        PostgresStub first = new PostgresStub();
        DuplicatePostgresStub second = new DuplicatePostgresStub();

        assertThatThrownBy(() -> DialectResolver.resolve("postgres", List.of(first, second)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("postgres")
                .hasMessageContaining(PostgresStub.class.getName())
                .hasMessageContaining(DuplicatePostgresStub.class.getName());
    }

    @Test
    @DisplayName(
            "a duplicate name fails fast even when a different name is configured — a classpath "
                    + "inconsistency independent of the requested selection")
    void duplicateDialectNameFailsFastEvenWhenAnotherNameIsRequested() {
        PostgresStub first = new PostgresStub();
        DuplicatePostgresStub second = new DuplicatePostgresStub();
        MysqlStub mysql = new MysqlStub();

        assertThatThrownBy(() -> DialectResolver.resolve("mysql", List.of(first, second, mysql)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(PostgresStub.class.getName())
                .hasMessageContaining(DuplicatePostgresStub.class.getName());
    }

    @Test
    @DisplayName("no name configured and no candidates present fails fast")
    void noCandidatesAndNoConfiguredNameFailsFast() {
        assertThatThrownBy(() -> DialectResolver.resolve(null, List.of()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("No Dialect");
    }

    @Test
    @DisplayName(
            "no name configured and several candidates present fails fast, naming the candidates")
    void severalCandidatesAndNoConfiguredNameFailsFastNamingCandidates() {
        assertThatThrownBy(() ->
                        DialectResolver.resolve(null, List.of(new PostgresStub(), new MysqlStub())))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("postgres")
                .hasMessageContaining("mysql");
    }

    @Test
    @DisplayName("resolve(name, candidates) rejects a null candidates argument")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void resolveRejectsNullCandidates() {
        assertThatThrownBy(() -> DialectResolver.resolve("postgres", null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("resolve(name, candidates) rejects a null element within the candidates iterable")
    void resolveRejectsNullCandidateElement() {
        List<Dialect> candidatesWithNull = new ArrayList<>();
        candidatesWithNull.add(new PostgresStub());
        candidatesWithNull.add(null);

        assertThatThrownBy(() -> DialectResolver.resolve("postgres", candidatesWithNull))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName(
            "resolve(String) discovers a real ServiceLoader-registered dialect and selects it by name")
    void resolvePublicMethodDiscoversRealServiceLoaderRegistration() {
        Dialect resolved = DialectResolver.resolve(FakeServiceLoaderDialect.NAME);

        assertThat(resolved).isInstanceOf(FakeServiceLoaderDialect.class);
        assertThat(resolved.name()).isEqualTo(FakeServiceLoaderDialect.NAME);
    }

    @Test
    @DisplayName(
            "resolve(String) with a null name auto-selects the sole ServiceLoader-registered dialect")
    void resolvePublicMethodAutoSelectsSoleServiceLoaderRegistration() {
        Dialect resolved = DialectResolver.resolve(null);

        assertThat(resolved).isInstanceOf(FakeServiceLoaderDialect.class);
    }

    @Test
    @DisplayName(
            "resolve(String) with an unknown name fails fast even on the real ServiceLoader path")
    void resolvePublicMethodWithUnknownNameFailsFast() {
        assertThatThrownBy(() -> DialectResolver.resolve("does-not-exist"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("does-not-exist");
    }

    @Test
    @DisplayName("name matching is case-sensitive: a differently-cased configured name is unknown")
    void configuredNameMatchingIsCaseSensitive() {
        assertThatThrownBy(() -> DialectResolver.resolve("Postgres", List.of(new PostgresStub())))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("Postgres")
                .hasMessageContaining("postgres");
    }

    @Test
    @DisplayName(
            "a blank configured name is an unmatched configured name, not \"nothing configured\" — "
                    + "only null triggers auto-select")
    void blankConfiguredNameIsTreatedAsAnUnmatchedConfiguredNameNotAsAbsent() {
        // Exactly one candidate is present, so if "" were treated like null (absent), this would
        // auto-select it instead of failing fast — pinning that only `null` means "nothing
        // configured".
        assertThatThrownBy(() -> DialectResolver.resolve("", List.of(new PostgresStub())))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("postgres");
    }

    @Test
    @DisplayName(
            "a candidate violating the @NotNull name() contract fails fast with a NullPointerException, "
                    + "even on the auto-select path with a null configured name")
    void autoSelectRejectsSoleCandidateWithNullName() {
        assertThatThrownBy(() -> DialectResolver.resolve(null, List.of(new NullNamedDialect())))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName(
            "a null element within the candidates iterable fails fast on the auto-select path too, "
                    + "not only when a name is configured")
    void nullElementInCandidatesFailsFastOnTheAutoSelectPathToo() {
        List<Dialect> candidatesWithNull = new ArrayList<>();
        candidatesWithNull.add(new PostgresStub());
        candidatesWithNull.add(null);

        assertThatThrownBy(() -> DialectResolver.resolve(null, candidatesWithNull))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName(
            "auto-select accepts a sole candidate whose name() is the empty string — the contract "
                    + "requires no non-blank validation")
    void autoSelectAcceptsSoleCandidateWithEmptyStringName() {
        EmptyNamedDialect candidate = new EmptyNamedDialect();

        Dialect resolved = DialectResolver.resolve(null, List.of(candidate));

        assertThat(resolved).isSameAs(candidate);
    }

    @Test
    @DisplayName(
            "resolve(String) wraps a broken ServiceLoader registration in a KekropDatabaseException, "
                    + "retaining the ServiceConfigurationError as the cause")
    void resolvePublicMethodWrapsBrokenServiceRegistrationInKekropDatabaseException(
            @TempDir Path tempDir) throws IOException {
        Path serviceFile = tempDir.resolve("broken-dialect-registration");
        Files.write(serviceFile, List.of(BrokenDialect.class.getName()));
        URL serviceUrl = serviceFile.toUri().toURL();
        ClassLoader brokenLoader =
                new SingleServiceClassLoader(
                        getClass().getClassLoader(),
                        "META-INF/services/" + Dialect.class.getName(),
                        serviceUrl);

        ClassLoader original = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(brokenLoader);
        try {
            assertThatThrownBy(() -> DialectResolver.resolve("broken"))
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasCauseInstanceOf(ServiceConfigurationError.class);
        } finally {
            Thread.currentThread().setContextClassLoader(original);
        }
    }
}
