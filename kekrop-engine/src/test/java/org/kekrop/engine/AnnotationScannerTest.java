package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.engine.prefilter.FieldMarkedTarget;
import org.kekrop.engine.prefilter.FieldMarker;

/**
 * Oracle for the {@code AnnotationScanner}: the cheap, model-free pre-filter that decides
 * whether a class carries any handled annotation, so the engine builds the full model only for selected
 * classes.
 * <p>
 * The scanner depends only on a literal set of handled-annotation fully-qualified names plus a stateless
 * {@code AnnotationProbe} (not on {@code HandlerChain}), so it is unit-tested here on <b>literal name
 * sets</b> against real compiled-class bytes — no engine run, no handlers. The three Bucket-A invariants
 * the task pins are encoded:
 * <ul>
 *   <li>a handled annotation found on a <b>field</b> selects the class (the probe scans all declaration
 *       sites, so member-level presence is enough);</li>
 *   <li>an <b>unrelated</b> handled set does not select a class carrying a different annotation;</li>
 *   <li>an <b>empty</b> handled set selects nothing — with no handlers, no class is ever read.</li>
 * </ul>
 * The fixtures and assertions are written against the contract ({@code new AnnotationScanner(Set<String>)} +
 * {@code boolean carriesHandledAnnotation(byte[])}).
 */
@DisplayName("AnnotationScanner selects classes by handled-annotation name (probe pre-filter)")
class AnnotationScannerTest {

    // Pins ENGINE-PREFILTER-2.
    @Test
    @DisplayName("a handled annotation on a field selects the class")
    void handledAnnotationOnFieldSelectsTheClass() throws IOException {
        // Arrange: the handled set is exactly the field annotation's FQN; the class carries it on a
        // field
        // (no class-level annotation). The probe scans all declaration sites, so a field hit must
        // select.
        AnnotationScanner scanner =
                new AnnotationScanner(java.util.Set.of(FieldMarker.class.getName()));
        byte[] fieldMarked = compiledBytesOf(FieldMarkedTarget.class);

        // Act + Assert.
        assertThat(scanner.carriesHandledAnnotation(fieldMarked)).isTrue();
    }

    // Pins ENGINE-PREFILTER-2.
    @Test
    @DisplayName("an unrelated handled set does not select a class carrying a different annotation")
    void unrelatedHandledSetDoesNotSelectTheClass() throws IOException {
        // Arrange: the same field-marked class, but the handled set names a different annotation
        // only.
        AnnotationScanner scanner =
                new AnnotationScanner(
                        java.util.Set.of("org.kekrop.engine.prefilter.NotPresentMarker"));
        byte[] fieldMarked = compiledBytesOf(FieldMarkedTarget.class);

        // Act + Assert: nothing in the class matches the handled set, so it is not selected.
        assertThat(scanner.carriesHandledAnnotation(fieldMarked)).isFalse();
    }

    // Pins ENGINE-PREFILTER-3.
    // Pins FRAMEWORK-MATCHING-5
    @Test
    @DisplayName("an empty handled set selects nothing, even for an annotated class")
    void emptyHandledSetSelectsNothing() throws IOException {
        // Arrange: no handlers -> empty handled set. With nothing handled, no class is ever read.
        AnnotationScanner scanner = new AnnotationScanner(java.util.Set.of());
        byte[] fieldMarked = compiledBytesOf(FieldMarkedTarget.class);

        // Act + Assert: the empty intersection means the annotated class is still not selected.
        assertThat(scanner.carriesHandledAnnotation(fieldMarked)).isFalse();
    }

    // Pins ENGINE-PREFILTER-4.
    @Test
    @DisplayName(
            "the scanner takes a defensive copy: mutating the source set after construction is ignored")
    void defensiveCopyShieldsTheScannerFromLaterSourceMutation() throws IOException {
        // Arrange: a MUTABLE source set naming exactly the field annotation, used to build the
        // scanner.
        java.util.Set<String> source = new java.util.HashSet<>();
        source.add(FieldMarker.class.getName());
        AnnotationScanner scanner = new AnnotationScanner(source);
        byte[] fieldMarked = compiledBytesOf(FieldMarkedTarget.class);

        // Act: mutate the source AFTER construction — clear it entirely, then add an unrelated
        // name.
        source.clear();
        source.add("org.kekrop.engine.prefilter.NotPresentMarker");

        // Assert: the scanner's decision is unchanged — it copied the names, it does not alias the
        // source.
        assertThat(scanner.carriesHandledAnnotation(fieldMarked)).isTrue();
    }

    // --- Fixture helpers
    // ----------------------------------------------------------------------------

    /**
     * Reads the already-compiled {@code .class} bytes of {@code type} from the test classpath. The
     * scanner consumes raw class bytes, so this stages a real compiled class without invoking the
     * compiler at runtime (the engine module has no bytecode library on its test classpath to build bytes directly).
     */
    private static byte @NotNull [] compiledBytesOf(@NotNull Class<?> type) throws IOException {
        String resource = type.getName().replace('.', '/') + ".class";
        try (InputStream in =
                AnnotationScannerTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            return in.readAllBytes();
        }
    }
}
