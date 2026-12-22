package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Fixture: a {@link Table @Table} entity indexing {@link
 * IndexExplicitNameDonor}'s column by its EXPLICIT {@code @Attribute.name} override
 * ({@code "explicit_col"}) rather than the Java field name it decorates ({@code rawFieldName}) — the
 * positive counterpart of {@link IndexJavaFieldNameNotOverrideEntity}.
 */
@Table(indexes = {@Index(columns = "explicit_col")})
public class IndexExplicitNameEntity extends IndexExplicitNameDonor implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String label;
}
