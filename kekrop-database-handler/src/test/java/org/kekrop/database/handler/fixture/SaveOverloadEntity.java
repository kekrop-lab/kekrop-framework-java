package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity declaring an OVERLOAD of {@code save} — {@code save(String)}, a
 * non-empty parameter list — while leaving the no-arg {@code save} itself undeclared. Adversarial
 * coverage: the per-method skip matches by name AND parameter list ({@code
 * KekropClass.getMethod(name, emptyParameterList)}), so a same-named overload with a different
 * parameter list must NOT be mistaken for "the entity already declares save" — the no-arg {@code
 * save} must still be handler-generated, and the hand-written overload must survive byte-for-byte
 * (method-body opacity).
 */
@Table
public class SaveOverloadEntity implements KekropEntity {

    public static int overloadCalls = 0;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String name;

    public void save(String reason) {
        overloadCalls++;
    }
}
