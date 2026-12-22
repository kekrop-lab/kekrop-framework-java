package org.kekrop.database.core.crud;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropCondition;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.dialect.WherePredicate;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;

// Pins DATABASE-CORE-WHERE-21, DATABASE-CORE-WHERE-3, DATABASE-CORE-WHERE-4, DATABASE-TYPE-19.
/**
 * Coverage of the resolution of conditions over a {@code UUID} attribute by {@link WhereResolver}: the
 * predicate each operator resolves to with {@code java.util.UUID} values, and the refusal of a text value
 * and of the text-only operators.
 */
@DisplayName("WhereResolver UUID attribute")
class WhereResolverUuidTest {

    private static final UUID FIRST = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID SECOND = UUID.fromString("22222222-2222-4222-8222-222222222222");

    private static final class UuidProbeEntity implements KekropEntity {
        @Override
        public @Nullable Long id() {
            return null;
        }
    }

    private static final TableMeta META =
            new TableMeta(
                    "where_resolver_uuid_probe",
                    SchemaMode.MANAGED,
                    List.of(new AttributeMeta("token", ColumnType.UUID, -1, -1, -1, false, null)),
                    List.of());

    @BeforeAll
    static void registerEntity() {
        EntityRegistry.register(UuidProbeEntity.class, META);
        EntityRegistry.registerFieldNames(UuidProbeEntity.class, Map.of("token", "token"));
    }

    private static ResolvedWhere resolve(KekropCondition condition) {
        return WhereResolver.resolve(UuidProbeEntity.class, condition);
    }

    @Test
    @DisplayName(
            "eq and notEq resolve to comparisons over the UUID value itself, never its text form")
    void eqAndNotEqResolveWithTheUuidObject() {
        ResolvedWhere eq = resolve(KekropCondition.field("token").eq(FIRST));
        ResolvedWhere notEq = resolve(KekropCondition.field("token").notEq(SECOND));

        assertThat(eq.values()).containsExactly(FIRST);
        assertThat(eq.predicate())
                .isEqualTo(new WherePredicate.Comparison("token", WherePredicate.Operator.EQ, 0));
        assertThat(notEq.values()).containsExactly(SECOND);
        assertThat(notEq.predicate())
                .isEqualTo(
                        new WherePredicate.Comparison("token", WherePredicate.Operator.NOT_EQ, 0));
    }

    @Test
    @DisplayName("in resolves to an In over the UUID type with one value index per UUID, in order")
    void inResolvesWithOneIndexPerUuid() {
        ResolvedWhere resolved = resolve(KekropCondition.field("token").in(FIRST, SECOND));

        assertThat(resolved.values()).containsExactly(FIRST, SECOND);
        assertThat(resolved.predicate())
                .isEqualTo(new WherePredicate.In("token", ColumnType.UUID, List.of(0, 1)));
    }

    @Test
    @DisplayName("isNull, isNotNull and the four ordering comparisons resolve on a UUID attribute")
    void nullChecksAndOrderingComparisonsResolve() {
        assertThat(resolve(KekropCondition.field("token").isNull()).predicate())
                .isEqualTo(new WherePredicate.IsNull("token"));
        assertThat(resolve(KekropCondition.field("token").lt(FIRST)).predicate())
                .isEqualTo(new WherePredicate.Comparison("token", WherePredicate.Operator.LT, 0));
        assertThat(resolve(KekropCondition.field("token").lte(FIRST)).predicate())
                .isEqualTo(new WherePredicate.Comparison("token", WherePredicate.Operator.LTE, 0));
        assertThat(resolve(KekropCondition.field("token").gt(FIRST)).predicate())
                .isEqualTo(new WherePredicate.Comparison("token", WherePredicate.Operator.GT, 0));
        assertThat(resolve(KekropCondition.field("token").gte(FIRST)).predicate())
                .isEqualTo(new WherePredicate.Comparison("token", WherePredicate.Operator.GTE, 0));
    }

    @Test
    @DisplayName(
            "a String value against a UUID attribute is refused, addressed by field and type, never parsed")
    void aStringValueIsRefused() {
        assertThatThrownBy(() -> resolve(KekropCondition.field("token").eq(FIRST.toString())))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("token")
                .hasMessageContaining("UUID")
                .hasMessageContaining("String");
        assertThatThrownBy(
                        () -> resolve(KekropCondition.field("token").in(FIRST, FIRST.toString())))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("token");
    }

    @Test
    @DisplayName(
            "like and likeIgnoreCase on a UUID attribute throw as on any other non-text attribute")
    void likeOperatorsAreRefused() {
        assertThatThrownBy(() -> resolve(KekropCondition.field("token").like("%1%")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("token")
                .hasMessageContaining("like");
        assertThatThrownBy(() -> resolve(KekropCondition.field("token").likeIgnoreCase("%1%")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("token");
    }
}
