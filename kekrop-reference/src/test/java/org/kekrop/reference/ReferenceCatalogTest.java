package org.kekrop.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("ReferenceCatalog")
class ReferenceCatalogTest {

    interface Dup extends KekropReference<String> {}

    enum DupA implements Dup {
        USER_READ;

        @Override
        public @NotNull String key() {
            return "user.read";
        }
    }

    enum DupB implements Dup {
        OTHER,
        READ_USER;

        @Override
        public @NotNull String key() {
            return this == OTHER ? "other" : "user.read";
        }
    }

    enum DupC implements Dup {
        ALPHA;

        @Override
        public @NotNull String key() {
            return "alpha";
        }
    }

    enum SameEnumTwice implements Dup {
        FIRST,
        SECOND;

        @Override
        public @NotNull String key() {
            return "same";
        }
    }

    enum NullKey implements Dup {
        BAD;

        @Override
        @SuppressWarnings(
                "DataFlowIssue") // deliberate negative probe: the catalog must reject a null key
        public @NotNull String key() {
            return null;
        }
    }

    enum DirectOnly implements KekropReference<String> {
        X;

        @Override
        public @NotNull String key() {
            return "x";
        }
    }

    enum NotReference {
        Y
    }

    interface Mixed<K extends Comparable<? super K>> extends KekropReference<K> {}

    enum MixedString implements Mixed<String> {
        S;

        @Override
        public @NotNull String key() {
            return "s";
        }
    }

    enum MixedInt implements Mixed<Integer> {
        I;

        @Override
        public @NotNull Integer key() {
            return 1;
        }
    }

    /** A key whose {@code compareTo} ignores case while its {@code equals} (the record default) does not. */
    record CaseKey(@NotNull String text) implements Comparable<CaseKey> {
        @Override
        public int compareTo(@NotNull CaseKey other) {
            return text.toLowerCase(Locale.ROOT).compareTo(other.text.toLowerCase(Locale.ROOT));
        }
    }

    interface CaseRef extends KekropReference<CaseKey> {}

    enum CaseLower implements CaseRef {
        USER;

        @Override
        public @NotNull CaseKey key() {
            return new CaseKey("user");
        }
    }

    enum CaseUpper implements CaseRef {
        SHOUTED;

        @Override
        public @NotNull CaseKey key() {
            return new CaseKey("USER");
        }
    }

    // Pins REFERENCE-FAILURE-1, REFERENCE-ORDERING-2
    @Test
    @DisplayName(
            "a duplicate key fails naming both constants and both enum classes, whatever the input order")
    void duplicateNamesBothConstants() {
        List<List<Class<?>>> orders =
                List.of(List.of(DupA.class, DupB.class), List.of(DupB.class, DupA.class));
        for (List<Class<?>> order : orders) {
            assertThatThrownBy(() -> ReferenceCatalog.of(order))
                    .isInstanceOf(KekropReferenceException.class)
                    .hasMessageContaining("'user.read'")
                    .hasMessageContaining(Dup.class.getName())
                    .hasMessageContaining(DupA.class.getName() + ".USER_READ")
                    .hasMessageContaining(DupB.class.getName() + ".READ_USER")
                    .hasMessageContaining(
                            "Keys must be unique across every enum contributing to one collection");
        }
    }

    // Pins REFERENCE-ORDERING-2
    @Test
    @DisplayName("the merged order and the failure message are the same for any registration order")
    void mergeDoesNotDependOnRegistrationOrder() {
        List<Class<?>> forward = List.of(DupB.class, DupC.class);
        List<Class<?>> backward = List.of(DupC.class, DupB.class);

        assertThat(ReferenceCatalog.of(forward).all(Dup.class))
                .containsExactly(DupC.ALPHA, DupB.OTHER, DupB.READ_USER)
                .isEqualTo(ReferenceCatalog.of(backward).all(Dup.class));
        Throwable first =
                catchThrowable(() -> ReferenceCatalog.of(List.of(DupA.class, DupB.class)));
        Throwable second =
                catchThrowable(() -> ReferenceCatalog.of(List.of(DupB.class, DupA.class)));
        assertThat(first).isInstanceOf(KekropReferenceException.class);
        assertThat(second).hasMessage(first.getMessage());
    }

    // Pins REFERENCE-FAILURE-2
    @Test
    @DisplayName("two constants of one enum sharing a key are a duplicate too")
    void duplicateWithinOneEnum() {
        assertThatThrownBy(() -> ReferenceCatalog.of(List.of(SameEnumTwice.class)))
                .isInstanceOf(KekropReferenceException.class)
                .hasMessageContaining(SameEnumTwice.class.getName() + ".FIRST")
                .hasMessageContaining(SameEnumTwice.class.getName() + ".SECOND");
    }

    // Pins REFERENCE-COLLECTION-5
    @Test
    @DisplayName("the same class registered twice is one contributor, not a duplicate")
    void sameClassTwiceIsNotADuplicate() {
        ReferenceCatalog catalog = ReferenceCatalog.of(List.of(DupA.class, DupA.class));

        assertThat(catalog.all(Dup.class)).containsExactly(DupA.USER_READ);
    }

    // Pins REFERENCE-ORDERING-2, REFERENCE-LOOKUP-4
    @Test
    @DisplayName("lookup and ordering come from the merged collection")
    void mergesAndLooksUp() {
        ReferenceCatalog catalog = ReferenceCatalog.of(List.of(DupB.class));

        assertThat(catalog.all(Dup.class)).containsExactly(DupB.OTHER, DupB.READ_USER);
        assertThat(catalog.get(Dup.class, "user.read")).isSameAs(DupB.READ_USER);
        assertThat(catalog.get(Dup.class, 42))
                .as("a key of an incomparable type is simply absent")
                .isNull();
    }

    // Pins REFERENCE-ORDERING-3
    @Test
    @DisplayName("lookup finds an element by compareTo even when equals of the key type disagrees")
    void lookupUsesCompareToNotEquals() {
        ReferenceCatalog catalog = ReferenceCatalog.of(List.of(CaseLower.class));
        CaseKey shouted = new CaseKey("USER");

        assertThat(shouted).isNotEqualTo(CaseLower.USER.key());
        assertThat(catalog.get(CaseRef.class, shouted)).isSameAs(CaseLower.USER);
    }

    // Pins REFERENCE-ORDERING-3
    @Test
    @DisplayName(
            "keys that compare equal are duplicates even when equals of the key type disagrees")
    void duplicateCheckUsesCompareToNotEquals() {
        assertThat(CaseLower.USER.key()).isNotEqualTo(CaseUpper.SHOUTED.key());

        assertThatThrownBy(() -> ReferenceCatalog.of(List.of(CaseLower.class, CaseUpper.class)))
                .isInstanceOf(KekropReferenceException.class)
                .hasMessageContaining("Duplicate key")
                .hasMessageContaining(CaseLower.class.getName() + ".USER")
                .hasMessageContaining(CaseUpper.class.getName() + ".SHOUTED");
    }

    // Pins REFERENCE-FAILURE-3
    @Test
    @DisplayName("a null key fails naming the constant")
    void nullKeyFails() {
        assertThatThrownBy(() -> ReferenceCatalog.of(List.of(NullKey.class)))
                .isInstanceOf(KekropReferenceException.class)
                .hasMessageContaining(NullKey.class.getName() + ".BAD")
                .hasMessageContaining("null key()");
    }

    // Pins REFERENCE-FAILURE-7
    @Test
    @DisplayName("an enum implementing only KekropReference itself has no collection to join")
    void directOnlyFails() {
        assertThatThrownBy(() -> ReferenceCatalog.of(List.of(DirectOnly.class)))
                .isInstanceOf(KekropReferenceException.class)
                .hasMessageContaining(DirectOnly.class.getName())
                .hasMessageContaining("directly and no interface extending it")
                .hasMessageContaining(
                        "the collection is identified by such an application interface")
                .hasMessageContaining("so there is none to register it under");
    }

    // Pins REFERENCE-FAILURE-5
    @Test
    @DisplayName("a registered class that is not an enum fails naming it")
    void notAnEnumFails() {
        assertThatThrownBy(() -> ReferenceCatalog.of(List.of(String.class)))
                .isInstanceOf(KekropReferenceException.class)
                .hasMessageContaining(String.class.getName())
                .hasMessageContaining("not an enum class")
                .hasMessageContaining("@ReferenceData applies to enums only");
    }

    // Pins REFERENCE-FAILURE-6
    @Test
    @DisplayName("a registered enum that does not implement KekropReference fails naming it")
    void notReferenceFails() {
        assertThatThrownBy(() -> ReferenceCatalog.of(List.of(NotReference.class)))
                .isInstanceOf(KekropReferenceException.class)
                .hasMessageContaining(NotReference.class.getName())
                .hasMessageContaining("does not implement " + KekropReference.class.getName())
                .hasMessageContaining("directly or through an application interface");
    }

    // Pins REFERENCE-FAILURE-4
    @Test
    @DisplayName(
            "keys of unrelated types in one collection fail with a named message and the ClassCastException as cause")
    void mixedKeyTypesFail() {
        // Classes are processed in name order, so MixedInt registers first and MixedString.S is the
        // clash.
        assertThatThrownBy(() -> ReferenceCatalog.of(List.of(MixedString.class, MixedInt.class)))
                .isInstanceOf(KekropReferenceException.class)
                .hasMessageContaining("mixes keys of unrelated types")
                .hasMessageContaining(Mixed.class.getName())
                .hasMessageContaining("'s'")
                .hasMessageContaining(MixedString.class.getName() + ".S")
                .hasCauseInstanceOf(ClassCastException.class);
    }

    @Test
    @DisplayName("an empty catalog serves empty collections")
    void emptyCatalog() {
        ReferenceCatalog catalog = ReferenceCatalog.of(List.of());

        assertThat(catalog.all(Dup.class)).isEmpty();
        assertThat(catalog.get(Dup.class, "x")).isNull();
    }
}
