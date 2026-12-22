package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity carrying a Unicode-letter Java field name (a valid Java identifier per
 * JLS 3.8 — a Unicode letter is a legal identifier character anywhere in an identifier, not just ASCII
 * ones) — used by the adversarial suite to prove the snake_case derivation and every downstream
 * generated member (the {@code kekropFromRow} column-name string literal, the {@code
 * kekropAttributeValue} dispatch arm) round-trip a non-ASCII identifier without corruption, mangling or
 * truncation.
 */
@Table
public class UnicodeFieldEntity implements KekropEntity {

    // NonAsciiCharacters is deliberate here, not noise: the Unicode letter IS the case under test —
    // the
    // snake_case derivation's round-trip of a non-ASCII Java identifier.
    @SuppressWarnings({"unused", "NonAsciiCharacters"})
    @Attribute(type = ColumnType.STRING)
    private String naïveUserName;
}
