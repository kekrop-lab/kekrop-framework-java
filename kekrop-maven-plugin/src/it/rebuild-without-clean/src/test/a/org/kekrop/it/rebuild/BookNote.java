package org.kekrop.it.rebuild;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Variant 'a' of the rebuild-without-clean test-source entity (woven by {@code generate-test}): the length
 * of {@code text} is 200. Variant 'b' differs only in this number.
 */
@Table
public class BookNote implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 200, notNull = true)
    private String text;

    public BookNote() {
    }

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text;
    }
}
