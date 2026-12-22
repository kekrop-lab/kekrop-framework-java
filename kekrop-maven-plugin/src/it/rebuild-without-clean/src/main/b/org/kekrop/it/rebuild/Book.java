package org.kekrop.it.rebuild;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Variant 'b' of the rebuild-without-clean entity: the length of {@code title} is 250. Variant 'a' differs
 * only in this number, which changes the bytes of the entity's generated companion classes.
 */
@Table
public class Book implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 250, notNull = true)
    private String title;

    public Book() {
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }
}
