package org.kekrop.it.sample;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.KekropTableController;
import org.kekrop.database.core.KekropDatabase;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * assertion 1: the handler-generated {@link org.kekrop.database.KekropEntity} contract
 * overrides work — a behavioral proof on {@link Product}, a class the user never hand-implemented
 * {@code id}/{@code save}/{@code delete} on. If {@code kekrop-database-handler} had not run over
 * {@code Product.class} at build time, every call below would instead hit {@code KekropEntity}'s own
 * diagnostic-throw default and fail with a "not processed by the kekrop build" {@code
 * KekropDatabaseException} — this suite is unreachable-green unless the real generated overrides ran.
 */
@ExtendWith(SchemaResetExtension.class)
class GeneratedContractOverridesIT {

    @Test
    void handlerGeneratedOverridesPersistAndDeleteAnEntityTheUserNeverImplemented() {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            Product product = new Product("Widget", new BigDecimal("19.99"), 3, true);

            // The generated id() override - not yet persisted.
            assertThat(product.id()).isNull();

            // The generated save() override - a real INSERT, not the KekropEntity default throw.
            product.save();
            assertThat(product.id()).isNotNull();

            KekropTableController<Product> table = db.table(Product.class);
            assertThat(table.get(product.id())).isPresent();

            // The generated delete() override - a real DELETE.
            product.delete();
            assertThat(table.get(product.id())).isEmpty();
        }
    }
}
