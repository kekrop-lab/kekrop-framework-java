package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A minimal, fully valid {@link Table @Table} entity used ONLY as the SUPERCLASS half of the
 * ban fixture pair ({@link TableExtendingTableEntity}) — it
 * is never asserted against directly. Deliberately carries no {@code @Attribute} fields, matching the
 * {@code NoAttributesEntity} degenerate-but-legal shape.
 */
@Table
public class TableSuperclassEntity implements KekropEntity {}
