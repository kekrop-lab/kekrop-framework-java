package org.kekrop.it.sample;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.KekropCondition;
import org.kekrop.paging.KekropPage;
import org.kekrop.database.KekropQuery;
import org.kekrop.database.KekropTableController;
import org.kekrop.database.core.KekropDatabase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.kekrop.database.KekropCondition.all;
import static org.kekrop.database.KekropCondition.and;
import static org.kekrop.database.KekropCondition.field;
import static org.kekrop.database.KekropCondition.none;
import static org.kekrop.database.KekropCondition.or;

/**
 * (paging/visibility slice family): the end-to-end oracle for
 * {@link KekropQuery#fetchPage}, {@link KekropCondition#all}/{@link KekropCondition#none} composed
 * with {@code and}/{@code or}, an empty {@code in(...)}, and an {@code in(...)} list far beyond the old
 * per-value bind-parameter cap — all against a real PostgreSQL (see {@code
 * DATABASE-E2E-SAMPLE-1} to {@code DATABASE-E2E-SAMPLE-5} for the scenario list this class
 * implements). Reuses {@link Product}, the same sample entity {@link
 * CrudOperationsIT} already exercises for plain CRUD, rather than adding a second fixture entity — none
 * of the five scenarios below needs a shape {@link Product} does not already have.
 */
@ExtendWith(SchemaResetExtension.class)
class PagingAndConditionsIT {

    // Pins DATABASE-E2E-SAMPLE-1
    @Test
    void fetchPageReturnsRightRowsAndTotalIncludingEmptyTableAndPastTheEndPages() {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<Product> table = db.table(Product.class);

            // An empty table: fetchPage returns an empty page with countTotal 0, not an error.
            KekropPage<Product> emptyPage = table.fetchPage(0, 2);
            assertThat(emptyPage.items()).isEmpty();
            assertThat(emptyPage.countTotal()).isZero();

            // Five rows, default sort (id ASC) - insertion order is id order here.
            for (int i = 0; i < 5; i++) {
                new Product("P" + i, new BigDecimal("1.00"), i, true).save();
            }

            // First full page.
            KekropPage<Product> page0 = table.fetchPage(0, 2);
            assertThat(names(page0)).containsExactly("P0", "P1");
            assertThat(page0.countTotal()).isEqualTo(5L);

            // Second full page.
            KekropPage<Product> page1 = table.fetchPage(1, 2);
            assertThat(names(page1)).containsExactly("P2", "P3");
            assertThat(page1.countTotal()).isEqualTo(5L);

            // The last, partial page.
            KekropPage<Product> page2 = table.fetchPage(2, 2);
            assertThat(names(page2)).containsExactly("P4");
            assertThat(page2.countTotal()).isEqualTo(5L);

            // Past the end: no rows for the window function to attach a total to, so the implementation
            // falls back to a plain COUNT(*) - still the correct, non-zero total (KekropQuery#fetchPage's
            // own Javadoc).
            KekropPage<Product> page3 = table.fetchPage(3, 2);
            assertThat(page3.items()).isEmpty();
            assertThat(page3.countTotal()).isEqualTo(5L);
        }
    }

    // Pins DATABASE-E2E-SAMPLE-2
    @Test
    void pageMapKeepsCountTotalWhileReshapingItems() {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<Product> table = db.table(Product.class);
            for (int i = 0; i < 3; i++) {
                new Product("P" + i, new BigDecimal("1.00"), i, true).save();
            }

            KekropPage<Product> page = table.fetchPage(0, 2);
            KekropPage<String> mapped = page.map(Product::getName);

            assertThat(mapped.items()).containsExactly("P0", "P1");
            assertThat(mapped.countTotal()).isEqualTo(page.countTotal()).isEqualTo(3L);
        }
    }

    // Pins DATABASE-E2E-SAMPLE-3
    @Test
    void andAndOrComposeWithAllAndNoneAsSpecified() {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<Product> table = db.table(Product.class);
            new Product("Active1", new BigDecimal("1.00"), 1, true).save();
            new Product("Inactive", new BigDecimal("1.00"), 2, false).save();
            new Product("Active2", new BigDecimal("1.00"), 3, true).save();

            KekropCondition filter = field("active").eq(true);
            List<String> filterAlone = names(table.sortedBy("id").where(filter).fetch());
            assertThat(filterAlone).containsExactly("Active1", "Active2");

            // and(filter, all()) == filter: all() is a neutral operand, never narrowing the result.
            List<String> andWithAll = names(table.sortedBy("id").where(and(filter, all())).fetch());
            assertThat(andWithAll).isEqualTo(filterAlone);

            // and(filter, none()) matches nothing: none() makes the whole conjunction unsatisfiable.
            List<Product> andWithNone = table.sortedBy("id").where(and(filter, none())).fetch();
            assertThat(andWithNone).isEmpty();

            // or(filter, none()) == filter: none() is a neutral operand for a disjunction.
            List<String> orWithNone = names(table.sortedBy("id").where(or(filter, none())).fetch());
            assertThat(orWithNone).isEqualTo(filterAlone);
        }
    }

    // Pins DATABASE-E2E-SAMPLE-4
    @Test
    void inWithAnEmptyListMatchesNoRow() {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<Product> table = db.table(Product.class);
            new Product("Widget", new BigDecimal("1.00"), 1, true).save();

            List<Product> matches = table.where(field("name").in(List.of())).fetch();
            assertThat(matches).isEmpty();
        }
    }

    // Pins DATABASE-E2E-SAMPLE-5
    @Test
    void inWithAListFarBeyondTheOldBindParameterCapSucceedsAndReturnsExactMatches() {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<Product> table = db.table(Product.class);

            Product p1 = new Product("Alpha", new BigDecimal("1.00"), 1, true);
            p1.save();
            Product p2 = new Product("Beta", new BigDecimal("1.00"), 2, true);
            p2.save();
            Product p3 = new Product("Gamma", new BigDecimal("1.00"), 3, true);
            p3.save();

            // 70 000 ids - past the old per-value JDBC bind-parameter cap (a Postgres wire-protocol
            // message field is a signed 16-bit count, 32 767 max) - only three of which are real.
            List<Object> ids = new ArrayList<>(70_000);
            ids.add(p1.id());
            ids.add(p2.id());
            ids.add(p3.id());
            for (long fakeId = 1_000_000L; ids.size() < 70_000; fakeId++) {
                ids.add(fakeId);
            }

            List<Product> matches = table.sortedBy("id").where(field("id").in(ids)).fetch();
            assertThat(names(matches)).containsExactly("Alpha", "Beta", "Gamma");
        }
    }

    private static @NotNull List<@NotNull String> names(@NotNull KekropPage<Product> page) {
        return names(page.items());
    }

    private static @NotNull List<@NotNull String> names(@NotNull List<Product> products) {
        List<String> result = new ArrayList<>(products.size());
        for (Product product : products) {
            result.add(product.getName());
        }
        return result;
    }
}
