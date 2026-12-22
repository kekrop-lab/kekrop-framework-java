package org.kekrop.database.it;

import java.sql.ResultSet;
import java.sql.SQLException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.JdbcValues;

/**
 * The hand-written {@link EntityAccess} for {@link ColumnTypeRoundTripEntity}, standing in for a
 * handler-generated implementation exactly like {@code TestEntityAccess} does for {@code kekrop-database-
 * core}'s own {@code CrudExecutorTest}. Column-name-addressed on both directions, reading back through
 * {@link JdbcValues} — the same driver-native-shape conversion a generated {@code kekropFromRow} would
 * call.
 */
final class ColumnTypeRoundTripEntityAccess implements EntityAccess<ColumnTypeRoundTripEntity> {

    @Override
    public @Nullable Object attributeValue(
            @NotNull ColumnTypeRoundTripEntity entity, @NotNull String attributeName) {
        return switch (attributeName) {
            case "str_val" -> entity.strVal();
            case "text_val" -> entity.textVal();
            case "int_val" -> entity.intVal();
            case "long_val" -> entity.longVal();
            case "bool_val" -> entity.boolVal();
            case "decimal_val" -> entity.decimalVal();
            case "timestamp_val" -> entity.timestampVal();
            case "date_val" -> entity.dateVal();
            case "enum_val" -> entity.enumVal();
            case "jsonb_val" -> entity.jsonbVal();
            case "uuid_val" -> entity.uuidVal();
            case "bytes_val" -> entity.bytesVal();
            default ->
                    throw new IllegalStateException(
                            "ColumnTypeRoundTripEntityAccess has no mapping for attribute '"
                                    + attributeName
                                    + "'");
        };
    }

    @Override
    public void writeId(@NotNull ColumnTypeRoundTripEntity entity, long id) {
        entity.setId(id);
    }

    // EntityAccess grew versionValue/writeVersion under for the implicit "version" column
    // — this hand-written table (TABLE in ColumnTypeWriteRoundTripIT) carries no such attribute,
    // so CrudExecutor.hasVersionColumn(meta) is false and neither accessor is ever reached on this
    // path;
    // same "not exercised" stub shape as TestEntityAccess (kekrop-database-core, CrudExecutorTest).
    @Override
    public @Nullable Long versionValue(@NotNull ColumnTypeRoundTripEntity entity) {
        throw new UnsupportedOperationException("not exercised: this table has no version column");
    }

    @Override
    public void writeVersion(@NotNull ColumnTypeRoundTripEntity entity, long version) {
        throw new UnsupportedOperationException("not exercised: this table has no version column");
    }

    @Override
    public @NotNull ColumnTypeRoundTripEntity fromRow(@NotNull ResultSet row) throws SQLException {
        ColumnTypeRoundTripEntity entity = new ColumnTypeRoundTripEntity();
        entity.setId(row.getLong("id"));
        entity.setStrVal(JdbcValues.string(row, "str_val"));
        entity.setTextVal(JdbcValues.string(row, "text_val"));
        entity.setIntVal(JdbcValues.integer(row, "int_val"));
        entity.setLongVal(JdbcValues.longValue(row, "long_val"));
        entity.setBoolVal(JdbcValues.booleanValue(row, "bool_val"));
        entity.setDecimalVal(JdbcValues.decimal(row, "decimal_val"));
        entity.setTimestampVal(JdbcValues.instant(row, "timestamp_val"));
        entity.setDateVal(JdbcValues.date(row, "date_val"));
        entity.setEnumVal(
                JdbcValues.enumValue(
                        row, "enum_val", ColumnTypeRoundTripEntity.SampleEnumVal.class));
        entity.setJsonbVal(JdbcValues.string(row, "jsonb_val"));
        entity.setUuidVal(JdbcValues.uuid(row, "uuid_val"));
        entity.setBytesVal(JdbcValues.bytes(row, "bytes_val"));
        return entity;
    }
}
