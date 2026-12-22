package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A fully valid {@link Table @Table} entity, used by the {@code TableHandler} engine-integration
 * oracle to prove the "zero violations" success path: {@code handle} requests a builder and generates
 * the mapping glue (hydration members, the {@code EntityAccess} shell, its registrar,
 * contract-method overrides) with no violation reported, so a real {@code KekropEngine} run over this
 * class must complete without throwing.
 * <p>
 * Deliberately carries no {@code references} attribute, so the engine-integration test needs no second
 * compiled neighbor class in its staged folder — the {@code references} contract is covered by the
 * hand-built-model unit tests in {@code TableHandlerTest} instead.
 */
@Table
public class ValidEntity implements KekropEntity {

    // Read only as compiled bytes by the annotation scanner during the @Table validation sweep;
    // never
    // referenced from Java (see class Javadoc) (precedent).
    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String name;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.INT)
    private Integer age;
}
