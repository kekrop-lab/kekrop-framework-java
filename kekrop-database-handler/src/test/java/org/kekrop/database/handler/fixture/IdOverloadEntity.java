package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity declaring an OVERLOAD of {@code id} — {@code id(int)}, a non-empty
 * parameter list — while leaving the no-arg {@code id} itself undeclared. Adversarial coverage:
 * same name+parameter-list matching concern as {@link SaveOverloadEntity}, applied to
 * {@code id} instead of {@code save} — the no-arg {@code id} must still be handler-generated and
 * must still read the {@code kekropId} backing field, and the hand-written overload must survive
 * byte-for-byte.
 */
@Table
public class IdOverloadEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String name;

    public Long id(int variant) {
        return -2L - variant;
    }
}
