package org.kekrop.model.ast.type.array;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.typearg.KekropTypeArgument;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;
import org.kekrop.model.ast.typearg.list.KekropTypeArgumentList;

/**
 * Equality invariant for {@link KekropArrayType}: two array types are equal only when their component
 * types are equal — including the component's generic arguments.
 * <p>
 * <strong>Why this is a Bucket-A invariant (a machine oracle, per {@code AGENTS.md} Part 3 §2).</strong>
 * {@link org.kekrop.model.ast.type.complex.KekropComplexType} deliberately overrides {@code equals} to
 * compare its {@code argumentList} precisely so that {@code List<String>} and {@code List<Integer>} are
 * NOT conflated (its own Javadoc states this is required to avoid corrupting map keys / signature
 * comparison). An <em>array</em> of those must honour the same rule: {@code List<String>[]} and
 * {@code List<Integer>[]} are different types and must not be {@code equal}, or any equals-based dedup,
 * {@code Set}/{@code Map} key, or round-trip oracle silently collapses them.
 * <p>
 * <strong>Red by design.</strong> {@code KekropArrayType} does not override {@code equals}/{@code hashCode}
 * today; it inherits the name-based equality of {@code KekropType}, and an array's name is
 * {@code component.getName() + "[]"} — and {@code getName()} erases the component's type arguments. So an
 * array of {@code List<String>} and an array of {@code List<Integer>} share the name
 * {@code "java.util.List[]"} and compare equal. The inequality tests below therefore FAIL until the Coder
 * adds a component-aware {@code equals}/{@code hashCode} (mirroring {@code KekropComplexType}). A failing
 * run here is the expected hand-off state, not a regression.
 */
@DisplayName("KekropArrayType equality")
class KekropArrayTypeTest {

    // Pins MODEL-EQUALITY-8
    @Test
    @DisplayName("Arrays of generic lists with different type arguments are not equal")
    void arraysOfGenericLists_withDifferentTypeArguments_areNotEqual() {

        KekropType arrayOfListOfString = arrayOf(listOf("java.lang.String"));
        KekropType arrayOfListOfInteger = arrayOf(listOf("java.lang.Integer"));

        assertThat(arrayOfListOfString)
                .as("List<String>[] and List<Integer>[] are distinct types")
                .isNotEqualTo(arrayOfListOfInteger);
    }

    @Test
    @DisplayName("Arrays of generic lists with the same type argument are equal")
    void arraysOfGenericLists_withSameTypeArgument_areEqual() {

        KekropType first = arrayOf(listOf("java.lang.String"));
        KekropType second = arrayOf(listOf("java.lang.String"));

        assertThat(first).isEqualTo(second);
    }

    @Test
    @DisplayName("A raw List[] is not equal to a generic List<String>[]")
    void rawListArray_andGenericListArray_areNotEqual() {

        KekropType rawListArray = arrayOf(raw("java.util.List"));
        KekropType genericListArray = arrayOf(listOf("java.lang.String"));

        assertThat(rawListArray)
                .as("List[] (erased) and List<String>[] are distinct types")
                .isNotEqualTo(genericListArray);
    }

    @Test
    @DisplayName("Nested arrays of generic lists with different type arguments are not equal")
    void nestedArraysOfGenericLists_withDifferentTypeArguments_areNotEqual() {

        KekropType nestedStringListArray = arrayOf(arrayOf(listOf("java.lang.String")));
        KekropType nestedIntegerListArray = arrayOf(arrayOf(listOf("java.lang.Integer")));

        assertThat(nestedStringListArray)
                .as("List<String>[][] and List<Integer>[][] are distinct types")
                .isNotEqualTo(nestedIntegerListArray);
    }

    @Test
    @DisplayName("Equal array types have equal hash codes")
    void equalArrayTypes_haveEqualHashCodes() {

        KekropType first = arrayOf(listOf("java.lang.String"));
        KekropType second = arrayOf(listOf("java.lang.String"));

        assertThat(first.hashCode()).isEqualTo(second.hashCode());
    }

    // === helpers
    // ====================================================================================

    private static KekropType arrayOf(KekropType component) {
        return new KekropArrayTypeBuilder().withType(component).build();
    }

    /** A raw (argument-free) reference type, e.g. {@code List}. */
    private static KekropComplexType raw(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    /** {@code List<elementQName>} — {@code java.util.List} parameterized by a single reference argument. */
    private static KekropComplexType listOf(String elementQName) {
        KekropTypeArgument argument = new KekropTypeArgumentBuilder(raw(elementQName)).build();
        return new KekropComplexTypeBuilder()
                .withQName("java.util.List")
                .withArgumentList(KekropTypeArgumentList.of(argument))
                .build();
    }
}
