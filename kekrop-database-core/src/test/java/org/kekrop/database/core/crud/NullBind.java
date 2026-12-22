package org.kekrop.database.core.crud;

/**
 * A typed SQL {@code NULL} captured by {@link FakePreparedStatement#create} when the code under test
 * calls {@code setNull(index, sqlType)} — stored in {@link Script#executedBinds} instead of a bare Java
 * {@code null}, so a test can assert exactly which {@code java.sql.Types} code the production code chose
 * ("NULL of Types.X"), not merely that some null was bound.
 */
record NullBind(int sqlType) {}
