package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity hand-writing ONLY {@code save} ({@code id}/{@code delete} left
 * undeclared, therefore handler-generated), whose hand-written {@code save} body calls the entity's
 * OWN {@code id}. Adversarial coverage: proof that the generated {@code id}
 * override — added to the SAME class via the SAME {@code Context.editClass} builder call as this
 * hand-written {@code save}'s untouched (opaque) body — is genuinely visible to, and correctly
 * resolved, that pre-existing body: the {@code invokeinterface}/{@code invokevirtual} instruction
 * {@code javac} compiled against {@code KekropEntity.id}'s default method resolves, at runtime, to the
 * freshly generated concrete override on this very class, per ordinary JVM virtual-dispatch rules — the
 * handler never rewrites this method's own body (method-body opacity, {@code AGENTS.md} Architecture of
 * Record).
 */
@Table
public class HandWrittenSaveCallsGeneratedIdEntity implements KekropEntity {

    public static Long observedId;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String name;

    @Override
    public void save() {
        observedId = id();
    }
}
