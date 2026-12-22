package org.kekrop.engine;

import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.kekrop.bytecode.AnnotationProbe;

/**
 * The engine's cheap, model-free pre-filter: decides whether a class file carries any
 * <b>handled</b> annotation, so {@link KekropEngine} builds the full model only for the classes it
 * could actually act on.
 * <p>
 * It owns a stateless {@link AnnotationProbe} and the set of handled-annotation fully-qualified
 * names (the authoritative set is {@link HandlerChain#handledAnnotationNames()}). A class is selected
 * iff the annotation names the probe harvests intersect the handled set — matching is purely by
 * <b>name</b>, the engine never classloads the user's annotation (architecture invariant).
 * <p>
 * <b>Conservative by design.</b> The probe reports annotations at <i>every</i> declaration site
 * (class / field / method / parameter / record component), wider than {@code KekropEngine}'s
 * class-level handler matching. So this filter never produces a false skip: any class a handler could
 * match passes it. An empty handled set (no handlers) intersects nothing, so nothing is ever selected.
 */
public final class AnnotationScanner {

    @NotNull private final AnnotationProbe probe = new AnnotationProbe();

    @NotNull private final Set<String> handledAnnotationNames;

    /**
     * Builds a scanner over the given handled-annotation fully-qualified names.
     *
     * @param handledAnnotationNames the FQNs of the annotations the loaded handlers own (typically
     *                               {@link HandlerChain#handledAnnotationNames()}), never {@code null};
     *                               an empty set means nothing is ever selected. A defensive copy is
     *                               taken, so later mutation of the argument cannot affect the scanner.
     * @throws NullPointerException if {@code handledAnnotationNames} is {@code null}
     */
    public AnnotationScanner(@NotNull Set<String> handledAnnotationNames) {
        Objects.requireNonNull(handledAnnotationNames, "handledAnnotationNames");
        // Defensive copy: the scanner's decision must not change under the caller's feet, and the
        // probe-side intersection reads it on every class.
        this.handledAnnotationNames = Set.copyOf(handledAnnotationNames);
    }

    /**
     * Harvests the fully-qualified names of every annotation present anywhere in the class (a thin
     * delegate to {@link AnnotationProbe#annotationNames(byte[])}), so the engine scans the class
     * <b>once</b> and reuses the result for both selection ({@link #carriesHandledAnnotation(Set)}) and
     * the unhandled-trigger diagnostic — the cheap-path probe scan never runs twice.
     *
     * @param classBytes the raw bytes of one {@code .class} file, never {@code null}
     * @return the set of annotation FQNs present at any declaration site, empty if none, never {@code null}
     * @throws org.kekrop.bytecode.BytecodeException if the input is malformed (bad constant pool,
     *                                               unsupported version, or a structurally corrupt method
     *                                               body, ENGINE-PREFILTER-7); the caller surfaces this as
     *                                               a located failure
     * @throws NullPointerException                  if {@code classBytes} is {@code null}
     */
    @NotNull
    public Set<String> annotationNames(byte @NotNull [] classBytes) {
        Objects.requireNonNull(classBytes, "classBytes");
        return probe.annotationNames(classBytes);
    }

    /**
     * Reports whether any of the already-harvested annotation names is in the handled set, by
     * intersection — so a caller that has already scanned the class via {@link #annotationNames(byte[])}
     * decides selection without re-reading the bytes.
     *
     * @param names the annotation FQNs present on the class (typically from
     *              {@link #annotationNames(byte[])}), never {@code null}
     * @return {@code true} iff at least one of {@code names} is in the handled set; always {@code false}
     *         when the handled set is empty
     * @throws NullPointerException if {@code names} is {@code null}
     */
    public boolean carriesHandledAnnotation(@NotNull Set<String> names) {
        Objects.requireNonNull(names, "names");
        // disjoint == true means "no common element"; a handled annotation is present iff NOT
        // disjoint.
        return !Collections.disjoint(names, handledAnnotationNames);
    }

    /**
     * Reports whether the class carries any handled annotation, at any declaration site. Convenience
     * overload that scans then intersects in one call; equivalent to
     * {@code carriesHandledAnnotation(annotationNames(classBytes))}.
     *
     * @param classBytes the raw bytes of one {@code .class} file, never {@code null}
     * @return {@code true} iff at least one annotation present anywhere in the class is in the handled
     *         set; always {@code false} when the handled set is empty
     * @throws org.kekrop.bytecode.BytecodeException if the input is malformed (bad constant pool,
     *                                               unsupported version, or a structurally corrupt method
     *                                               body, ENGINE-PREFILTER-7); the caller surfaces this as
     *                                               a located failure
     * @throws NullPointerException                  if {@code classBytes} is {@code null}
     */
    public boolean carriesHandledAnnotation(byte @NotNull [] classBytes) {
        Objects.requireNonNull(classBytes, "classBytes");
        return carriesHandledAnnotation(annotationNames(classBytes));
    }
}
