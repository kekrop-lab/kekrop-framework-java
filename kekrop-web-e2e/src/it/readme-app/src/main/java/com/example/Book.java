package com.example;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

@Table                                            // a PostgreSQL table, created at startup
public class Book implements KekropEntity {
    @Attribute(type = ColumnType.STRING, length = 200, notNull = true)
    public String title;
}
