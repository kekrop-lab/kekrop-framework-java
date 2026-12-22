package org.kekrop.database.core.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.metadata.AttributeMeta;

// Pins DATABASE-CORE-OPERATION-3.
/**
 * Bucket-A contract oracle for {@link SchemaOperation.BackfillColumn}'s own constructor-level guard
 * ({@code DATABASE-CORE-SEED-1} "Seeded {@code NOT NULL} column additions"): the
 * record's compact constructor rejects a {@code value} whose Java type {@link
 * org.kekrop.database.ColumnType#accepts} does not accept for {@code column.type}, independent of
 * whether any {@code Dialect} has implemented literal rendering for that type — this is the module-doc's
 * own claim, covered here by a dedicated test.
 */
@DisplayName("SchemaOperation.BackfillColumn contract")
class SchemaOperationTest {

    private static @NotNull AttributeMeta longAttr(@NotNull String name, boolean notNull) {
        return new AttributeMeta(name, ColumnType.LONG, -1, -1, -1, notNull, null);
    }

    @Test
    @DisplayName("a seed value whose Java type matches column.type().javaTypes() is accepted")
    void acceptsASeedValueOfTheColumnsOwnJavaType() {
        AttributeMeta version = longAttr("version", true);

        SchemaOperation.BackfillColumn backfill =
                new SchemaOperation.BackfillColumn("t", version, 1L);

        assertThat(backfill.value()).isEqualTo(1L);
    }

    @Test
    @DisplayName(
            "a seed value whose Java type ColumnType.LONG does NOT accept (e.g. a String for a LONG "
                    + "column) fails fast at construction — independent of whether any Dialect renders literals "
                    + "for that type")
    void rejectsASeedValueOfTheWrongJavaTypeForTheColumn() {
        AttributeMeta version = longAttr("version", true);

        assertThatThrownBy(() -> new SchemaOperation.BackfillColumn("t", version, "not-a-long"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("version")
                .hasMessageContaining("String")
                .hasMessageContaining("LONG");
    }

    @Test
    @DisplayName(
            "a seed value of the wrong Java type is rejected even for a ColumnType this dialect has "
                    + "NOT implemented literal rendering for (e.g. STRING) — the constructor-level accepts() "
                    + "guard runs independently of PostgresDialect.renderLiteral's own fail-fast")
    void rejectsAWrongJavaTypeSeedEvenForAColumnTypeWithNoDialectRenderingYet() {
        AttributeMeta name = new AttributeMeta("name", ColumnType.STRING, 255, -1, -1, true, null);

        assertThatThrownBy(() -> new SchemaOperation.BackfillColumn("t", name, 42))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("name")
                .hasMessageContaining("Integer")
                .hasMessageContaining("STRING");
    }

    /** A constant carrying a constant-specific class body — its own {@code getClass} is a
     * compiler-synthesized anonymous subclass, not this enum class itself. */
    private enum EnumWithConstantSpecificBody {
        WITH_BODY {
            @Override
            String describe() {
                return "custom";
            }
        };

        String describe() {
            return "default";
        }
    }

    @Test
    @DisplayName(
            "a seed value of an ENUM column accepts a constant-specific class body's own anonymous "
                    + "subclass — ColumnType.accepts(Class)'s "
                    + "Enum.class.isAssignableFrom(...) fix protects this constructor-level guard too, since "
                    + "Class#isEnum() is false for such a value's actual runtime class")
    void acceptsAConstantSpecificClassBodyEnumSeedForAnEnumColumn() {
        AttributeMeta status =
                new AttributeMeta("status", ColumnType.ENUM, 255, -1, -1, true, null);

        SchemaOperation.BackfillColumn backfill =
                new SchemaOperation.BackfillColumn(
                        "t", status, EnumWithConstantSpecificBody.WITH_BODY);

        assertThat(backfill.value()).isEqualTo(EnumWithConstantSpecificBody.WITH_BODY);
        // describe() is itself part of what makes this a constant-specific class body, not a
        // leftover:
        // WITH_BODY's own anonymous override must actually run, proving the polymorphism is real
        // and not
        // merely a class shape the compiler happened to accept.
        assertThat(((EnumWithConstantSpecificBody) backfill.value()).describe())
                .isEqualTo("custom");
    }
}
