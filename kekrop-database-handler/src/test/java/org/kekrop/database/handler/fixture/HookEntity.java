package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.BeforeDelete;
import org.kekrop.database.BeforeInsert;
import org.kekrop.database.BeforeUpdate;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity declaring all three entity-lifecycle hooks —
 * used by the {@code TableHandler} hook engine-integration oracle to prove discovery, the generated
 * invocation glue and the generated typed snapshot copy against real, compiled bytecode.
 * <p>
 * Every hook is deliberately declared {@code private}: the hydration-member precedent already
 * proves same-class access from generated code works regardless of a member's own access level, and this
 * fixture proves the SAME holds for hook invocation — {@code TableHandler} generates the call site
 * <em>inside</em> the entity's own class, so no accessor is ever needed.
 * <p>
 * {@link #insertCount}/{@link #deleteCount}/{@link #lastOldName} are plain, unannotated instrumentation
 * fields — invisible to the framework (an unannotated field carries no column mapping) — read back via
 * reflection by the oracle to prove a hook actually ran, and with what argument.
 */
@Table
public class HookEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String name;

    @SuppressWarnings("unused")
    private int insertCount;

    @SuppressWarnings("unused")
    private int deleteCount;

    @SuppressWarnings("unused")
    private String lastOldName;

    @BeforeInsert
    private void onInsert() {
        insertCount++;
    }

    @BeforeDelete
    private void onDelete() {
        deleteCount++;
    }

    @BeforeUpdate
    private void onUpdate(HookEntity old) {
        lastOldName = old == null ? null : old.name;
    }
}
