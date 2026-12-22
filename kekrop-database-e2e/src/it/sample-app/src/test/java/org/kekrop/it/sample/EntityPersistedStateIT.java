package org.kekrop.it.sample;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.core.KekropDatabase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * (acceptance, point 2): names {@link org.kekrop.database.KekropEntity#isPersisted}
 * and {@link org.kekrop.database.KekropEntity#requireId} as a contract against a handler-processed
 * {@code @Table} entity ({@link Product}) and a real PostgreSQL — the half {@link
 * GeneratedContractOverridesIT} does not cover, since these two methods are {@code default} methods on
 * {@link org.kekrop.database.KekropEntity} itself (derived from {@link Product#id}, task), not
 * generated overrides. Running them here, rather than as a unit test against a hand-written stub, is
 * what lets assertion 2 below observe the real generated {@code save}'s effect on {@code id} — a
 * hand-written stub can only assert what its own hand-written {@code save} happens to do.
 */
@ExtendWith(SchemaResetExtension.class)
class EntityPersistedStateIT {

    @Test
    void isPersistedIsFalseOnAFreshlyConstructedNeverSavedEntity() {
        Product product = new Product("Widget", new BigDecimal("19.99"), 3, true);

        assertThat(product.isPersisted()).isFalse();
    }

    @Test
    void isPersistedIsTrueImmediatelyAfterSaveReturnsWithNoReRead() {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            Product product = new Product("Widget", new BigDecimal("19.99"), 3, true);

            product.save();

            // Asserted on the SAME in-memory instance save() was called on - not on a re-read through
            // KekropTableController - because the claim under test is that save() itself populates
            // id() (and therefore isPersisted()) before it returns.
            assertThat(product.isPersisted()).isTrue();
        }
    }

    @Test
    void requireIdThrowsIllegalStateExceptionBeforeSave() {
        Product product = new Product("Widget", new BigDecimal("19.99"), 3, true);

        assertThatThrownBy(product::requireId)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(Product.class.getName());
    }

    @Test
    void requireIdAfterSaveReturnsTheSameValueAsIdUnboxed() {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            Product product = new Product("Widget", new BigDecimal("19.99"), 3, true);

            product.save();

            assertThat(product.requireId()).isEqualTo(product.id());
        }
    }

    /**
     * Observed behaviour, not a preference: {@code delete()} (see {@code CrudExecutor.delete()}) issues
     * the {@code DELETE} statement and nothing else - it never clears the in-memory {@code id} field,
     * which is populated once, by the generated {@code save()} override, and otherwise never reset by
     * any generated or hand-written code. {@link org.kekrop.database.KekropEntity#isPersisted()} is
     * derived from {@link Product#id()} alone, so it stays {@code true} on this same instance after
     * {@code delete()} even though the row is gone - "persisted" here means "carries an id", not "has a
     * live row". This matches {@link GeneratedContractOverridesIT}, which already reads back
     * {@code product.id()} after {@code delete()} to look the (now-deleted) row up by it.
     */
    @Test
    void isPersistedStaysTrueAfterDeleteBecauseDeleteNeverClearsTheInMemoryId() {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            Product product = new Product("Widget", new BigDecimal("19.99"), 3, true);
            product.save();

            product.delete();

            assertThat(product.id()).isNotNull();
            assertThat(product.isPersisted()).isTrue();
        }
    }
}
