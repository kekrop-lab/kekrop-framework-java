package org.kekrop.database.core.changelog;

import java.time.Instant;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * One history-table row already recorded — either for a {@link ChangeLogRelease#id()} (the whole release
 * fully applied) or a {@link ChangeLogEntry#id} (one entry individually applied), the two sharing one
 * id-space (see {@link ChangeLogRunner} for why), read back via
 * {@link org.kekrop.database.core.dialect.Dialect#appliedChangeLogEntries}.
 *
 * @param id        the applied release's or entry's own id
 * @param checksum  the checksum recorded at the time this id was applied — compared against the
 *                  same-id {@link ChangeLogRelease#checksum()}/{@link ChangeLogEntry#checksum} on
 *                  every later {@code open(...)}
 * @param appliedAt when this id was recorded — recorded for operational visibility only; {@link
 *                  ChangeLogRunner} never reads it back for a decision
 * @param baseline  whether this row was recorded by the empty-database baseline path: nothing was run,
 *                  the schema was built straight from the model, and every known release/entry in the
 *                  artifact's ancestry was recorded as already applied
 */
public record AppliedChangeLogEntry(
        @NotNull String id,
        @NotNull String checksum,
        @NotNull Instant appliedAt,
        boolean baseline) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code id}, {@code checksum} or {@code appliedAt} is {@code null}
     */
    public AppliedChangeLogEntry {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(checksum, "checksum");
        Objects.requireNonNull(appliedAt, "appliedAt");
    }
}
