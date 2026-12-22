package org.kekrop.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.time.Instant;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// Pins DATABASE-ENTITY-2, DATABASE-ENTITY-4, DATABASE-ENTITY-5, DATABASE-ENTITY-6.
/**
 * Bucket-A contract oracle for {@link KekropEntity}, pinning the contract (grown:
 *zero type parameters, the exact {@code save}/{@code delete}/{@code id}/
 * {@code createdAt}/{@code updatedAt}/{@code externalId}/{@code isPersisted}/{@code requireId}/
 * {@code deleteIfExists} member set, that each member is a {@code default} method, and that invoking
 * any of them on an unprocessed implementor fails fast with a {@link KekropDatabaseException} naming
 * the concrete implementing class (mechanism) — except {@code requireId} on an entity that IS
 * processed but not yet persisted, which throws {@link IllegalStateException} instead.
 */
@DisplayName("KekropEntity contract")
class KekropEntityContractTest {

    /**
     * A plain implementor that overrides nothing — standing in for a user entity class the kekrop
     * build never processed (handler weaves in real overrides only at build time).
     */
    private static final class UnprocessedEntity implements KekropEntity {}

    /**
     * Stands in for the boundary: a hand-written override of {@code save} only, as if the
     * handler had generated an override for that one member while {@code delete}/{@code id}
     * remain unprocessed (declared = hand-written, undeclared = still the diagnostic default).
     */
    private static final class PartiallyOverriddenEntity implements KekropEntity {

        private boolean saved;

        @Override
        public void save() {
            saved = true;
        }
    }

    /**
     * An unprocessed entity reached only through a subclass, to prove the diagnostic message names
     * the concrete runtime class ({@code getClass()}), not the class that first declares/implements
     * the interface.
     */
    private static class UnprocessedEntityBase implements KekropEntity {}

    private static final class UnprocessedEntitySubclass extends UnprocessedEntityBase {}

    /**
     * A stub implementor that overrides {@code id()} only, standing in for a processed entity whose
     * mutable id is externally settable for the test — used to exercise {@link KekropEntity#isPersisted()}
     * and {@link KekropEntity#requireId()} as real {@code default} methods layered over a
     * handler-generated {@code id()} override. Not {@code final}: {@link IdOnlyEntitySubclass} extends
     * it to prove {@code requireId()}'s diagnostic names the concrete runtime class.
     */
    private static class IdOnlyEntity implements KekropEntity {

        private @Nullable Long id;

        @Override
        public @Nullable Long id() {
            return id;
        }
    }

    /**
     * An {@link IdOnlyEntity}, reached only through a subclass, to prove the {@code IllegalStateException}
     * thrown by {@link KekropEntity#requireId} names the concrete runtime class ({@code getClass}),
     * not the class that first overrides {@code id} — mirroring
     * {@link UnprocessedEntitySubclass} for the diagnostic.
     */
    private static final class IdOnlyEntitySubclass extends IdOnlyEntity {}

    /**
     * A hand-written override of both {@code isPersisted} and {@code requireId} themselves — as if
     * a consumer overrode the growth-path defaults directly, rather than only {@code id} — proving the
     * boundary holds for these two members exactly as it already does for {@code save}: the
     * hand-written body wins, and {@link #id}'s own diagnostic default is never reached.
     */
    private static final class OverriddenPersistencePredicateEntity implements KekropEntity {

        @Override
        public boolean isPersisted() {
            return true;
        }

        @Override
        public long requireId() {
            return -1L;
        }
    }

    /**
     * Stands in for a fully handler-processed entity: every default is overridden, proving the
     * interface is safely and completely implementable by hand-written (or generated) code, with no
     * hidden member the compiler would silently leave un-overridden.
     */
    private static final class FullyProcessedEntity implements KekropEntity {

        private @Nullable Long id;
        private @Nullable Instant createdAt;
        private @Nullable Instant updatedAt;
        private @Nullable String externalId;
        private boolean saved;
        private boolean deleted;
        private boolean deleteIfExistsCalled;

        @Override
        public void save() {
            saved = true;
            id = 42L;
            createdAt = Instant.EPOCH;
            updatedAt = Instant.EPOCH;
            externalId = "018f3b3a-0000-7000-8000-000000000000";
        }

        @Override
        public void delete() {
            deleted = true;
        }

        @Override
        public boolean deleteIfExists() {
            deleteIfExistsCalled = true;
            return true;
        }

        @Override
        public @Nullable Long id() {
            return id;
        }

        @Override
        public @Nullable Instant createdAt() {
            return createdAt;
        }

        @Override
        public @Nullable Instant updatedAt() {
            return updatedAt;
        }

        @Override
        public @Nullable String externalId() {
            return externalId;
        }
    }

    @Test
    @DisplayName("is an interface")
    void isAnInterface() {
        assertThat(KekropEntity.class.isInterface()).isTrue();
    }

    @Test
    @DisplayName("has zero type parameters (non-generic by design)")
    void hasZeroTypeParameters() {
        assertThat(KekropEntity.class.getTypeParameters()).isEmpty();
    }

    @Test
    @DisplayName(
            "declares exactly the default members save/delete/id/createdAt/updatedAt/externalId/"
                    + "isPersisted/requireId/deleteIfExists")
    void declaresExactlyTheContractMembers() {
        assertThat(KekropEntity.class.getDeclaredMethods())
                .filteredOn(Method::isDefault)
                .extracting(Method::getName)
                .containsExactlyInAnyOrder(
                        "save",
                        "delete",
                        "id",
                        "createdAt",
                        "updatedAt",
                        "externalId",
                        "isPersisted",
                        "requireId",
                        "deleteIfExists");
    }

    @Test
    @DisplayName("save() is a no-arg default method returning void")
    void saveIsANoArgVoidDefaultMethod() throws NoSuchMethodException {
        Method save = KekropEntity.class.getDeclaredMethod("save");

        assertThat(save.isDefault()).isTrue();
        assertThat(save.getParameterCount()).isZero();
        assertThat(save.getReturnType()).isEqualTo(void.class);
    }

    @Test
    @DisplayName("delete() is a no-arg default method returning void")
    void deleteIsANoArgVoidDefaultMethod() throws NoSuchMethodException {
        Method delete = KekropEntity.class.getDeclaredMethod("delete");

        assertThat(delete.isDefault()).isTrue();
        assertThat(delete.getParameterCount()).isZero();
        assertThat(delete.getReturnType()).isEqualTo(void.class);
    }

    @Test
    @DisplayName("deleteIfExists() is a no-arg default method returning boolean")
    void deleteIfExistsIsANoArgBooleanDefaultMethod() throws NoSuchMethodException {
        Method deleteIfExists = KekropEntity.class.getDeclaredMethod("deleteIfExists");

        assertThat(deleteIfExists.isDefault()).isTrue();
        assertThat(deleteIfExists.getParameterCount()).isZero();
        assertThat(deleteIfExists.getReturnType()).isEqualTo(boolean.class);
    }

    @Test
    @DisplayName("id() is a no-arg default method returning Long")
    void idIsANoArgLongDefaultMethod() throws NoSuchMethodException {
        Method id = KekropEntity.class.getDeclaredMethod("id");

        assertThat(id.isDefault()).isTrue();
        assertThat(id.getParameterCount()).isZero();
        assertThat(id.getReturnType()).isEqualTo(Long.class);
    }

    @Test
    @DisplayName("createdAt() is a no-arg default method returning Instant")
    void createdAtIsANoArgInstantDefaultMethod() throws NoSuchMethodException {
        Method createdAt = KekropEntity.class.getDeclaredMethod("createdAt");

        assertThat(createdAt.isDefault()).isTrue();
        assertThat(createdAt.getParameterCount()).isZero();
        assertThat(createdAt.getReturnType()).isEqualTo(Instant.class);
    }

    @Test
    @DisplayName("updatedAt() is a no-arg default method returning Instant")
    void updatedAtIsANoArgInstantDefaultMethod() throws NoSuchMethodException {
        Method updatedAt = KekropEntity.class.getDeclaredMethod("updatedAt");

        assertThat(updatedAt.isDefault()).isTrue();
        assertThat(updatedAt.getParameterCount()).isZero();
        assertThat(updatedAt.getReturnType()).isEqualTo(Instant.class);
    }

    @Test
    @DisplayName("externalId() is a no-arg default method returning String")
    void externalIdIsANoArgStringDefaultMethod() throws NoSuchMethodException {
        Method externalId = KekropEntity.class.getDeclaredMethod("externalId");

        assertThat(externalId.isDefault()).isTrue();
        assertThat(externalId.getParameterCount()).isZero();
        assertThat(externalId.getReturnType()).isEqualTo(String.class);
    }

    @Test
    @DisplayName("isPersisted() is a no-arg default method returning boolean")
    void isPersistedIsANoArgBooleanDefaultMethod() throws NoSuchMethodException {
        Method isPersisted = KekropEntity.class.getDeclaredMethod("isPersisted");

        assertThat(isPersisted.isDefault()).isTrue();
        assertThat(isPersisted.getParameterCount()).isZero();
        assertThat(isPersisted.getReturnType()).isEqualTo(boolean.class);
    }

    @Test
    @DisplayName("requireId() is a no-arg default method returning long")
    void requireIdIsANoArgLongDefaultMethod() throws NoSuchMethodException {
        Method requireId = KekropEntity.class.getDeclaredMethod("requireId");

        assertThat(requireId.isDefault()).isTrue();
        assertThat(requireId.getParameterCount()).isZero();
        assertThat(requireId.getReturnType()).isEqualTo(long.class);
    }

    @Test
    @DisplayName("isPersisted() is false while id() is null and true once id() returns a value")
    void isPersistedReflectsIdNullability() {
        IdOnlyEntity entity = new IdOnlyEntity();

        assertThat(entity.isPersisted()).isFalse();

        entity.id = 7L;

        assertThat(entity.isPersisted()).isTrue();
    }

    @Test
    @DisplayName("requireId() returns the unboxed id() value once persisted")
    void requireIdReturnsTheUnboxedIdOnceSet() {
        IdOnlyEntity entity = new IdOnlyEntity();
        entity.id = 7L;

        assertThat(entity.requireId()).isEqualTo(7L);
    }

    @Test
    @DisplayName(
            "requireId() on a not-yet-persisted entity throws IllegalStateException naming the class")
    void requireIdOnNotYetPersistedEntityThrowsNamingTheClass() {
        IdOnlyEntity entity = new IdOnlyEntity();

        assertThatThrownBy(entity::requireId)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(IdOnlyEntity.class.getName())
                .hasMessageNotContaining("7");
    }

    @Test
    @DisplayName(
            "isPersisted() keys on id() null-ness, never on truthiness: true for zero, negative and MIN_VALUE ids alike")
    void isPersistedKeysOnNullnessNotTruthiness() {
        IdOnlyEntity zero = new IdOnlyEntity();
        zero.id = 0L;
        IdOnlyEntity negative = new IdOnlyEntity();
        negative.id = -1L;
        IdOnlyEntity minValue = new IdOnlyEntity();
        minValue.id = Long.MIN_VALUE;

        assertThat(zero.isPersisted()).isTrue();
        assertThat(negative.isPersisted()).isTrue();
        assertThat(minValue.isPersisted()).isTrue();
    }

    @Test
    @DisplayName(
            "requireId() unboxes zero, negative and MIN_VALUE ids without misinterpreting the sentinel-looking value")
    void requireIdUnboxesBoundaryValuesFaithfully() {
        IdOnlyEntity zero = new IdOnlyEntity();
        zero.id = 0L;
        IdOnlyEntity negative = new IdOnlyEntity();
        negative.id = -1L;
        IdOnlyEntity minValue = new IdOnlyEntity();
        minValue.id = Long.MIN_VALUE;

        assertThat(zero.requireId()).isEqualTo(0L);
        assertThat(negative.requireId()).isEqualTo(-1L);
        assertThat(minValue.requireId()).isEqualTo(Long.MIN_VALUE);
    }

    @Test
    @DisplayName(
            "requireId()'s IllegalStateException names the concrete runtime subclass, not the class that first overrides id()")
    void requireIdDiagnosticNamesTheConcreteSubclassNotTheDeclaringClass() {
        IdOnlyEntitySubclass entity = new IdOnlyEntitySubclass();

        assertThatThrownBy(entity::requireId)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(IdOnlyEntitySubclass.class.getName())
                .hasMessageNotContaining(IdOnlyEntity.class.getName() + "'");
    }

    @Test
    @DisplayName(
            "a hand-written override of isPersisted()/requireId() runs instead of the id()-derived default (D3 boundary)")
    void handWrittenOverrideOfPersistenceMembersRunsInsteadOfTheDefault() {
        OverriddenPersistencePredicateEntity entity = new OverriddenPersistencePredicateEntity();

        assertThat(entity.isPersisted()).isTrue();
        assertThat(entity.requireId()).isEqualTo(-1L);
    }

    @Test
    @DisplayName(
            "isPersisted() on an unprocessed entity reached through a subclass still throws KekropDatabaseException naming the subclass")
    void isPersistedOnUnprocessedSubclassThrowsNamingTheSubclass() {
        UnprocessedEntitySubclass entity = new UnprocessedEntitySubclass();

        assertThatThrownBy(entity::isPersisted)
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(UnprocessedEntitySubclass.class.getName())
                .hasMessageNotContaining(UnprocessedEntityBase.class.getName() + "'");
    }

    @Test
    @DisplayName(
            "requireId() on an unprocessed entity reached through a subclass still throws KekropDatabaseException, naming the subclass, not IllegalStateException")
    void requireIdOnUnprocessedSubclassThrowsNamingTheSubclass() {
        UnprocessedEntitySubclass entity = new UnprocessedEntitySubclass();

        assertThatThrownBy(entity::requireId)
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(UnprocessedEntitySubclass.class.getName())
                .hasMessageNotContaining(UnprocessedEntityBase.class.getName() + "'");
    }

    @Test
    @DisplayName(
            "isPersisted() on an unprocessed implementor throws KekropDatabaseException naming the class")
    void isPersistedOnUnprocessedEntityThrowsNamingTheClass() {
        UnprocessedEntity entity = new UnprocessedEntity();

        assertThatThrownBy(entity::isPersisted)
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(UnprocessedEntity.class.getName())
                .hasMessageContaining("not processed");
    }

    @Test
    @DisplayName(
            "requireId() on an unprocessed implementor throws KekropDatabaseException, not IllegalStateException")
    void requireIdOnUnprocessedEntityThrowsNamingTheClass() {
        UnprocessedEntity entity = new UnprocessedEntity();

        assertThatThrownBy(entity::requireId)
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(UnprocessedEntity.class.getName())
                .hasMessageContaining("not processed");
    }

    @Test
    @DisplayName(
            "save() on an unprocessed implementor throws KekropDatabaseException naming the class")
    void saveOnUnprocessedEntityThrowsNamingTheClass() {
        UnprocessedEntity entity = new UnprocessedEntity();

        assertThatThrownBy(entity::save)
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(UnprocessedEntity.class.getName())
                .hasMessageContaining("not processed");
    }

    @Test
    @DisplayName(
            "delete() on an unprocessed implementor throws KekropDatabaseException naming the class")
    void deleteOnUnprocessedEntityThrowsNamingTheClass() {
        UnprocessedEntity entity = new UnprocessedEntity();

        assertThatThrownBy(entity::delete)
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(UnprocessedEntity.class.getName())
                .hasMessageContaining("not processed");
    }

    @Test
    @DisplayName(
            "id() on an unprocessed implementor throws KekropDatabaseException naming the class")
    void idOnUnprocessedEntityThrowsNamingTheClass() {
        UnprocessedEntity entity = new UnprocessedEntity();

        assertThatThrownBy(entity::id)
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(UnprocessedEntity.class.getName())
                .hasMessageContaining("not processed");
    }

    @Test
    @DisplayName(
            "createdAt() on an unprocessed implementor throws KekropDatabaseException naming the class")
    void createdAtOnUnprocessedEntityThrowsNamingTheClass() {
        UnprocessedEntity entity = new UnprocessedEntity();

        assertThatThrownBy(entity::createdAt)
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(UnprocessedEntity.class.getName())
                .hasMessageContaining("not processed");
    }

    @Test
    @DisplayName(
            "updatedAt() on an unprocessed implementor throws KekropDatabaseException naming the class")
    void updatedAtOnUnprocessedEntityThrowsNamingTheClass() {
        UnprocessedEntity entity = new UnprocessedEntity();

        assertThatThrownBy(entity::updatedAt)
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(UnprocessedEntity.class.getName())
                .hasMessageContaining("not processed");
    }

    @Test
    @DisplayName(
            "externalId() on an unprocessed implementor throws KekropDatabaseException naming the class")
    void externalIdOnUnprocessedEntityThrowsNamingTheClass() {
        UnprocessedEntity entity = new UnprocessedEntity();

        assertThatThrownBy(entity::externalId)
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(UnprocessedEntity.class.getName())
                .hasMessageContaining("not processed");
    }

    @Test
    @DisplayName(
            "deleteIfExists() on an unprocessed implementor throws KekropDatabaseException naming the class")
    void deleteIfExistsOnUnprocessedEntityThrowsNamingTheClass() {
        UnprocessedEntity entity = new UnprocessedEntity();

        assertThatThrownBy(entity::deleteIfExists)
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(UnprocessedEntity.class.getName())
                .hasMessageContaining("not processed");
    }

    @Test
    @DisplayName(
            "a hand-written override of save() runs instead of the diagnostic default (D3 boundary)")
    void handWrittenOverrideOfSaveRunsInsteadOfTheDefault() {
        PartiallyOverriddenEntity entity = new PartiallyOverriddenEntity();

        entity.save();

        assertThat(entity.saved).isTrue();
    }

    @Test
    @DisplayName(
            "delete() still throws on a partially-overridden entity that only hand-writes save()")
    void deleteStillThrowsOnAPartiallyOverriddenEntity() {
        PartiallyOverriddenEntity entity = new PartiallyOverriddenEntity();

        assertThatThrownBy(entity::delete)
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(PartiallyOverriddenEntity.class.getName())
                .hasMessageContaining("not processed");
    }

    @Test
    @DisplayName("id() still throws on a partially-overridden entity that only hand-writes save()")
    void idStillThrowsOnAPartiallyOverriddenEntity() {
        PartiallyOverriddenEntity entity = new PartiallyOverriddenEntity();

        assertThatThrownBy(entity::id)
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(PartiallyOverriddenEntity.class.getName())
                .hasMessageContaining("not processed");
    }

    @Test
    @DisplayName(
            "the diagnostic names the concrete runtime subclass, not the class that implements KekropEntity")
    void diagnosticNamesTheConcreteSubclassNotTheDeclaringClass() {
        UnprocessedEntitySubclass entity = new UnprocessedEntitySubclass();

        assertThatThrownBy(entity::save)
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(UnprocessedEntitySubclass.class.getName())
                .hasMessageNotContaining(UnprocessedEntityBase.class.getName() + "'");
    }

    @Test
    @DisplayName(
            "a fully hand-written implementor overriding every processed member compiles and runs cleanly")
    void fullyProcessedEntityNeverInvokesTheDiagnosticDefaults() {
        FullyProcessedEntity entity = new FullyProcessedEntity();

        assertThat(entity.id()).isNull();
        assertThat(entity.createdAt()).isNull();
        assertThat(entity.updatedAt()).isNull();
        assertThat(entity.externalId()).isNull();

        entity.save();
        entity.delete();

        assertThat(entity.deleteIfExists()).isTrue();

        assertThat(entity.saved).isTrue();
        assertThat(entity.deleted).isTrue();
        assertThat(entity.deleteIfExistsCalled).isTrue();
        assertThat(entity.id()).isEqualTo(42L);
        assertThat(entity.createdAt()).isEqualTo(Instant.EPOCH);
        assertThat(entity.updatedAt()).isEqualTo(Instant.EPOCH);
        assertThat(entity.externalId()).isEqualTo("018f3b3a-0000-7000-8000-000000000000");
    }
}
