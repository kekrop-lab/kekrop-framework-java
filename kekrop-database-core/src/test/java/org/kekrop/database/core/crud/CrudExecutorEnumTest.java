package org.kekrop.database.core.crud;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Types;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;

// Pins DATABASE-CORE-CRUD-10.
/**
 * Bucket-A contract oracle for {@code CrudExecutor}'s {@code ColumnType.ENUM} write-path
 * conversion: {@code sqlTypeOf(ENUM)} binds a typed {@code VARCHAR} {@code NULL}, and
 * {@code bindableValueOf(ENUM)} converts a bound {@link Enum} value to its own {@link Enum#name()},
 * never {@link Enum#ordinal()}. Runs against the same fake-JDBC rig as {@link
 * CrudExecutorTest}/{@link CrudExecutorTimestampTest}, through a real {@link TestDialect} and
 * {@link EnumEntityAccess} — never Mockito, same rationale as {@link CrudExecutorTest}'s own Javadoc.
 * Mirrors {@link CrudExecutorTimestampTest}'s own small-dedicated-fixture shape for a new
 * {@link ColumnType}'s write-path behavior, rather than growing the shared {@link CrudExecutorTest}
 * fixture.
 */
@DisplayName("CrudExecutor — ENUM write-path conversion")
class CrudExecutorEnumTest {

    // enumClass carries EnumEntity.Status.class regardless of registry cleanup (below):
    // the real generated registrar always bakes a real enum class literal onto every
    // ColumnType.ENUM
    // attribute it produces (AttributeMeta's own Javadoc), so a null enumClass here would
    // misrepresent
    // what production codegen ever emits — not merely dodge EnumColumnValidator's own fail-fast.
    private static final TableMeta META =
            new TableMeta(
                    "enum_entity",
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta(
                                    "status",
                                    ColumnType.ENUM,
                                    255,
                                    -1,
                                    -1,
                                    false,
                                    null,
                                    EnumEntity.Status.class)),
                    List.of());

    @BeforeAll
    static void registerEntity() {
        EntityRegistry.register(EnumEntity.class, META);
        EntityRegistry.registerAccess(EnumEntity.class, new EnumEntityAccess());
    }

    private static @NotNull CrudExecutor executor(@NotNull Script script) {
        TransactionContext transactionContext =
                new TransactionContext(FakeConnection.dataSource(script));
        return new CrudExecutor(new TestDialect(), transactionContext, "");
    }

    @Test
    @DisplayName("save() INSERT binds the enum attribute's own name(), never ordinal()")
    void insertBindsEnumValueAsItsOwnName() {
        Script script = new Script();
        script.generatedKeyRows.add(Map.of("id", 1L));
        CrudExecutor executor = executor(script);
        EnumEntity entity = new EnumEntity(null, EnumEntity.Status.DELETED);

        executor.save(entity);

        assertThat(script.lastBinds()).containsExactly("DELETED");
    }

    @Test
    @DisplayName(
            "save() INSERT binds a null enum attribute as a typed VARCHAR NULL via setNull, not "
                    + "untyped setObject(index, null)")
    void insertBindsNullEnumAttributeAsTypedVarcharNull() {
        Script script = new Script();
        script.generatedKeyRows.add(Map.of("id", 1L));
        CrudExecutor executor = executor(script);
        EnumEntity entity = new EnumEntity(null, null);

        executor.save(entity);

        assertThat(script.lastBinds()).containsExactly(new NullBind(Types.VARCHAR));
    }
}
