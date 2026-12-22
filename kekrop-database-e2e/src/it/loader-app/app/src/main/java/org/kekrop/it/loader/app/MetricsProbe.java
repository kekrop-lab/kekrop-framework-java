package org.kekrop.it.loader.app;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A minimal, real {@code @Table} entity — the only entity in this
 * sandbox's {@code loader-app/app} module, woven by the real {@code kekrop-maven-plugin}/{@code
 * kekrop-database-handler} codegen at build time (mirroring {@code sample-app}'s own {@code Product}),
 * so {@code MetricsEndpointIT} can drive genuine insert/update/select/delete calls through {@link
 * org.kekrop.database.core.crud.CrudExecutor} and observe the {@code db.client.operations} timing each
 * one records, over {@code /metrics}. Its default table name (naming) is {@code metrics_probe}.
 *
 * <p>Deliberately declares NO {@code id}/{@code save}/{@code delete} override, same convention as
 * {@code Product} — every {@link KekropEntity} contract method here is the real generated body.
 */
@Table
public class MetricsProbe implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 100, notNull = true)
    private String label;

    /** The no-arg constructor {@code kekropFromRow} instantiates through when hydrating a row. */
    public MetricsProbe() {
    }

    public MetricsProbe(@NotNull String label) {
        this.label = label;
    }

    public @Nullable String getLabel() {
        return label;
    }

    public void setLabel(@Nullable String label) {
        this.label = label;
    }
}
