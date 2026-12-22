package org.kekrop.database.handler.fixture;

import org.kekrop.database.TableSuperclass;

/**
 * validation 1: a {@link TableSuperclass @TableSuperclass} donor whose IMMEDIATE
 * superclass is itself {@link org.kekrop.database.Table @Table}-annotated ({@link
 * TableSuperclassEntity}) — the ban {@code TableSuperclassHandler.validateImmediateSuperclassIsNotTable}
 * must fire, addressed by this donor's class name and the offending {@code @Table} ancestor's.
 */
@TableSuperclass
public class DonorExtendingTableEntity extends TableSuperclassEntity {}
