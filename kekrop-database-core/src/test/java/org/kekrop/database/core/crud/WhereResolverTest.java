package org.kekrop.database.core.crud;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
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

// Pins DATABASE-CORE-WHERE-2, DATABASE-CORE-WHERE-3, DATABASE-CORE-WHERE-4, DATABASE-CORE-WHERE-5,
// DATABASE-CORE-WHERE-6, DATABASE-CORE-WHERE-7, DATABASE-CORE-WHERE-8, DATABASE-CORE-WHERE-9,
// DATABASE-CONDITION-7, DATABASE-CORE-WHERE-16, DATABASE-TYPE-15, DATABASE-CONDITION-16.
/**
 * Bucket-A coverage for {@link WhereResolver} ({@code DATABASE-CORE-WHERE-1}) in
 * isolation from SQL rendering: field/type resolution (including the special {@code "id"} key), value
 * flattening/bind-index order across nested {@code and}/{@code or}/{@code not}/{@code in(...)}, and the
 * validation matrix (unknown field, value/attribute-type mismatch, {@code like} on a non-{@code
 * STRING}/{@code TEXT} attribute, an ordering comparison on a {@code BOOL} attribute). End-to-end
 * execution against a real {@code Dialect} fake is {@link TableControllerTest}'s job.
 */
@DisplayName("WhereResolver")
class WhereResolverTest {

    private static final class ProbeEntity implements KekropEntity {
        @Override
        public @Nullable Long id() {
            return null;
        }
    }

    /** A second, distinct probe entity — used only to prove a {@link KekropCondition} tree is reusable
     * across two independent entity classes (it is built detached from any entity context). */
    private static final class OtherProbeEntity implements KekropEntity {
        @Override
        public @Nullable Long id() {
            return null;
        }
    }

    private enum SampleStatus {
        ACTIVE,
        DELETED
    }

    // "status"'s enumClass carries SampleStatus.class regardless of registry cleanup
    // (below): the real generated registrar always bakes a real enum class literal onto every
    // ColumnType.ENUM attribute it produces (AttributeMeta's own Javadoc), so a null enumClass here
    // would misrepresent what production codegen ever emits (precedent: CrudExecutorEnumTest's own
    // EnumEntity.Status.class fix).
    private static final TableMeta META =
            new TableMeta(
                    "where_resolver_probe",
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta("name", ColumnType.STRING, 255, -1, -1, false, null),
                            new AttributeMeta("active", ColumnType.BOOL, -1, -1, -1, false, null),
                            new AttributeMeta("score", ColumnType.INT, -1, -1, -1, false, null),
                            new AttributeMeta("big", ColumnType.LONG, -1, -1, -1, false, null),
                            new AttributeMeta("amount", ColumnType.DECIMAL, -1, 19, 4, false, null),
                            new AttributeMeta(
                                    "occurredAt", ColumnType.TIMESTAMP, -1, -1, -1, false, null),
                            new AttributeMeta("day", ColumnType.DATE, -1, -1, -1, false, null),
                            new AttributeMeta(
                                    "status",
                                    ColumnType.ENUM,
                                    255,
                                    -1,
                                    -1,
                                    false,
                                    null,
                                    SampleStatus.class),
                            new AttributeMeta("doc", ColumnType.JSONB, -1, -1, -1, false, null)),
                    List.of());

    private static final TableMeta OTHER_META =
            new TableMeta(
                    "where_resolver_other_probe",
                    SchemaMode.MANAGED,
                    List.of(new AttributeMeta("name", ColumnType.STRING, 255, -1, -1, false, null)),
                    List.of());

    @BeforeAll
    static void registerEntity() {
        EntityRegistry.register(ProbeEntity.class, META);
        EntityRegistry.registerFieldNames(
                ProbeEntity.class,
                Map.of(
                        "name",
                        "name",
                        "active",
                        "active",
                        "score",
                        "score",
                        "big",
                        "big",
                        "amount",
                        "amount",
                        "occurredAt",
                        "occurredAt",
                        "day",
                        "day",
                        "status",
                        "status",
                        "doc",
                        "doc"));

        EntityRegistry.register(OtherProbeEntity.class, OTHER_META);
        EntityRegistry.registerFieldNames(OtherProbeEntity.class, Map.of("name", "name"));
    }

    // --- happy path: field/type resolution, value flattening, bind-index order ------------------

    @Test
    @DisplayName("a single eq() resolves to a Comparison at valueIndex 0, with the value flattened")
    void singleEqResolvesToComparisonAtIndexZero() {
        ResolvedWhere resolved =
                WhereResolver.resolve(ProbeEntity.class, KekropCondition.field("name").eq("Ada"));

        assertThat(resolved.values()).containsExactly("Ada");
        assertThat(resolved.predicate())
                .isEqualTo(new WherePredicate.Comparison("name", WherePredicate.Operator.EQ, 0));
    }

    @Test
    @DisplayName("and(eq, eq) flattens both values in left-to-right call order, indexes 0 then 1")
    void andFlattensValuesInLeftToRightOrder() {
        ResolvedWhere resolved =
                WhereResolver.resolve(
                        ProbeEntity.class,
                        KekropCondition.and(
                                KekropCondition.field("name").eq("Ada"),
                                KekropCondition.field("score").eq(7)));

        assertThat(resolved.values()).containsExactly("Ada", 7);
        assertThat(resolved.predicate())
                .isEqualTo(
                        new WherePredicate.And(
                                List.of(
                                        new WherePredicate.Comparison(
                                                "name", WherePredicate.Operator.EQ, 0),
                                        new WherePredicate.Comparison(
                                                "score", WherePredicate.Operator.EQ, 1))));
    }

    @Test
    @DisplayName("in(...) resolves to one WherePredicate.In carrying every value's index, in order")
    void inResolvesToInPredicateWithOrderedIndexes() {
        ResolvedWhere resolved =
                WhereResolver.resolve(
                        ProbeEntity.class, KekropCondition.field("name").in("A", "B", "C"));

        assertThat(resolved.values()).containsExactly("A", "B", "C");
        assertThat(resolved.predicate())
                .isEqualTo(new WherePredicate.In("name", ColumnType.STRING, List.of(0, 1, 2)));
    }

    @Test
    @DisplayName("not(...) wraps the resolved operand, preserving its value index")
    void notWrapsResolvedOperand() {
        ResolvedWhere resolved =
                WhereResolver.resolve(
                        ProbeEntity.class,
                        KekropCondition.not(KekropCondition.field("active").eq(true)));

        assertThat(resolved.predicate())
                .isEqualTo(
                        new WherePredicate.Not(
                                new WherePredicate.Comparison(
                                        "active", WherePredicate.Operator.EQ, 0)));
    }

    @Test
    @DisplayName(
            "a deeply nested and/or/in tree flattens every value across the whole tree, in a single "
                    + "left-to-right walk")
    void deeplyNestedTreeFlattensEveryValueInOneWalk() {
        ResolvedWhere resolved =
                WhereResolver.resolve(
                        ProbeEntity.class,
                        KekropCondition.and(
                                KekropCondition.field("active").eq(true),
                                KekropCondition.or(
                                        KekropCondition.field("name").in("A", "B"),
                                        KekropCondition.field("score").gt(10))));

        assertThat(resolved.values()).containsExactly(true, "A", "B", 10);
        assertThat(resolved.predicate())
                .isEqualTo(
                        new WherePredicate.And(
                                List.of(
                                        new WherePredicate.Comparison(
                                                "active", WherePredicate.Operator.EQ, 0),
                                        new WherePredicate.Or(
                                                List.of(
                                                        new WherePredicate.In(
                                                                "name",
                                                                ColumnType.STRING,
                                                                List.of(1, 2)),
                                                        new WherePredicate.Comparison(
                                                                "score",
                                                                WherePredicate.Operator.GT,
                                                                3))))));
    }

    @Test
    @DisplayName("isNull()/isNotNull() carry no bind value at all")
    void isNullAndIsNotNullCarryNoValue() {
        ResolvedWhere isNull =
                WhereResolver.resolve(ProbeEntity.class, KekropCondition.field("name").isNull());
        ResolvedWhere isNotNull =
                WhereResolver.resolve(ProbeEntity.class, KekropCondition.field("name").isNotNull());

        assertThat(isNull.values()).isEmpty();
        assertThat(isNull.predicate()).isEqualTo(new WherePredicate.IsNull("name"));
        assertThat(isNotNull.values()).isEmpty();
        assertThat(isNotNull.predicate()).isEqualTo(new WherePredicate.IsNotNull("name"));
    }

    @Test
    @DisplayName(
            "the special \"id\" field resolves to the surrogate id column, accepting a Long value")
    void idFieldResolvesToSurrogateColumnAcceptingLong() {
        ResolvedWhere resolved =
                WhereResolver.resolve(ProbeEntity.class, KekropCondition.field("id").eq(5L));

        assertThat(resolved.values()).containsExactly(5L);
        assertThat(resolved.predicate())
                .isEqualTo(new WherePredicate.Comparison("id", WherePredicate.Operator.EQ, 0));
    }

    @Test
    @DisplayName("like() on a STRING attribute with a String pattern resolves cleanly")
    void likeOnStringAttributeResolves() {
        ResolvedWhere resolved =
                WhereResolver.resolve(ProbeEntity.class, KekropCondition.field("name").like("A%"));

        assertThat(resolved.values()).containsExactly("A%");
        assertThat(resolved.predicate())
                .isEqualTo(new WherePredicate.Comparison("name", WherePredicate.Operator.LIKE, 0));
    }

    // Pins DATABASE-CORE-WHERE-4, DATABASE-CONDITION-16.
    @Test
    @DisplayName(
            "likeIgnoreCase() on a STRING attribute resolves to an ILIKE comparison with one bound value")
    void likeIgnoreCaseOnStringAttributeResolves() {
        ResolvedWhere resolved =
                WhereResolver.resolve(
                        ProbeEntity.class, KekropCondition.field("name").likeIgnoreCase("%elf%"));

        assertThat(resolved.values()).containsExactly("%elf%");
        assertThat(resolved.predicate())
                .isEqualTo(new WherePredicate.Comparison("name", WherePredicate.Operator.ILIKE, 0));
    }

    // Pins DATABASE-CORE-WHERE-4.
    @Test
    @DisplayName("likeIgnoreCase() on a LONG attribute fails fast, addressed by the field")
    void likeIgnoreCaseOnLongAttributeFailsFast() {
        assertThatThrownBy(() ->
                        WhereResolver.resolve(
                                ProbeEntity.class,
                                KekropCondition.field("big").likeIgnoreCase("1%")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("big")
                .hasMessageContaining("likeIgnoreCase");
    }

    // Pins DATABASE-CORE-WHERE-4.
    @Test
    @DisplayName("likeIgnoreCase() on the special \"id\" field fails fast")
    void likeIgnoreCaseOnIdFieldFailsFast() {
        assertThatThrownBy(() ->
                        WhereResolver.resolve(
                                ProbeEntity.class,
                                KekropCondition.field("id").likeIgnoreCase("1%")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("id")
                .hasMessageContaining("likeIgnoreCase");
    }

    // Pins DATABASE-CORE-WHERE-4.
    @Test
    @DisplayName("likeIgnoreCase() on a JSONB attribute fails fast, addressed by the field")
    void likeIgnoreCaseOnJsonbAttributeFailsFast() {
        assertThatThrownBy(() ->
                        WhereResolver.resolve(
                                ProbeEntity.class,
                                KekropCondition.field("doc").likeIgnoreCase("%a%")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("doc")
                .hasMessageContaining("likeIgnoreCase");
    }

    @Test
    @DisplayName(
            "eq() on an ENUM attribute accepts the enum constant directly and resolves it to its "
                    + "own name() at bind time — the caller never calls .name() itself")
    void eqOnEnumAttributeResolvesToStoredName() {
        ResolvedWhere resolved =
                WhereResolver.resolve(
                        ProbeEntity.class, KekropCondition.field("status").eq(SampleStatus.ACTIVE));

        assertThat(resolved.values()).containsExactly("ACTIVE");
        assertThat(resolved.predicate())
                .isEqualTo(new WherePredicate.Comparison("status", WherePredicate.Operator.EQ, 0));
    }

    @Test
    @DisplayName("in(...) on an ENUM attribute resolves every element to its own name(), in order")
    void inOnEnumAttributeResolvesEveryElementToItsStoredName() {
        ResolvedWhere resolved =
                WhereResolver.resolve(
                        ProbeEntity.class,
                        KekropCondition.field("status")
                                .in(SampleStatus.ACTIVE, SampleStatus.DELETED));

        assertThat(resolved.values()).containsExactly("ACTIVE", "DELETED");
        assertThat(resolved.predicate())
                .isEqualTo(new WherePredicate.In("status", ColumnType.ENUM, List.of(0, 1)));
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
            "eq() on an ENUM attribute accepts a constant-specific class body's own anonymous "
                    + "subclass — the live call site ColumnType.accepts(Class)'s "
                    + "Enum.class.isAssignableFrom(...) fix protects, since Class#isEnum() is false for it")
    void eqOnEnumAttributeAcceptsConstantSpecificClassBodyValue() {
        ResolvedWhere resolved =
                WhereResolver.resolve(
                        ProbeEntity.class,
                        KekropCondition.field("status").eq(EnumWithConstantSpecificBody.WITH_BODY));

        assertThat(resolved.values()).containsExactly("WITH_BODY");
        // describe() is itself part of what makes this a constant-specific class body, not a
        // leftover:
        // WITH_BODY's own anonymous override must actually run, proving the polymorphism is real
        // and not
        // merely a class shape the compiler happened to accept.
        assertThat(EnumWithConstantSpecificBody.WITH_BODY.describe()).isEqualTo("custom");
    }

    // --- validation matrix
    // --------------------------------------------------------------------------

    @Test
    @DisplayName("an unknown field fails fast, listing every known field including \"id\"")
    void unknownFieldFailsFastListingKnownFields() {
        assertThatThrownBy(() ->
                        WhereResolver.resolve(
                                ProbeEntity.class, KekropCondition.field("nope").eq("x")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("nope")
                .hasMessageContaining("id")
                .hasMessageContaining("name")
                .hasMessageContaining("active")
                .hasMessageContaining("score");
    }

    @Test
    @DisplayName("a value/attribute-type mismatch fails fast (an Integer against a BOOL attribute)")
    void valueTypeMismatchFailsFast() {
        assertThatThrownBy(() ->
                        WhereResolver.resolve(
                                ProbeEntity.class, KekropCondition.field("active").eq(1)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("active")
                .hasMessageContaining("BOOL")
                .hasMessageContaining("Integer");
    }

    @Test
    @DisplayName(
            "a value/attribute-type mismatch on the \"id\" field fails fast too (a String, not a Long)")
    void valueTypeMismatchOnIdFieldFailsFast() {
        assertThatThrownBy(() ->
                        WhereResolver.resolve(
                                ProbeEntity.class, KekropCondition.field("id").eq("not-a-long")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("id")
                .hasMessageContaining("LONG");
    }

    @Test
    @DisplayName("in(...) checks every element's type, not only the first")
    void inChecksEveryElementType() {
        assertThatThrownBy(() ->
                        WhereResolver.resolve(
                                ProbeEntity.class,
                                KekropCondition.field("score").in(1, 2, "three")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("score")
                .hasMessageContaining("String");
    }

    @Test
    @DisplayName("like() on a non-STRING/TEXT attribute (BOOL) fails fast")
    void likeOnNonStringAttributeFailsFast() {
        assertThatThrownBy(() ->
                        WhereResolver.resolve(
                                ProbeEntity.class, KekropCondition.field("active").like("true%")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("active")
                .hasMessageContaining("like");
    }

    @Test
    @DisplayName("an ordering comparison (lt/lte/gt/gte) on a BOOL attribute fails fast")
    void orderingComparisonOnBoolAttributeFailsFast() {
        assertThatThrownBy(() ->
                        WhereResolver.resolve(
                                ProbeEntity.class, KekropCondition.field("active").lt(true)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("active")
                .hasMessageContaining("BOOL");
    }

    // --- JSONB attribute ------------------------------------------------------------------------

    @Test
    @DisplayName(
            "eq()/notEq() on a JSONB attribute with a String document resolve to the comparison")
    void eqAndNotEqOnJsonbAttributeResolve() {
        ResolvedWhere eq =
                WhereResolver.resolve(
                        ProbeEntity.class, KekropCondition.field("doc").eq("{\"a\":1}"));
        ResolvedWhere notEq =
                WhereResolver.resolve(
                        ProbeEntity.class, KekropCondition.field("doc").notEq("{\"a\":1}"));

        assertThat(eq.values()).containsExactly("{\"a\":1}");
        assertThat(eq.predicate())
                .isEqualTo(new WherePredicate.Comparison("doc", WherePredicate.Operator.EQ, 0));
        assertThat(notEq.predicate())
                .isEqualTo(new WherePredicate.Comparison("doc", WherePredicate.Operator.NOT_EQ, 0));
    }

    @Test
    @DisplayName("in()/isNull()/isNotNull() on a JSONB attribute resolve")
    void inIsNullIsNotNullOnJsonbAttributeResolve() {
        ResolvedWhere in =
                WhereResolver.resolve(
                        ProbeEntity.class, KekropCondition.field("doc").in("{}", "[]"));
        ResolvedWhere isNull =
                WhereResolver.resolve(ProbeEntity.class, KekropCondition.field("doc").isNull());
        ResolvedWhere isNotNull =
                WhereResolver.resolve(ProbeEntity.class, KekropCondition.field("doc").isNotNull());

        assertThat(in.values()).containsExactly("{}", "[]");
        assertThat(in.predicate())
                .isEqualTo(new WherePredicate.In("doc", ColumnType.JSONB, List.of(0, 1)));
        assertThat(isNull.predicate()).isEqualTo(new WherePredicate.IsNull("doc"));
        assertThat(isNotNull.predicate()).isEqualTo(new WherePredicate.IsNotNull("doc"));
    }

    @Test
    @DisplayName(
            "lt/lte/gt/gte on a JSONB attribute fail fast, addressed by the field and the JSONB type")
    void orderingComparisonOnJsonbAttributeFailsFast() {
        List<KekropCondition> ordering =
                List.of(
                        KekropCondition.field("doc").lt("{}"),
                                KekropCondition.field("doc").lte("{}"),
                        KekropCondition.field("doc").gt("{}"),
                                KekropCondition.field("doc").gte("{}"));

        for (KekropCondition condition : ordering) {
            assertThatThrownBy(() -> WhereResolver.resolve(ProbeEntity.class, condition))
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining("doc")
                    .hasMessageContaining("JSONB");
        }
    }

    @Test
    @DisplayName("like() on a JSONB attribute fails fast, addressed by the field")
    void likeOnJsonbAttributeFailsFast() {
        assertThatThrownBy(() ->
                        WhereResolver.resolve(
                                ProbeEntity.class, KekropCondition.field("doc").like("%a%")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("doc")
                .hasMessageContaining("like");
    }

    @Test
    @DisplayName("a non-String value against a JSONB attribute fails fast")
    void nonStringValueAgainstJsonbAttributeFailsFast() {
        assertThatThrownBy(() ->
                        WhereResolver.resolve(
                                ProbeEntity.class, KekropCondition.field("doc").eq(1)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("doc")
                .hasMessageContaining("JSONB");
    }

    @Test
    @DisplayName(
            "an ordering comparison on a non-BOOL attribute is unaffected — only BOOL is restricted")
    void orderingComparisonOnNonBoolAttributeResolvesFine() {
        ResolvedWhere resolved =
                WhereResolver.resolve(ProbeEntity.class, KekropCondition.field("score").gte(3));

        assertThat(resolved.values()).containsExactly(3);
    }

    @Test
    @DisplayName(
            "a validation failure deep inside a nested and()/or() tree still fails the whole resolve")
    void validationFailureInsideNestedTreeFailsWholeResolve() {
        assertThatThrownBy(() ->
                        WhereResolver.resolve(
                                ProbeEntity.class,
                                KekropCondition.and(
                                        KekropCondition.field("name").eq("Ada"),
                                        KekropCondition.field("active").lt(true))))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("active");
    }

    // --- adversarial coverage ------------------------------------

    @Test
    @DisplayName(
            "BigDecimal/Instant/LocalDate values each resolve cleanly against their matching "
                    + "DECIMAL/TIMESTAMP/DATE attributes — the full Java-type table, not only String/"
                    + "Integer/Boolean")
    void bigDecimalInstantLocalDateValuesResolveAgainstTheirMatchingAttributes() {
        ResolvedWhere decimal =
                WhereResolver.resolve(
                        ProbeEntity.class,
                        KekropCondition.field("amount").eq(new BigDecimal("19.99")));
        ResolvedWhere instant =
                WhereResolver.resolve(
                        ProbeEntity.class, KekropCondition.field("occurredAt").gte(Instant.EPOCH));
        ResolvedWhere date =
                WhereResolver.resolve(
                        ProbeEntity.class,
                        KekropCondition.field("day").lte(LocalDate.of(2026, 1, 1)));

        assertThat(decimal.values()).containsExactly(new BigDecimal("19.99"));
        assertThat(instant.values()).containsExactly(Instant.EPOCH);
        assertThat(date.values()).containsExactly(LocalDate.of(2026, 1, 1));
    }

    @Test
    @DisplayName(
            "an Integer value against a LONG attribute fails fast — no implicit widening between "
                    + "the boxed Integer/Long types")
    void integerValueAgainstLongAttributeFailsFast() {
        assertThatThrownBy(() ->
                        WhereResolver.resolve(
                                ProbeEntity.class, KekropCondition.field("big").eq(5)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("big")
                .hasMessageContaining("LONG")
                .hasMessageContaining("Integer");
    }

    @Test
    @DisplayName(
            "a Long value against an INT attribute fails fast — the type check is exact, not "
                    + "\"any integral type\"")
    void longValueAgainstIntAttributeFailsFast() {
        assertThatThrownBy(() ->
                        WhereResolver.resolve(
                                ProbeEntity.class, KekropCondition.field("score").eq(5L)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("score")
                .hasMessageContaining("INT")
                .hasMessageContaining("Long");
    }

    @Test
    @DisplayName(
            "like() on the special \"id\" field (type LONG) fails fast — the LONG surrogate id "
                    + "column is not STRING/TEXT, exactly like any other non-string attribute")
    void likeOnIdFieldFailsFast() {
        assertThatThrownBy(() ->
                        WhereResolver.resolve(
                                ProbeEntity.class, KekropCondition.field("id").like("A%")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("id")
                .hasMessageContaining("LONG");
    }

    @Test
    @DisplayName(
            "not(not(...)) resolves to two nested Not predicates, wrapping the same inner "
                    + "comparison at the same value index — double negation is not collapsed or short-circuited")
    void doubleNegationResolvesToTwoNestedNotPredicates() {
        ResolvedWhere resolved =
                WhereResolver.resolve(
                        ProbeEntity.class,
                        KekropCondition.not(
                                KekropCondition.not(KekropCondition.field("name").eq("Ada"))));

        assertThat(resolved.values()).containsExactly("Ada");
        assertThat(resolved.predicate())
                .isEqualTo(
                        new WherePredicate.Not(
                                new WherePredicate.Not(
                                        new WherePredicate.Comparison(
                                                "name", WherePredicate.Operator.EQ, 0))));
    }

    @Test
    @DisplayName(
            "a four-level and(or(and(...))) tree still flattens every value in one left-to-right "
                    + "walk, mirroring the tree's own nesting exactly")
    void fourLevelNestedTreeFlattensValuesMatchingTreeShape() {
        ResolvedWhere resolved =
                WhereResolver.resolve(
                        ProbeEntity.class,
                        KekropCondition.and(
                                KekropCondition.field("active").eq(true),
                                KekropCondition.or(
                                        KekropCondition.and(
                                                KekropCondition.field("score").gt(1),
                                                KekropCondition.field("score").lt(10)),
                                        KekropCondition.field("name").eq("Ada"))));

        assertThat(resolved.values()).containsExactly(true, 1, 10, "Ada");
        assertThat(resolved.predicate())
                .isEqualTo(
                        new WherePredicate.And(
                                List.of(
                                        new WherePredicate.Comparison(
                                                "active", WherePredicate.Operator.EQ, 0),
                                        new WherePredicate.Or(
                                                List.of(
                                                        new WherePredicate.And(
                                                                List.of(
                                                                        new WherePredicate
                                                                                .Comparison(
                                                                                "score",
                                                                                WherePredicate
                                                                                        .Operator
                                                                                        .GT,
                                                                                1),
                                                                        new WherePredicate
                                                                                .Comparison(
                                                                                "score",
                                                                                WherePredicate
                                                                                        .Operator
                                                                                        .LT,
                                                                                2))),
                                                        new WherePredicate.Comparison(
                                                                "name",
                                                                WherePredicate.Operator.EQ,
                                                                3))))));
    }

    @Test
    @DisplayName(
            "in(...) with a repeated value keeps every occurrence as its own bind-index — values "
                    + "are never de-duplicated")
    void inWithRepeatedValueKeepsEveryOccurrenceAsItsOwnIndex() {
        ResolvedWhere resolved =
                WhereResolver.resolve(
                        ProbeEntity.class, KekropCondition.field("name").in("Ada", "Ada", "Bob"));

        assertThat(resolved.values()).containsExactly("Ada", "Ada", "Bob");
        assertThat(resolved.predicate())
                .isEqualTo(new WherePredicate.In("name", ColumnType.STRING, List.of(0, 1, 2)));
    }

    @Test
    @DisplayName(
            "the same KekropCondition tree instance resolves independently against two different "
                    + "entity classes — it is built detached from any entity context, so it is safely reusable")
    void sameConditionTreeResolvesIndependentlyAcrossTwoDifferentEntityClasses() {
        KekropCondition shared = KekropCondition.field("name").eq("Ada");

        ResolvedWhere first = WhereResolver.resolve(ProbeEntity.class, shared);
        ResolvedWhere second = WhereResolver.resolve(OtherProbeEntity.class, shared);

        assertThat(first.predicate())
                .isEqualTo(new WherePredicate.Comparison("name", WherePredicate.Operator.EQ, 0));
        assertThat(second.predicate())
                .isEqualTo(new WherePredicate.Comparison("name", WherePredicate.Operator.EQ, 0));
        assertThat(first.values()).containsExactly("Ada");
        assertThat(second.values()).containsExactly("Ada");
    }

    @Test
    @DisplayName(
            "a failed resolve against one entity class (an unknown field there) leaves the shared "
                    + "KekropCondition tree untouched — the very same tree instance still resolves cleanly "
                    + "against a different entity class where every field IS known")
    void failedResolveAgainstOneEntityLeavesTreeReusableAgainstAnother() {
        KekropCondition tree =
                KekropCondition.and(
                        KekropCondition.field("name").eq("Ada"),
                        KekropCondition.field("active").eq(true));

        // OtherProbeEntity has no "active" field at all -> fails fast.
        assertThatThrownBy(() -> WhereResolver.resolve(OtherProbeEntity.class, tree))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("active");

        // The SAME tree instance, immutable by construction, still resolves cleanly against
        // ProbeEntity, which does have both fields — the failed resolve above left no residue.
        ResolvedWhere resolved = WhereResolver.resolve(ProbeEntity.class, tree);
        assertThat(resolved.values()).containsExactly("Ada", true);
    }

    // --- all/none/empty in(List) and And/Or simplification --------------------------

    @Test
    @DisplayName("all() resolves to WherePredicate.All, with no bind value")
    void allResolvesToWherePredicateAll() {
        ResolvedWhere resolved = WhereResolver.resolve(ProbeEntity.class, KekropCondition.all());

        assertThat(resolved.values()).isEmpty();
        assertThat(resolved.predicate()).isEqualTo(new WherePredicate.All());
    }

    @Test
    @DisplayName("none() resolves to WherePredicate.None, with no bind value")
    void noneResolvesToWherePredicateNone() {
        ResolvedWhere resolved = WhereResolver.resolve(ProbeEntity.class, KekropCondition.none());

        assertThat(resolved.values()).isEmpty();
        assertThat(resolved.predicate()).isEqualTo(new WherePredicate.None());
    }

    @Test
    @DisplayName(
            "in(List.of()) resolves to a WherePredicate.In with no valueIndexes, no bind value")
    void emptyInListResolvesToInPredicateWithNoIndexes() {
        ResolvedWhere resolved =
                WhereResolver.resolve(
                        ProbeEntity.class, KekropCondition.field("name").in(List.of()));

        assertThat(resolved.values()).isEmpty();
        assertThat(resolved.predicate())
                .isEqualTo(new WherePredicate.In("name", ColumnType.STRING, List.of()));
    }

    @Test
    @DisplayName("and(all(), eq(...)) drops the all() operand — the eq() resolves alone, unwrapped")
    void andDropsAllOperand() {
        ResolvedWhere resolved =
                WhereResolver.resolve(
                        ProbeEntity.class,
                        KekropCondition.and(
                                KekropCondition.all(), KekropCondition.field("name").eq("Ada")));

        assertThat(resolved.values()).containsExactly("Ada");
        assertThat(resolved.predicate())
                .isEqualTo(new WherePredicate.Comparison("name", WherePredicate.Operator.EQ, 0));
    }

    @Test
    @DisplayName("and(all(), all()) collapses to All — every operand was vacuous")
    void andOfOnlyAllOperandsCollapsesToAll() {
        ResolvedWhere resolved =
                WhereResolver.resolve(
                        ProbeEntity.class,
                        KekropCondition.and(KekropCondition.all(), KekropCondition.all()));

        assertThat(resolved.predicate()).isEqualTo(new WherePredicate.All());
    }

    @Test
    @DisplayName(
            "and(none(), eq(...)) short-circuits to None before the eq() operand is ever resolved — "
                    + "no bind value is wasted on a discarded operand")
    void andShortCircuitsToNoneOnNoneOperandWithoutResolvingSiblings() {
        ResolvedWhere resolved =
                WhereResolver.resolve(
                        ProbeEntity.class,
                        KekropCondition.and(
                                KekropCondition.none(), KekropCondition.field("name").eq("Ada")));

        assertThat(resolved.values()).isEmpty();
        assertThat(resolved.predicate()).isEqualTo(new WherePredicate.None());
    }

    @Test
    @DisplayName(
            "and(eq(...), none()) short-circuits to None even when none() is not the first operand")
    void andShortCircuitsToNoneRegardlessOfOperandPosition() {
        ResolvedWhere resolved =
                WhereResolver.resolve(
                        ProbeEntity.class,
                        KekropCondition.and(
                                KekropCondition.field("name").eq("Ada"), KekropCondition.none()));

        assertThat(resolved.predicate()).isEqualTo(new WherePredicate.None());
    }

    @Test
    @DisplayName(
            "or(none(), eq(...)) drops the none() operand — the eq() resolves alone, unwrapped")
    void orDropsNoneOperand() {
        ResolvedWhere resolved =
                WhereResolver.resolve(
                        ProbeEntity.class,
                        KekropCondition.or(
                                KekropCondition.none(), KekropCondition.field("name").eq("Ada")));

        assertThat(resolved.values()).containsExactly("Ada");
        assertThat(resolved.predicate())
                .isEqualTo(new WherePredicate.Comparison("name", WherePredicate.Operator.EQ, 0));
    }

    @Test
    @DisplayName("or(none(), none()) collapses to None — every operand was vacuous")
    void orOfOnlyNoneOperandsCollapsesToNone() {
        ResolvedWhere resolved =
                WhereResolver.resolve(
                        ProbeEntity.class,
                        KekropCondition.or(KekropCondition.none(), KekropCondition.none()));

        assertThat(resolved.predicate()).isEqualTo(new WherePredicate.None());
    }

    @Test
    @DisplayName(
            "or(all(), eq(...)) short-circuits to All before the eq() operand is ever resolved — no "
                    + "bind value is wasted on a discarded operand")
    void orShortCircuitsToAllOnAllOperandWithoutResolvingSiblings() {
        ResolvedWhere resolved =
                WhereResolver.resolve(
                        ProbeEntity.class,
                        KekropCondition.or(
                                KekropCondition.all(), KekropCondition.field("name").eq("Ada")));

        assertThat(resolved.values()).isEmpty();
        assertThat(resolved.predicate()).isEqualTo(new WherePredicate.All());
    }

    @Test
    @DisplayName("not(all()) resolves to None; not(none()) resolves to All")
    void notOfAllAndNoneSimplifyToTheirOpposite() {
        assertThat(
                        WhereResolver.resolve(
                                        ProbeEntity.class,
                                        KekropCondition.not(KekropCondition.all()))
                                .predicate())
                .isEqualTo(new WherePredicate.None());
        assertThat(
                        WhereResolver.resolve(
                                        ProbeEntity.class,
                                        KekropCondition.not(KekropCondition.none()))
                                .predicate())
                .isEqualTo(new WherePredicate.All());
    }

    @Test
    @DisplayName(
            "and() with three or more operands, one of them none(), still short-circuits to None — "
                    + "the simplification is not limited to the exactly-two-operand case")
    void andWithMultipleOperandsIncludingNoneStillShortCircuits() {
        ResolvedWhere resolved =
                WhereResolver.resolve(
                        ProbeEntity.class,
                        KekropCondition.and(
                                KekropCondition.field("name").eq("Ada"),
                                KekropCondition.none(),
                                KekropCondition.field("score").eq(1)));

        assertThat(resolved.predicate()).isEqualTo(new WherePredicate.None());
    }
}
