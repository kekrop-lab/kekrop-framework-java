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
 * The e2e slice's standing oracle for built-in row timestamps — the
 * framework-stamped counterpart of {@link AuditedItem}'s own hand-written hooks. Declares
 * {@code @Table(createdAt = true, updatedAt = true)} and neither a Java field, an {@code @Attribute},
 * nor a hook of its own that stamps either column: both are entirely framework-owned, generated and
 * populated by the handler/{@code CrudExecutor} write path — never by application code.
 *
 * <p>Also declares its own {@code @BeforeUpdate} hook — unrelated to the timestamp columns, exercising
 * the ordinary {@link KekropEntities#changedAttributes(KekropEntity, KekropEntity)} instrumentation
 * pattern {@link AuditedItem} already uses — to prove the diff it reports never includes {@code
 * created_at}/{@code updated_at}: the hook runs BEFORE the framework stamps either column (own invocation-order contract), so the snapshot it compares against never carries the fresh stamp
 * either.
 */
@Table(createdAt = true, updatedAt = true)
public class StampedAuditedItem implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 100, notNull = true)
    private String name;

    @SuppressWarnings("unused")
    private @Nullable Set<String> lastChangedAttributes;

    /**
     * The no-arg constructor {@code kekropFromRow} instantiates through when hydrating a
     * row read back from the database.
     */
    public StampedAuditedItem() {
    }

    public StampedAuditedItem(@NotNull String name) {
        this.name = name;
    }

    @BeforeUpdate
    private void onBeforeUpdate(@Nullable StampedAuditedItem old) {
        lastChangedAttributes = old == null ? null : KekropEntities.changedAttributes(old, this);
    }

    public @Nullable String getName() {
        return name;
    }

    public void setName(@Nullable String name) {
        this.name = name;
    }

    public @Nullable Set<String> lastChangedAttributes() {
        return lastChangedAttributes;
    }
}
