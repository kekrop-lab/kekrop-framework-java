package org.kekrop.database.core.metadata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.RecordComponent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;

// Pins DATABASE-CORE-METADATA-5, DATABASE-CORE-METADATA-6, DATABASE-CORE-METADATA-9.
/**
 * Bucket-A contract oracle for {@link AttributeMeta}, pinning the contract: the
 * exact component set, null-safety on the required members, and value equality.
 */
@DisplayName("AttributeMeta contract")
class AttributeMetaTest {

    @Test
    @DisplayName(
            "declares exactly the components name/type/length/precision/scale/notNull/"
                    + "referenceTable/createdAtColumn/updatedAtColumn/externalIdColumn/enumClass/collation")
    void declaresExactlyTheContractComponents() {
        assertThat(AttributeMeta.class.getRecordComponents())
                .extracting(RecordComponent::getName)
                .containsExactly(
                        "name",
                        "type",
                        "length",
                        "precision",
                        "scale",
                        "notNull",
                        "referenceTable",
                        "createdAtColumn",
                        "updatedAtColumn",
                        "externalIdColumn",
                        "enumClass",
                        "collation");
    }

    @Test
    @DisplayName("a fully-populated instance exposes every component as given")
    void fullyPopulatedInstanceExposesEveryComponent() {
        AttributeMeta meta = new AttributeMeta("login", ColumnType.STRING, 255, -1, -1, true, null);

        assertThat(meta.name()).isEqualTo("login");
        assertThat(meta.type()).isEqualTo(ColumnType.STRING);
        assertThat(meta.length()).isEqualTo(255);
        assertThat(meta.precision()).isEqualTo(-1);
        assertThat(meta.scale()).isEqualTo(-1);
        assertThat(meta.notNull()).isTrue();
        assertThat(meta.referenceTable()).isNull();
    }

    @Test
    @DisplayName("a reference attribute carries the referenced table's logical name")
    void referenceAttributeCarriesReferencedTableName() {
        AttributeMeta meta =
                new AttributeMeta("author_id", ColumnType.LONG, -1, -1, -1, false, "user");

        assertThat(meta.referenceTable()).isEqualTo("user");
    }

    @Test
    @DisplayName("a collation is carried on a STRING and on a TEXT attribute, and none is null")
    void carriesACollationOnTextTypes() {
        assertThat(
                        new AttributeMeta(
                                        "name",
                                        ColumnType.STRING,
                                        50,
                                        -1,
                                        -1,
                                        false,
                                        null,
                                        null,
                                        "ru-x-icu")
                                .collation())
                .isEqualTo("ru-x-icu");
        assertThat(
                        new AttributeMeta(
                                        "body", ColumnType.TEXT, -1, -1, -1, false, null, null, "C")
                                .collation())
                .isEqualTo("C");
        assertThat(
                        new AttributeMeta("name", ColumnType.STRING, 50, -1, -1, false, null)
                                .collation())
                .isNull();
    }

    @Test
    @DisplayName(
            "rejects an empty collation and a collation on a non-text type, naming the attribute")
    void rejectsAnInvalidCollation() {
        assertThatThrownBy(() ->
                        new AttributeMeta(
                                "name", ColumnType.STRING, 50, -1, -1, false, null, null, ""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("'name'");
        assertThatThrownBy(() ->
                        new AttributeMeta(
                                "qty", ColumnType.INT, -1, -1, -1, false, null, null, "C"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("'qty'")
                .hasMessageContaining("INT");
    }

    @Test
    @DisplayName("rejects a null name")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void rejectsNullName() {
        assertThatThrownBy(
                        () -> new AttributeMeta(null, ColumnType.STRING, -1, -1, -1, false, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("rejects a null type")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void rejectsNullType() {
        assertThatThrownBy(() -> new AttributeMeta("login", null, -1, -1, -1, false, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("two instances with equal components are equal and share a hash code")
    void valueEquality() {
        AttributeMeta first =
                new AttributeMeta("login", ColumnType.STRING, 255, -1, -1, true, null);
        AttributeMeta second =
                new AttributeMeta("login", ColumnType.STRING, 255, -1, -1, true, null);

        assertThat(first).isEqualTo(second);
        assertThat(first.hashCode()).isEqualTo(second.hashCode());
    }

    @Test
    @DisplayName("two instances differing in one component are not equal")
    void differingComponentBreaksEquality() {
        AttributeMeta first =
                new AttributeMeta("login", ColumnType.STRING, 255, -1, -1, true, null);
        AttributeMeta second =
                new AttributeMeta("login", ColumnType.STRING, 100, -1, -1, true, null);

        assertThat(first).isNotEqualTo(second);
    }

    @Test
    @DisplayName(
            "accepts an empty-string referenceTable distinct from null, since interpreting the "
                    + "value is the handler's job — this layer only null-checks")
    void acceptsEmptyStringReferenceTableAsDistinctFromNull() {
        AttributeMeta meta = new AttributeMeta("author_id", ColumnType.LONG, -1, -1, -1, false, "");

        assertThat(meta.referenceTable()).isEmpty();
        assertThat(meta)
                .isNotEqualTo(
                        new AttributeMeta("author_id", ColumnType.LONG, -1, -1, -1, false, null));
    }

    @Test
    @DisplayName(
            "does not validate a parameter against its type's parameterKind: e.g. a length is "
                    + "accepted even on a type that does not support one (ColumnType.ParameterKind.NONE) — "
                    + "this record enforces structural sanity only, per the contract")
    void doesNotValidateParameterApplicabilityAgainstType() {
        AttributeMeta meta = new AttributeMeta("count", ColumnType.INT, 255, 19, 4, false, null);

        assertThat(meta.length()).isEqualTo(255);
        assertThat(meta.precision()).isEqualTo(19);
        assertThat(meta.scale()).isEqualTo(4);
    }

    @Test
    @DisplayName(
            "accepts extreme int boundary values for length/precision/scale without validation")
    void acceptsExtremeIntBoundaryValuesForParameters() {
        AttributeMeta meta =
                new AttributeMeta(
                        "odd",
                        ColumnType.DECIMAL,
                        Integer.MIN_VALUE,
                        Integer.MAX_VALUE,
                        Integer.MIN_VALUE,
                        false,
                        null);

        assertThat(meta.length()).isEqualTo(Integer.MIN_VALUE);
        assertThat(meta.precision()).isEqualTo(Integer.MAX_VALUE);
        assertThat(meta.scale()).isEqualTo(Integer.MIN_VALUE);
    }

    @Test
    @DisplayName(
            "the compatibility (7-arg) constructor defaults createdAtColumn/updatedAtColumn to "
                    + "false — every earlier call site, across every module, means an ordinary attribute, never "
                    + "a framework-owned timestamp column")
    void compatibilityConstructorDefaultsBothTimestampMarkersToFalse() {
        AttributeMeta meta = new AttributeMeta("login", ColumnType.STRING, 255, -1, -1, true, null);

        assertThat(meta.createdAtColumn()).isFalse();
        assertThat(meta.updatedAtColumn()).isFalse();
    }

    @Test
    @DisplayName("the full constructor sets createdAtColumn/updatedAtColumn explicitly")
    void fullConstructorSetsBothTimestampMarkersExplicitly() {
        AttributeMeta createdAt =
                new AttributeMeta(
                        "created_at", ColumnType.TIMESTAMP, -1, -1, -1, true, null, true, false);
        AttributeMeta updatedAt =
                new AttributeMeta(
                        "updated_at", ColumnType.TIMESTAMP, -1, -1, -1, false, null, false, true);

        assertThat(createdAt.createdAtColumn()).isTrue();
        assertThat(createdAt.updatedAtColumn()).isFalse();
        assertThat(updatedAt.createdAtColumn()).isFalse();
        assertThat(updatedAt.updatedAtColumn()).isTrue();
    }

    @Test
    @DisplayName(
            "rejects an attribute marked as both createdAtColumn and updatedAtColumn at once — a "
                    + "column cannot be both framework-owned timestamp columns simultaneously")
    void rejectsBothTimestampMarkersSetAtOnce() {
        assertThatThrownBy(() ->
                        new AttributeMeta(
                                "both", ColumnType.TIMESTAMP, -1, -1, -1, true, null, true, true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("createdAtColumn")
                .hasMessageContaining("updatedAtColumn");
    }

    private enum SampleStatus {
        ACTIVE,
        DELETED
    }

    @Test
    @DisplayName(
            "the 7-arg and 9-arg compatibility constructors default enumClass to null — every call site predating the enum support, across every module, keeps compiling "
                    + "unchanged")
    void compatibilityConstructorsDefaultEnumClassToNull() {
        AttributeMeta sevenArg =
                new AttributeMeta("login", ColumnType.STRING, 255, -1, -1, true, null);
        AttributeMeta nineArg =
                new AttributeMeta(
                        "created_at", ColumnType.TIMESTAMP, -1, -1, -1, true, null, true, false);

        assertThat(sevenArg.enumClass()).isNull();
        assertThat(nineArg.enumClass()).isNull();
    }

    @Test
    @DisplayName(
            "the 8-arg enumClass-carrying compatibility constructor sets enumClass and defaults "
                    + "createdAtColumn/updatedAtColumn to false — a framework-owned timestamp column is never "
                    + "enum-typed")
    void enumClassConstructorSetsEnumClassAndDefaultsTimestampMarkersToFalse() {
        AttributeMeta meta =
                new AttributeMeta(
                        "status", ColumnType.ENUM, 255, -1, -1, true, null, SampleStatus.class);

        assertThat(meta.enumClass()).isEqualTo(SampleStatus.class);
        assertThat(meta.createdAtColumn()).isFalse();
        assertThat(meta.updatedAtColumn()).isFalse();
    }

    @Test
    @DisplayName("the full (10-arg) canonical constructor sets every component, enumClass included")
    void fullConstructorSetsEnumClassAlongsideEveryOtherComponent() {
        AttributeMeta meta =
                new AttributeMeta(
                        "status",
                        ColumnType.ENUM,
                        255,
                        -1,
                        -1,
                        true,
                        null,
                        false,
                        false,
                        SampleStatus.class);

        assertThat(meta.enumClass()).isEqualTo(SampleStatus.class);
    }

    // --- externalIdColumn marker ----------------------------------------------

    @Test
    @DisplayName(
            "every earlier compatibility constructor defaults externalIdColumn to false — an "
                    + "ordinary attribute is never mistaken for the framework-owned external_id column")
    void everyPreExternalIdCompatibilityConstructorDefaultsExternalIdColumnToFalse() {
        AttributeMeta sevenArg =
                new AttributeMeta("login", ColumnType.STRING, 255, -1, -1, true, null);
        AttributeMeta nineArg =
                new AttributeMeta(
                        "created_at", ColumnType.TIMESTAMP, -1, -1, -1, true, null, true, false);
        AttributeMeta tenArg =
                new AttributeMeta(
                        "status",
                        ColumnType.ENUM,
                        255,
                        -1,
                        -1,
                        true,
                        null,
                        false,
                        false,
                        SampleStatus.class);

        assertThat(sevenArg.externalIdColumn()).isFalse();
        assertThat(nineArg.externalIdColumn()).isFalse();
        assertThat(tenArg.externalIdColumn()).isFalse();
    }

    @Test
    @DisplayName("the full (11-arg) canonical constructor sets externalIdColumn explicitly")
    void fullConstructorSetsExternalIdColumnExplicitly() {
        AttributeMeta meta =
                new AttributeMeta(
                        "external_id",
                        ColumnType.STRING,
                        36,
                        -1,
                        -1,
                        true,
                        null,
                        false,
                        false,
                        true,
                        null);

        assertThat(meta.externalIdColumn()).isTrue();
        assertThat(meta.createdAtColumn()).isFalse();
        assertThat(meta.updatedAtColumn()).isFalse();
    }

    @Test
    @DisplayName(
            "rejects externalIdColumn set together with createdAtColumn — the three framework-owned "
                    + "markers are mutually exclusive, not only the original createdAt/updatedAt pair")
    void rejectsExternalIdColumnSetTogetherWithCreatedAtColumn() {
        assertThatThrownBy(() ->
                        new AttributeMeta(
                                "both",
                                ColumnType.STRING,
                                36,
                                -1,
                                -1,
                                true,
                                null,
                                true,
                                false,
                                true,
                                null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("createdAtColumn")
                .hasMessageContaining("externalIdColumn");
    }

    @Test
    @DisplayName("rejects externalIdColumn set together with updatedAtColumn")
    void rejectsExternalIdColumnSetTogetherWithUpdatedAtColumn() {
        assertThatThrownBy(() ->
                        new AttributeMeta(
                                "both",
                                ColumnType.STRING,
                                36,
                                -1,
                                -1,
                                true,
                                null,
                                false,
                                true,
                                true,
                                null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("updatedAtColumn")
                .hasMessageContaining("externalIdColumn");
    }
}
