package org.kekrop.it.sample;

import java.util.Set;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.BeforeUpdate;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;
import org.kekrop.database.core.KekropEntities;

/**
 * The e2e slice's standing oracle for the built-in external id — the
 * framework-stamped counterpart of {@link StampedAuditedItem}'s own row-timestamp fixture. Declares
 * {@code @Table(externalId = true)} and neither a Java field, an {@code @Attribute}, nor a hook of its
 * own that stamps the column: {@code external_id} is entirely framework-owned, generated once at INSERT
 * by the handler/{@code CrudExecutor} write path — never by application code.
 *
 * <p>Also declares its own {@code @BeforeUpdate} hook, mirroring {@link StampedAuditedItem}'s own
 * instrumentation pattern, to prove the diff {@link KekropEntities#changedAttributes} reports never
 * includes {@code external_id} — the hook runs before the framework touches the column, and the column
 * never changes after INSERT in any case.
 */
@Table(externalId = true)
public class ExternalIdEntity implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 100, notNull = true)
    private String label;

    @SuppressWarnings("unused")
    private @Nullable Set<String> lastChangedAttributes;

    /**
     * The no-arg constructor {@code kekropFromRow} instantiates through when hydrating a
     * row read back from the database.
     */
    public ExternalIdEntity() {
    }

    public ExternalIdEntity(@NotNull String label) {
        this.label = label;
    }

    @BeforeUpdate
    private void onBeforeUpdate(@Nullable ExternalIdEntity old) {
        lastChangedAttributes = old == null ? null : KekropEntities.changedAttributes(old, this);
    }

    public @Nullable String getLabel() {
        return label;
    }

    public void setLabel(@Nullable String label) {
        this.label = label;
    }

    public @Nullable Set<String> lastChangedAttributes() {
        return lastChangedAttributes;
    }
}
