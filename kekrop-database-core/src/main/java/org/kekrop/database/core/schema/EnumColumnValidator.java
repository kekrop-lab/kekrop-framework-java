package org.kekrop.database.core.schema;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;

/**
 * The startup enum-value validation scan, called from {@code
 * KekropDatabase.reconcileSchema} on the same connection {@link SchemaReconciler} already borrowed, right
 * after reconciliation and before this database is registered — a failure here aborts {@code open(...)}
 * itself, exactly like a reconciliation failure.
 *
 * <p>Why the scan exists: {@code DATABASE-CORE-ENUMCHECK-3}.
 *
 * <p>Scope and query: {@code DATABASE-CORE-ENUMCHECK-1}.
 *
 * <p>No opt-out flag: {@code DATABASE-CORE-ENUMCHECK-4}.
 *
 * <p>Not instantiable — every member is static.
 */
public final class EnumColumnValidator {

    private EnumColumnValidator() {}

    /**
     * Validates every enum column of every entity currently registered in {@link EntityRegistry#all()}.
     *
     * @param connection the connection to run the validation queries on — borrowed and released by the
     *                   caller, never {@code null}
     * @param config     the open database's configuration, supplying the table-name prefix, never
     *                   {@code null}
     * @throws NullPointerException    if {@code connection} or {@code config} is {@code null}
     * @throws KekropDatabaseException if a stored value matches none of its column's enum's declared
     *                                 constants, or if a validation query itself fails
     */
    public static void validate(
            @NotNull Connection connection, @NotNull KekropDatabaseConfig config) {
        validate(connection, config, EntityRegistry.all());
    }

    /**
     * Package-private test seam: validates against an explicit table list instead of {@link
     * EntityRegistry#all()}, so the per-column matrix is exercisable directly, without touching the
     * static registry (precedent: {@link SchemaReconciler}'s package-private {@code desiredTables}
     * overload).
     */
    static void validate(
            @NotNull Connection connection,
            @NotNull KekropDatabaseConfig config,
            @NotNull List<@NotNull TableMeta> desiredTables) {
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(desiredTables, "desiredTables");

        String prefix = config.tableNamePrefix();
        for (TableMeta table : desiredTables) {
            String physicalName = prefix + table.name();
            for (AttributeMeta attribute : table.attributes()) {
                if (attribute.type() == ColumnType.ENUM) {
                    validateColumn(connection, physicalName, attribute);
                }
            }
        }
    }

    private static void validateColumn(
            @NotNull Connection connection,
            @NotNull String physicalName,
            @NotNull AttributeMeta attribute) {
        Class<? extends Enum<?>> enumClass = requireEnumClass(physicalName, attribute);
        String column = attribute.name();
        String sql =
                "SELECT DISTINCT "
                        + column
                        + " FROM "
                        + physicalName
                        + " WHERE "
                        + column
                        + " IS NOT NULL";

        List<String> offending = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(sql)) {
            while (rows.next()) {
                String stored = rows.getString(1);
                if (!isKnownConstant(enumClass, stored)) {
                    offending.add(stored);
                }
            }
        } catch (SQLException e) {
            throw new KekropDatabaseException(
                    "Enum startup validation query failed for table '"
                            + physicalName
                            + "', column '"
                            + column
                            + "' (enum "
                            + enumClass.getName()
                            + ").",
                    e);
        }

        if (!offending.isEmpty()) {
            throw new KekropDatabaseException(
                    "Table '"
                            + physicalName
                            + "', column '"
                            + column
                            + "' holds "
                            + offending.size()
                            + " stored value(s) matching no known constant of "
                            + enumClass.getName()
                            + ": "
                            + offending
                            + ". Known constants: "
                            + Arrays.toString(enumClass.getEnumConstants())
                            + ".");
        }
    }

    private static boolean isKnownConstant(
            @NotNull Class<? extends Enum<?>> enumClass, @NotNull String stored) {
        for (Enum<?> constant : enumClass.getEnumConstants()) {
            if (constant.name().equals(stored)) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@link AttributeMeta#enumClass()} is read into a local and null-checked explicitly, rather than
     * dereferenced straight off the {@code @Nullable}-annotated accessor: every caller here pre-filters
     * on {@link ColumnType#ENUM}, which the generated registrar always pairs with a non-{@code null}
     * {@code enumClass}, but that invariant is not visible to static analysis across the filter/call
     * boundary.
     */
    private static @NotNull Class<? extends Enum<?>> requireEnumClass(
            @NotNull String physicalName, @NotNull AttributeMeta attribute) {
        Class<? extends Enum<?>> enumClass = attribute.enumClass();
        if (enumClass == null) {
            throw new KekropDatabaseException(
                    "AttributeMeta '"
                            + attribute.name()
                            + "' on table '"
                            + physicalName
                            + "' declares "
                            + "ColumnType.ENUM but carries no enumClass() — this violates the generated "
                            + "registrar's own contract.");
        }
        return enumClass;
    }
}
