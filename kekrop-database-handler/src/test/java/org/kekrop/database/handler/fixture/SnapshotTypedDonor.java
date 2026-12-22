package org.kekrop.database.handler.fixture;

import java.time.Instant;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * Execution fixture: every prior snapshot-chain fixture in this suite
 * (own-authored review batch included) declares its {@code @Attribute} field(s) as {@code String} only —
 * the copy path ({@code target.field = this.field}) was never exercised on any other Java type. This
 * donor deliberately mixes copy semantics: a {@code notNull} boxed {@link Integer} (forbids a
 * primitive entity field outright — every {@code @Attribute} field is a wrapper/reference type, {@code
 * notNull} or not, mirroring the {@code kekrop-database-e2e} sample app's own {@code VersionedDonor
 * #archived} precedent), a nullable boxed {@link Long}, and a nullable {@link Instant} (a temporal
 * reference type).
 */
@TableSuperclass
public class SnapshotTypedDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.INT, notNull = true)
    private @NotNull Integer levelBoxed = 0;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.LONG)
    private @Nullable Long externalRef;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.TIMESTAMP)
    private @Nullable Instant syncedAt;
}
