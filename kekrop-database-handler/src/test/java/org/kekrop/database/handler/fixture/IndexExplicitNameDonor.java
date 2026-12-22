package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * Fixture: a {@link TableSuperclass @TableSuperclass} donor whose
 * field's Java name ({@code rawFieldName}, default-deriving to {@code "raw_field_name"}) is DELIBERATELY
 * different from its explicit {@link Attribute#name} override ({@code "explicit_col"}) — the case round
 * 1's fixtures never exercised: every donor column indexed so far had a Java name identical to its
 * {@code @Attribute.name}, so the existence check's resolution path (via {@code attributeLogicalName})
 * was never actually distinguished from a hypothetical "index by Java field name" bug. {@link
 * IndexExplicitNameEntity} indexes the override; {@link IndexJavaFieldNameNotOverrideEntity} indexes the
 * (wrong) default-derived name instead, to prove the override — not the Java name — is what resolves.
 */
@TableSuperclass
public class IndexExplicitNameDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING, name = "explicit_col")
    private String rawFieldName;
}
