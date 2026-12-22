package org.kekrop.it.sample;

import java.time.LocalDate;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * QA e2e fixture (real-database -trip): the TWO-LEVEL chain's {@code
 * @Table} entity — {@code GadgetEntity extends AuditDonor} directly, SHARING the {@link AuditDonor}
 * donor with {@link WidgetEntity}'s three-level chain (via {@link VersionedDonor}). Proves one donor,
 * woven exactly once by its own dispatch, correctly serves two unrelated entities with two entirely
 * independent tables (no shared table, no join, no discriminator — the design's column semantics).
 */
@Table
public class GadgetEntity extends AuditDonor implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 100, notNull = true)
    private String sku;

    @Attribute(type = ColumnType.DATE)
    private @Nullable LocalDate releaseDate;

    public GadgetEntity() {
    }

    public GadgetEntity(@NotNull String sku) {
        this.sku = sku;
    }

    public @Nullable String getSku() {
        return sku;
    }

    public @Nullable LocalDate getReleaseDate() {
        return releaseDate;
    }

    public void setReleaseDate(@Nullable LocalDate releaseDate) {
        this.releaseDate = releaseDate;
    }
}
