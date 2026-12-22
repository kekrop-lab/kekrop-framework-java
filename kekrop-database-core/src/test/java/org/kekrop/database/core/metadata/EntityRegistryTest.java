package org.kekrop.database.core.metadata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.ResultSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.SchemaMode;

// Pins DATABASE-CORE-REGISTRY-2, DATABASE-CORE-REGISTRY-3, DATABASE-CORE-REGISTRY-4,
// DATABASE-CORE-REGISTRY-5,
// DATABASE-CORE-REGISTRY-6, DATABASE-CORE-REGISTRY-7.
/**
 * Bucket-A contract oracle for {@link EntityRegistry}, pinning the contract:
 * {@code register}/{@code metaOf}/{@code all}, the duplicate-registration and unknown-lookup fail-fast
 * messages, and thread-safe concurrent registration of distinct classes. Also covers the
 * {@code registerAccess}/{@code accessOf} door — adversarial coverage — including that it is
 * genuinely independent from the {@code register}/{@code metaOf} door ("two independent
 * doors, not one combined call").
 *
 * <p>Every test resets the static registry in {@link #resetRegistry} — it is process-wide state,
 * so leaving a registration behind would leak into the next test.
 */
@DisplayName("EntityRegistry contract")
class EntityRegistryTest {

    private static final class ProbeEntityOne implements KekropEntity {}

    private static final class ProbeEntityTwo implements KekropEntity {}

    private static final class ProbeAccess implements EntityAccess<ProbeEntityOne> {
        @Override
        public @Nullable Object attributeValue(
                @NotNull ProbeEntityOne entity, @NotNull String attributeName) {
            throw new UnsupportedOperationException("not exercised by these tests");
        }

        @Override
        public void writeId(@NotNull ProbeEntityOne entity, long id) {
            // not exercised by these tests
        }

        @Override
        public @NotNull ProbeEntityOne fromRow(@NotNull ResultSet row) {
            return new ProbeEntityOne();
        }

        @Override
        public @Nullable Long versionValue(@NotNull ProbeEntityOne entity) {
            throw new UnsupportedOperationException("not exercised by these tests");
        }

        @Override
        public void writeVersion(@NotNull ProbeEntityOne entity, long version) {
            throw new UnsupportedOperationException("not exercised by these tests");
        }
    }

    private static final TableMeta PROBE_META =
            new TableMeta("probe", SchemaMode.MANAGED, List.of(), List.of());

    @AfterEach
    void resetRegistry() {
        EntityRegistry.reset();
    }

    @Test
    @DisplayName("register() then metaOf() returns the exact same TableMeta instance")
    void registerThenMetaOfRoundTrips() {
        EntityRegistry.register(ProbeEntityOne.class, PROBE_META);

        assertThat(EntityRegistry.metaOf(ProbeEntityOne.class)).isSameAs(PROBE_META);
    }

    @Test
    @DisplayName("registering the same class twice fails fast, naming the class")
    void duplicateRegistrationFailsFastNamingTheClass() {
        EntityRegistry.register(ProbeEntityOne.class, PROBE_META);

        assertThatThrownBy(() -> EntityRegistry.register(ProbeEntityOne.class, PROBE_META))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(ProbeEntityOne.class.getName());
    }

    @Test
    @DisplayName("metaOf() on an unregistered class fails fast, naming the class, never an NPE")
    void metaOfOnUnregisteredClassFailsFastNamingTheClass() {
        assertThatThrownBy(() -> EntityRegistry.metaOf(ProbeEntityOne.class))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(ProbeEntityOne.class.getName())
                .hasMessageContaining("not");
    }

    @Test
    @DisplayName("register() rejects a null entityClass")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void registerRejectsNullEntityClass() {
        assertThatThrownBy(() -> EntityRegistry.register(null, PROBE_META))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("register() rejects a null meta")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void registerRejectsNullMeta() {
        assertThatThrownBy(() -> EntityRegistry.register(ProbeEntityOne.class, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("metaOf() rejects a null entityClass")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void metaOfRejectsNullEntityClass() {
        assertThatThrownBy(() -> EntityRegistry.metaOf(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("all() is empty before any registration")
    void allIsEmptyBeforeAnyRegistration() {
        assertThat(EntityRegistry.all()).isEmpty();
    }

    @Test
    @DisplayName("all() returns every registered TableMeta")
    void allReturnsEveryRegisteredTableMeta() {
        TableMeta secondMeta = new TableMeta("probe_two", SchemaMode.MANAGED, List.of(), List.of());
        EntityRegistry.register(ProbeEntityOne.class, PROBE_META);
        EntityRegistry.register(ProbeEntityTwo.class, secondMeta);

        assertThat(EntityRegistry.all()).containsExactlyInAnyOrder(PROBE_META, secondMeta);
    }

    @Test
    @DisplayName(
            "all() is an unmodifiable snapshot: a later registration does not appear in an "
                    + "already-returned list, and the list itself cannot be mutated")
    @SuppressWarnings(
            "DataFlowIssue") // intentional mutation of an immutable list, asserting the guard
    // (INFRA-SUPPRESS-9)
    void allIsAnUnmodifiableSnapshot() {
        EntityRegistry.register(ProbeEntityOne.class, PROBE_META);
        List<TableMeta> snapshot = EntityRegistry.all();

        EntityRegistry.register(ProbeEntityTwo.class, PROBE_META);

        assertThat(snapshot).containsExactly(PROBE_META);
        assertThatThrownBy(() -> snapshot.add(PROBE_META))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName(
            "concurrent registration of distinct classes never interferes, and every one succeeds")
    void concurrentRegistrationOfDistinctClassesSucceeds() throws InterruptedException {
        int threadCount = 8;
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger failures = new AtomicInteger();

        try (ExecutorService pool = Executors.newFixedThreadPool(threadCount)) {
            for (int i = 0; i < threadCount; i++) {
                Class<? extends KekropEntity> entityClass =
                        i % 2 == 0 ? ProbeEntityOne.class : ProbeEntityTwo.class;
                TableMeta meta =
                        i % 2 == 0
                                ? PROBE_META
                                : new TableMeta(
                                        "probe_two", SchemaMode.MANAGED, List.of(), List.of());
                pool.submit(() -> {
                    ready.countDown();
                    try {
                        start.await();
                        EntityRegistry.register(entityClass, meta);
                    } catch (KekropDatabaseException expectedOnAllButOneRacer) {
                        // Exactly one racer per class wins the register(); the rest hit the
                        // intended
                        // duplicate-registration fail-fast, not a corrupted/lost registration.
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        failures.incrementAndGet();
                    }
                });
            }
            ready.await();
            start.countDown();
            pool.shutdown();
            assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }

        assertThat(failures).hasValue(0);
        assertThat(EntityRegistry.all()).hasSize(2);
        assertThat(EntityRegistry.metaOf(ProbeEntityOne.class)).isNotNull();
        assertThat(EntityRegistry.metaOf(ProbeEntityTwo.class)).isNotNull();
    }

    @Test
    @DisplayName(
            "concurrent registration of the SAME class with distinct TableMeta instances: exactly "
                    + "one racer wins, the rest see the duplicate-registration fail-fast, and the registry ends "
                    + "up holding one of the raced values intact (no lost update, no torn/corrupted state)")
    void concurrentRegistrationOfSameClassHasExactlyOneWinner() throws InterruptedException {
        int threadCount = 8;
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger duplicateRejections = new AtomicInteger();
        AtomicInteger unexpectedFailures = new AtomicInteger();
        List<TableMeta> candidates = new CopyOnWriteArrayList<>();
        for (int i = 0; i < threadCount; i++) {
            candidates.add(new TableMeta("probe_" + i, SchemaMode.MANAGED, List.of(), List.of()));
        }

        try (ExecutorService pool = Executors.newFixedThreadPool(threadCount)) {
            for (int i = 0; i < threadCount; i++) {
                TableMeta candidate = candidates.get(i);
                pool.submit(() -> {
                    ready.countDown();
                    try {
                        start.await();
                        EntityRegistry.register(ProbeEntityOne.class, candidate);
                        successes.incrementAndGet();
                    } catch (KekropDatabaseException expectedOnAllButOneRacer) {
                        duplicateRejections.incrementAndGet();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        unexpectedFailures.incrementAndGet();
                    }
                });
            }
            ready.await();
            start.countDown();
            pool.shutdown();
            assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }

        assertThat(unexpectedFailures).hasValue(0);
        assertThat(successes).hasValue(1);
        assertThat(duplicateRejections).hasValue(threadCount - 1);
        assertThat(EntityRegistry.all()).hasSize(1);
        assertThat(candidates).contains(EntityRegistry.metaOf(ProbeEntityOne.class));
    }

    // --- EntityAccess door — adversarial coverage --------------------------------

    @Test
    @DisplayName("registerAccess() then accessOf() returns the exact same EntityAccess instance")
    void registerAccessThenAccessOfRoundTrips() {
        ProbeAccess access = new ProbeAccess();

        EntityRegistry.registerAccess(ProbeEntityOne.class, access);

        assertThat(EntityRegistry.accessOf(ProbeEntityOne.class)).isSameAs(access);
    }

    @Test
    @DisplayName("registering the same class's EntityAccess twice fails fast, naming the class")
    void duplicateRegisterAccessFailsFastNamingTheClass() {
        EntityRegistry.registerAccess(ProbeEntityOne.class, new ProbeAccess());

        assertThatThrownBy(() ->
                        EntityRegistry.registerAccess(ProbeEntityOne.class, new ProbeAccess()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(ProbeEntityOne.class.getName());
    }

    @Test
    @DisplayName(
            "accessOf() on a class with no EntityAccess registered fails fast, naming the class, "
                    + "never an NPE")
    void accessOfOnUnregisteredClassFailsFastNamingTheClass() {
        assertThatThrownBy(() -> EntityRegistry.accessOf(ProbeEntityOne.class))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(ProbeEntityOne.class.getName());
    }

    @Test
    @DisplayName("registerAccess() rejects a null entityClass")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void registerAccessRejectsNullEntityClass() {
        assertThatThrownBy(() -> EntityRegistry.registerAccess(null, new ProbeAccess()))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("registerAccess() rejects a null access")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void registerAccessRejectsNullAccess() {
        assertThatThrownBy(() -> EntityRegistry.registerAccess(ProbeEntityOne.class, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("accessOf() rejects a null entityClass")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void accessOfRejectsNullEntityClass() {
        assertThatThrownBy(() -> EntityRegistry.accessOf(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName(
            "register()/registerAccess() are independent doors: registering TableMeta alone leaves "
                    + "accessOf() unregistered")
    void registerDoesNotAutoRegisterAccess() {
        EntityRegistry.register(ProbeEntityOne.class, PROBE_META);

        assertThatThrownBy(() -> EntityRegistry.accessOf(ProbeEntityOne.class))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(ProbeEntityOne.class.getName());
    }

    @Test
    @DisplayName(
            "register()/registerAccess() are independent doors: registering EntityAccess alone "
                    + "leaves metaOf() unregistered")
    void registerAccessDoesNotAutoRegisterMeta() {
        EntityRegistry.registerAccess(ProbeEntityOne.class, new ProbeAccess());

        assertThatThrownBy(() -> EntityRegistry.metaOf(ProbeEntityOne.class))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(ProbeEntityOne.class.getName());
    }

    @Test
    @DisplayName("reset() clears both the TableMeta and the EntityAccess registries")
    void resetClearsBothRegistries() {
        EntityRegistry.register(ProbeEntityOne.class, PROBE_META);
        EntityRegistry.registerAccess(ProbeEntityOne.class, new ProbeAccess());

        EntityRegistry.reset();

        assertThatThrownBy(() -> EntityRegistry.metaOf(ProbeEntityOne.class))
                .isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> EntityRegistry.accessOf(ProbeEntityOne.class))
                .isInstanceOf(KekropDatabaseException.class);
    }

    // --- field-to-column map door — happy path ---------------------------------------

    @Test
    @DisplayName("registerFieldNames() then fieldNamesOf() returns an equal field-to-column map")
    void registerFieldNamesThenFieldNamesOfRoundTrips() {
        Map<String, String> fieldToColumn = Map.of("lastName", "last_name", "age", "age");

        EntityRegistry.registerFieldNames(ProbeEntityOne.class, fieldToColumn);

        assertThat(EntityRegistry.fieldNamesOf(ProbeEntityOne.class)).isEqualTo(fieldToColumn);
    }

    @Test
    @DisplayName(
            "registerFieldNames() accepts an empty map, for an entity with no @Attribute fields")
    void registerFieldNamesAcceptsAnEmptyMap() {
        EntityRegistry.registerFieldNames(ProbeEntityOne.class, Map.of());

        assertThat(EntityRegistry.fieldNamesOf(ProbeEntityOne.class)).isEmpty();
    }

    @Test
    @DisplayName("registering the same class's field-name map twice fails fast, naming the class")
    void duplicateRegisterFieldNamesFailsFastNamingTheClass() {
        EntityRegistry.registerFieldNames(ProbeEntityOne.class, Map.of("name", "name"));

        assertThatThrownBy(() ->
                        EntityRegistry.registerFieldNames(
                                ProbeEntityOne.class, Map.of("name", "name")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(ProbeEntityOne.class.getName());
    }

    @Test
    @DisplayName(
            "fieldNamesOf() on a class with no field-name map registered fails fast, naming the "
                    + "class, never an NPE")
    void fieldNamesOfOnUnregisteredClassFailsFastNamingTheClass() {
        assertThatThrownBy(() -> EntityRegistry.fieldNamesOf(ProbeEntityOne.class))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(ProbeEntityOne.class.getName());
    }

    @Test
    @DisplayName("registerFieldNames() rejects a null entityClass")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void registerFieldNamesRejectsNullEntityClass() {
        assertThatThrownBy(() -> EntityRegistry.registerFieldNames(null, Map.of()))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("registerFieldNames() rejects a null fieldToColumn map")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void registerFieldNamesRejectsNullFieldToColumn() {
        assertThatThrownBy(() -> EntityRegistry.registerFieldNames(ProbeEntityOne.class, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("fieldNamesOf() rejects a null entityClass")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void fieldNamesOfRejectsNullEntityClass() {
        assertThatThrownBy(() -> EntityRegistry.fieldNamesOf(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName(
            "registerFieldNames() is independent from register()/registerAccess(): registering "
                    + "TableMeta alone leaves fieldNamesOf() unregistered")
    void registerDoesNotAutoRegisterFieldNames() {
        EntityRegistry.register(ProbeEntityOne.class, PROBE_META);

        assertThatThrownBy(() -> EntityRegistry.fieldNamesOf(ProbeEntityOne.class))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(ProbeEntityOne.class.getName());
    }

    @Test
    @DisplayName("reset() clears the field-name registry too")
    void resetClearsTheFieldNameRegistry() {
        EntityRegistry.registerFieldNames(ProbeEntityOne.class, Map.of("name", "name"));

        EntityRegistry.reset();

        assertThatThrownBy(() -> EntityRegistry.fieldNamesOf(ProbeEntityOne.class))
                .isInstanceOf(KekropDatabaseException.class);
    }

    @Test
    @DisplayName("registerFieldNames() stores an immutable copy and rejects a null key or value")
    void registerFieldNamesStoresAnImmutableCopyAndRejectsNulls() {
        Map<String, String> source = new java.util.HashMap<>(Map.of("lastName", "last_name"));

        EntityRegistry.registerFieldNames(ProbeEntityOne.class, source);
        source.put("age", "age");

        assertThat(EntityRegistry.fieldNamesOf(ProbeEntityOne.class)).containsOnlyKeys("lastName");
        assertThatThrownBy(() -> EntityRegistry.fieldNamesOf(ProbeEntityOne.class).put("x", "y"))
                .isInstanceOf(UnsupportedOperationException.class);

        Map<String, String> nullKey = new java.util.HashMap<>();
        nullKey.put(null, "c");
        assertThatThrownBy(() -> EntityRegistry.registerFieldNames(ProbeEntityTwo.class, nullKey))
                .isInstanceOf(NullPointerException.class);
        Map<String, String> nullValue = new java.util.HashMap<>();
        nullValue.put("f", null);
        assertThatThrownBy(() -> EntityRegistry.registerFieldNames(ProbeEntityTwo.class, nullValue))
                .isInstanceOf(NullPointerException.class);
    }
}
