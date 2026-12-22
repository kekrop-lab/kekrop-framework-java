package org.kekrop.database.handler.fixture;

import org.kekrop.database.Table;

/**
 * The ban's violating shape: a {@code @Table} class
 * whose IMMEDIATE superclass ({@link TableSuperclassEntity}) is itself {@code @Table}-annotated. Never
 * declares {@code implements KekropEntity} itself — it satisfies that contract transitively through its
 * superclass, exactly like {@code TransitiveEntity}, so the check contributes no violation of its
 * own and the ban is the ONLY violation this fixture is expected to carry.
 */
@Table
public class TableExtendingTableEntity extends TableSuperclassEntity {}
