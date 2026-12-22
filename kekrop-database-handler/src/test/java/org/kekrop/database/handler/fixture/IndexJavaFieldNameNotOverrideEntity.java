package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Fixture: the NEGATIVE counterpart of {@link
 * IndexExplicitNameEntity} — indexes {@link IndexExplicitNameDonor}'s column by the default-derived name
 * of its Java field ({@code "raw_field_name"}) instead of the explicit {@code @Attribute.name} override
 * that actually resolves ({@code "explicit_col"}). Must still fail the build: the Java field name is
 * never itself a valid {@code @Index.columns} entry once an explicit override is present.
 */
@Table(indexes = {@Index(columns = "raw_field_name")})
public class IndexJavaFieldNameNotOverrideEntity extends IndexExplicitNameDonor
        implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String label;
}
