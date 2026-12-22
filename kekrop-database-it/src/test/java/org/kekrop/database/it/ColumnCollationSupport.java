package org.kekrop.database.it;

import java.lang.reflect.Field;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityRegistry;

/**
 * Helper of the column-collation suites: builds a hand-written {@link AttributeMeta} that carries a
 * declared collation ({@code null}: none), reads the collation back, and reads the live catalog.
 */
public final class ColumnCollationSupport {

    private ColumnCollationSupport() {}

    /** A {@code STRING(length)} column, nullable, carrying {@code collation} ({@code null}: none declared). */
    public static @NotNull AttributeMeta stringColumn(
            @NotNull String name, int length, @Nullable String collation) {
        return new AttributeMeta(
                name, ColumnType.STRING, length, -1, -1, false, null, null, collation);
    }

    /** The collation {@code attribute} carries ({@code null}: none). */
    public static @Nullable String collationOf(@NotNull AttributeMeta attribute) {
        return attribute.collation();
    }

    /**
     * The collation name the live column {@code column} of {@code table} actually has, as {@code
     * pg_collation} names it ({@code default} for the database default).
     */
    public static @NotNull String actualColumnCollation(
            @NotNull Connection connection, @NotNull String table, @NotNull String column)
            throws SQLException {
        return scalar(
                connection,
                "SELECT c.collname FROM pg_attribute a JOIN pg_collation c ON c.oid = a.attcollation "
                        + "WHERE a.attrelid = ?::regclass AND a.attname = ?",
                table,
                column);
    }

    /** The collation name of the first key column of the index {@code index}, as {@code pg_collation} names it. */
    public static @NotNull String actualIndexCollation(
            @NotNull Connection connection, @NotNull String index) throws SQLException {
        return scalar(
                connection,
                "SELECT c.collname FROM pg_index ix JOIN pg_collation c ON c.oid = ix.indcollation[0] "
                        + "WHERE ix.indexrelid = ?::regclass",
                index,
                null);
    }

    /**
     * Removes {@code entityClass} from the process-wide {@link EntityRegistry}, which has no public reset.
     * A suite that registers an entity no other suite may meet (an unknown collation, a collation that
     * exists only for the suite) calls this when it is done, so it leaves a valid registry behind.
     */
    public static void unregister(@NotNull Class<? extends KekropEntity> entityClass) {
        try {
            Field field = EntityRegistry.class.getDeclaredField("REGISTRY");
            field.setAccessible(true);
            ((Map<?, ?>) field.get(null)).remove(entityClass);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("EntityRegistry's registry is not reachable", e);
        }
    }

    private static @NotNull String scalar(
            @NotNull Connection connection,
            @NotNull String sql,
            @NotNull String first,
            @Nullable String second)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, first);
            if (second != null) {
                statement.setString(2, second);
            }
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    throw new AssertionError("the catalog has no row for " + first + " " + second);
                }
                return rs.getString(1);
            }
        }
    }
}
