package org.kekrop.database.handler.fixture;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A fully valid {@link Table @Table} entity carrying one {@code @Attribute} field per Java-type
 * mapping under test: {@code name} (STRING/String), {@code age} (INT/Integer),
 * {@code score} (LONG/Long), {@code active} (BOOL/Boolean), {@code balance} (DECIMAL/BigDecimal), {@code
 * createdAt} (TIMESTAMP/Instant, deriving the snake_case column name {@code created_at}) and {@code
 * birthDate} (DATE/LocalDate, deriving {@code birth_date}) — used by the {@code TableHandler}
 * mapping-glue engine-integration oracle to prove the generated hydration members, the generated {@code
 * EntityAccess} shell, and {@code kekropFromRow}'s real-{@code ResultSet} materialization (including the
 * framework-owned id).
 */
@Table
public class MappingEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String name;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.INT)
    private Integer age;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.LONG)
    private Long score;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.BOOL)
    private Boolean active;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.DECIMAL)
    private BigDecimal balance;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.TIMESTAMP)
    private Instant createdAt;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.DATE)
    private LocalDate birthDate;
}
