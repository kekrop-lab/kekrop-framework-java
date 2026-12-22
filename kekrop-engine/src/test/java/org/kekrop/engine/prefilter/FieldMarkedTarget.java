package org.kekrop.engine.prefilter;

/**
 * A fixture for the {@code AnnotationScanner} unit tests: a class whose <b>field</b> carries
 * {@link FieldMarker}, with <b>no</b> class-level annotation. Its compiled bytes let a scanner test
 * prove that a handled annotation found only on a member still selects the class (the probe scans all
 * declaration sites, not just the type), and — when the scanner is built with an unrelated or empty
 * handled set — that the same bytes are correctly <b>not</b> selected.
 * <p>
 * The field is non-{@code private} and unused on purpose; the class exists only to be read as bytes by
 * {@code AnnotationProbe} via the scanner, never instantiated.
 */
public class FieldMarkedTarget {

    // Read only as compiled bytes by the annotation scanner under test; never referenced from Java
    // (see class Javadoc).
    @SuppressWarnings("unused")
    @FieldMarker
    int markedField;
}
