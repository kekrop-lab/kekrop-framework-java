package org.kekrop.it.sample;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.raw.KekropRow;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * assertion 4: the raw lane's {@code queryAs} works with the handler-generated row mapper
 * ({@code DATABASE-CORE-RAW-1}) - caller-written SQL, entity-typed
 * results, materialized through the exact same {@code EntityAccess.fromRow} the generated select-by-id
 * path uses. The plain {@code query} lane (untyped {@link KekropRow} results) is exercised alongside it,
 * since both share the same {@code TransactionContext} execution point.
 */
@ExtendWith(SchemaResetExtension.class)
class RawLaneQueryAsIT {

    @Test
    void queryAsMaterializesEntitiesFromCallerWrittenSql() {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            Product widget = new Product("Widget", new BigDecimal("9.99"), 1, true);
            widget.save();
            Product gadget = new Product("Gadget", new BigDecimal("29.99"), 2, false);
            gadget.save();

            String physicalTableName = SampleDatabaseConfigs.productPhysicalTableName();

            // queryAs(): caller-written SQL, entity-typed results via the generated mapper. The full
            // entity row (SELECT *) is required - queryAs() reuses the same EntityAccess.fromRow the
            // generated select-by-id path uses.
            List<Product> activeProducts = db.queryAs(Product.class,
                    "SELECT * FROM " + physicalTableName + " WHERE active = ?", true);

            assertThat(activeProducts).hasSize(1);
            assertThat(activeProducts.get(0).getName()).isEqualTo("Widget");
            assertThat(activeProducts.get(0).id()).isEqualTo(widget.id());

            // query(): the untyped raw-lane sibling, same connection/transaction plumbing.
            List<KekropRow> countRows = db.query("SELECT count(*) AS total FROM " + physicalTableName);
            assertThat(countRows).hasSize(1);
            assertThat(countRows.get(0).getLong("total")).isEqualTo(2L);
        }
    }
}
