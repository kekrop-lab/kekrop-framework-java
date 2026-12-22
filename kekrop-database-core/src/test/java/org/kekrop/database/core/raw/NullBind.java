package org.kekrop.database.core.raw;

/**
 * A typed SQL {@code NULL} captured by {@link FakePreparedStatement#create} when the code under test
 * calls {@code setNull(index, sqlType)} — stored in {@link Script#executedBinds} instead of a bare Java
 * {@code null}, so a test can assert exactly which {@code java.sql.Types} code {@link RawExecutor} chose
 * (precedent: {@code org.kekrop.database.core.crud.NullBind}).
 */
record NullBind(int sqlType) {}
