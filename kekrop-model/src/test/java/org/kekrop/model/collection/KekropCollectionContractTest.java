package org.kekrop.model.collection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.expression.list.KekropExpressionList;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.KekropModifierList;
import org.kekrop.model.collection.list.KekropGenericList;
import org.kekrop.model.collection.map.KekropGenericMap;

/**
 * Cross-cutting contract tests for the project's collection wrappers.
 * <p>
 * Pins the behaviour adjusted in review items 4 and 5:
 * <ul>
 *     <li>empty-singleton identity and read-only enforcement;</li>
 *     <li>the concrete model-collection {@code equals} contract where {@code empty()}
 *     and an empty {@code of()} must now be structurally equal (item 4);</li>
 *     <li>the deliberately-retained cross-type singleton of the generic wrappers,
 *     which intentionally does <em>not</em> equal a fresh {@code of()};</li>
 *     <li>copy-on-write isolation of {@code copyOf(...)}.</li>
 * </ul>
 */
@DisplayName("Kekrop collection contract Tests")
class KekropCollectionContractTest {

    private static IntLiteralExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    @Nested
    @DisplayName("Empty singleton identity")
    class EmptySingleton {

        // Pins MODEL-COLLECTIONS-7
        @Test
        @DisplayName(
                "Should return the same instance from repeated empty() calls on a model collection")
        void modelEmptyIsCached() {
            assertThat(KekropExpressionList.empty()).isSameAs(KekropExpressionList.empty());
            assertThat(KekropAnnotationMap.empty()).isSameAs(KekropAnnotationMap.empty());
        }

        @Test
        @DisplayName(
                "Should return the same instance from repeated empty() calls on a generic collection")
        void genericEmptyIsCached() {
            assertThat(KekropGenericList.<String>empty())
                    .isSameAs(KekropGenericList.<String>empty());
            assertThat(KekropGenericMap.<String, String>empty())
                    .isSameAs(KekropGenericMap.<String, String>empty());
        }

        @Test
        @DisplayName("Should expose the empty singleton as read-only")
        void emptySingletonIsReadOnly() {
            assertThat(KekropExpressionList.empty().isReadOnly()).isTrue();
            assertThat(KekropAnnotationMap.empty().isReadOnly()).isTrue();
        }

        // Pins MODEL-COLLECTIONS-7
        @Test
        @DisplayName("Should reject mutation of the empty singleton")
        void emptySingletonRejectsMutation() {
            assertThatThrownBy(() -> KekropExpressionList.empty().add(intLiteral(1)))
                    .isInstanceOf(UnsupportedOperationException.class)
                    .hasMessageContaining("immutable");
        }

        @Test
        @DisplayName("Should produce a mutable, non-singleton instance from of()")
        void ofIsMutableAndDistinctFromSingleton() {
            KekropExpressionList list = KekropExpressionList.of();

            assertThat(list.isReadOnly()).isFalse();
            assertThat(list).isNotSameAs(KekropExpressionList.empty());

            list.add(intLiteral(1));
            assertThat(list).hasSize(1);
        }
    }

    @Nested
    @DisplayName("Empty-collection equality (item 4)")
    class EmptyEquality {

        // Pins MODEL-EQUALITY-2
        @Test
        @DisplayName("Should treat a model collection's empty() and empty of() as equal")
        void modelEmptyEqualsFreshEmpty() {
            assertThat(KekropExpressionList.empty())
                    .isEqualTo(KekropExpressionList.of())
                    .hasSameHashCodeAs(KekropExpressionList.of());
        }

        // Pins MODEL-EQUALITY-2
        @Test
        @DisplayName("Should treat a model map's empty() and empty of() as equal")
        void modelEmptyMapEqualsFreshEmpty() {
            assertThat(KekropAnnotationMap.empty())
                    .isEqualTo(KekropAnnotationMap.of())
                    .hasSameHashCodeAs(KekropAnnotationMap.of());
        }

        @Test
        @DisplayName(
                "Should treat the generic wrapper's empty() singleton and a fresh of() as equal (contract-based equality)")
        void genericEmptyEqualsFreshEmpty() {
            // Equality is contract-based (size + elements/entries), so an empty() singleton and a
            // fresh of() of the same logical kind compare equal regardless of their concrete class.
            assertThat(KekropGenericList.<String>empty())
                    .isEqualTo(KekropGenericList.<String>of())
                    .hasSameHashCodeAs(KekropGenericList.<String>of());
            assertThat(KekropGenericMap.<String, String>empty())
                    .isEqualTo(KekropGenericMap.<String, String>of())
                    .hasSameHashCodeAs(KekropGenericMap.<String, String>of());
        }
    }

    @Nested
    @DisplayName("Structural equality and hashCode")
    class StructuralEquality {

        // Pins MODEL-EQUALITY-1
        @Test
        @DisplayName("Should consider lists with the same content equal")
        void listsWithSameContentAreEqual() {
            IntLiteralExpression element = intLiteral(7);

            KekropExpressionList first = KekropExpressionList.of(element);
            KekropExpressionList second = KekropExpressionList.of(element);

            assertThat(first).isEqualTo(second).hasSameHashCodeAs(second);
        }

        @Test
        @DisplayName("Should consider lists with different content unequal")
        void listsWithDifferentContentAreUnequal() {
            KekropExpressionList first = KekropExpressionList.of(intLiteral(1));
            KekropExpressionList second = KekropExpressionList.of(intLiteral(1), intLiteral(2));

            assertThat(first).isNotEqualTo(second);
        }

        // Pins MODEL-EQUALITY-1
        @Test
        @DisplayName("Should consider maps with the same content equal")
        void mapsWithSameContentAreEqual() {
            KekropGenericMap<String, String> first = KekropGenericMap.of();
            first.put("k", "v");
            KekropGenericMap<String, String> second = KekropGenericMap.of();
            second.put("k", "v");

            assertThat(first).isEqualTo(second).hasSameHashCodeAs(second);
        }
    }

    @Nested
    @DisplayName("Modifier list equals symmetry (item 1)")
    class ModifierListEqualsSymmetry {

        @Test
        @DisplayName("Should be symmetric against a foreign empty list kind")
        void emptyModifierListSymmetricWithForeignKind() {
            KekropModifierList modifiers = KekropModifierList.empty();
            KekropExpressionList foreign = KekropExpressionList.empty();

            // The canEqual override must keep equals() reciprocal: the base KekropList.equals
            // accepts
            // any KekropList, so without canEqual the foreign side would return true while the
            // modifier
            // side returns false, violating the Object.equals symmetry contract.
            assertThat(modifiers.equals(foreign)).isEqualTo(foreign.equals(modifiers));
            assertThat(modifiers).isNotEqualTo(foreign);
            assertThat(foreign).isNotEqualTo(modifiers);
        }

        @Test
        @DisplayName("Should treat empty() and an empty of() of the same kind as equal")
        void emptyModifierListEqualsFreshEmpty() {
            assertThat(KekropModifierList.empty())
                    .isEqualTo(KekropModifierList.of())
                    .hasSameHashCodeAs(KekropModifierList.of());
        }

        @Test
        @DisplayName("Should distinguish modifier lists that differ only by access level")
        void modifierListsDifferByAccessLevel() {
            KekropModifierList publicList = KekropModifierList.of(AccessLevel.PUBLIC);
            KekropModifierList privateList = KekropModifierList.of(AccessLevel.PRIVATE);

            assertThat(publicList).isNotEqualTo(privateList);
            // Symmetric in the unequal direction too.
            assertThat(publicList.equals(privateList)).isEqualTo(privateList.equals(publicList));
        }

        @Test
        @DisplayName("Should treat modifier lists with the same access level and content as equal")
        void modifierListsWithSameStateAreEqual() {
            KekropModifierList first = KekropModifierList.of(AccessLevel.PUBLIC);
            first.add(KekropModifier.STATIC);
            KekropModifierList second = KekropModifierList.of(AccessLevel.PUBLIC);
            second.add(KekropModifier.STATIC);

            assertThat(first).isEqualTo(second).hasSameHashCodeAs(second);
        }
    }

    @Nested
    @DisplayName("Copy-on-write isolation")
    class CopyIsolation {

        @Test
        @DisplayName("Should not propagate mutations of the source into a copyOf list")
        void mutatingSourceDoesNotAffectCopy() {
            IntLiteralExpression shared = intLiteral(1);
            KekropExpressionList source = KekropExpressionList.of(shared);

            KekropExpressionList copy = KekropExpressionList.copyOf(source);
            source.add(intLiteral(2));

            assertThat(copy).hasSize(1);
            assertThat(source).hasSize(2);
        }

        @Test
        @DisplayName("Should not propagate mutations of a copyOf list back into the source")
        void mutatingCopyDoesNotAffectSource() {
            KekropExpressionList source = KekropExpressionList.of(intLiteral(1));

            KekropExpressionList copy = KekropExpressionList.copyOf(source);
            copy.add(intLiteral(2));

            assertThat(source).hasSize(1);
            assertThat(copy).hasSize(2);
        }

        @Test
        @DisplayName("Should isolate a copyOf map from its source")
        void copyOfMapIsIsolated() {
            KekropGenericMap<String, String> source = KekropGenericMap.of();
            source.put("a", "1");

            KekropGenericMap<String, String> copy = KekropGenericMap.copyOf(source);
            source.put("b", "2");

            assertThat(copy.containsKey("b")).isFalse();
            assertThat(copy.size()).isEqualTo(1);
        }
    }

    @Nested
    @DisplayName("Cross-kind equality")
    class CrossKindEquality {

        @Test
        @DisplayName("MODEL-EQUALITY-3: an empty method list equals an empty expression list")
        void emptyListsOfUnrelatedKindsAreEqual() {
            assertThat(org.kekrop.model.ast.method.list.KekropMethodList.of())
                    .isEqualTo(KekropExpressionList.of());
            assertThat(org.kekrop.model.ast.method.list.KekropMethodList.of())
                    .hasSameHashCodeAs(KekropExpressionList.of());
        }
    }
}
