package org.kekrop.it.sample;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.KekropTableController;
import org.kekrop.database.core.KekropDatabase;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * assertion 3: CRUD {@code save} / get-by-id / {@code delete} / {@code count} round-trip
 * through the generated {@link Product} overrides and the core {@link KekropTableController} lookup
 * surface ({@code DATABASE-FEATURE-1}).
 */
@ExtendWith(SchemaResetExtension.class)
class CrudOperationsIT {

    @Test
    void saveGetByIdUpdateDeleteAndCountRoundTrip() {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<Product> table = db.table(Product.class);
            assertThat(table.count()).isZero();

            // Create.
            Product product = new Product("Widget", new BigDecimal("19.99"), 3, true);
            product.save();
            Long id = product.id();
            assertThat(id).isNotNull();
            assertThat(table.count()).isEqualTo(1L);

            // Read by id.
            Product loaded = table.get(id).orElseThrow();
            assertThat(loaded.getName()).isEqualTo("Widget");
            assertThat(loaded.getPrice()).isEqualByComparingTo("19.99");
            assertThat(loaded.getQuantity()).isEqualTo(3);
            assertThat(loaded.getActive()).isTrue();

            // Update (save on an entity whose id is already non-null - the UPDATE branch).
            loaded.setQuantity(5);
            loaded.setActive(false);
            loaded.save();
            Product reloaded = table.get(id).orElseThrow();
            assertThat(reloaded.getQuantity()).isEqualTo(5);
            assertThat(reloaded.getActive()).isFalse();
            assertThat(table.count()).isEqualTo(1L);

            // Delete.
            reloaded.delete();
            assertThat(table.get(id)).isEmpty();
            assertThat(table.count()).isZero();

            // "Not found" is a normal outcome, never an exception.
            assertThat(table.get(id)).isEmpty();
        }
    }
}
