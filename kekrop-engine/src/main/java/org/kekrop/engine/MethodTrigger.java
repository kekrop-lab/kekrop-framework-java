package org.kekrop.engine;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;

/**
 * An immutable pair handed to a handler for one <b>member-level trigger</b>: a declared method that
 * carried the running handler's annotation, together with the matched annotation instance on it.
 * <p>
 * The engine <b>selects</b> a handler when its annotation sits on a method rather than the
 * class; this type tells that already-selected handler <b>which</b> method triggered it and
 * lets it read that annotation's parameters. A handler reaches its triggers through
 * {@link Context#triggeringMethods()} — one {@code MethodTrigger} per annotated declared method, in
 * declaration order. The driving consumer is body-wrapping, which needs the method's
 * plain-method identity (name + params, via {@link #method()}) to locate and wrap the right method, and
 * the annotation instance (via {@link #annotation()}) to read its configuration.
 * <p>
 * A pure, immutable carrier (null-checked constructor, {@code get}-free accessors, like {@link EngineInput}):
 * it holds the two references it is given and adds no logic. The engine, not this type, owns the
 * annotation-name matching that decides which method is a trigger, so the model stays free of matching.
 * Both references are shared, not copied: the type is immutable only as far as the model types it holds are.
 */
public final class MethodTrigger {

    @NotNull private final KekropPlainMethod method;

    @NotNull private final KekropAnnotation annotation;

    /**
     * Creates a trigger pairing a declared method with the matched annotation instance on it.
     *
     * @param method     the declared plain method that carried the running handler's annotation, never
     *                   {@code null}
     * @param annotation the matched annotation instance on that method (its parameters are readable via
     *                   {@link KekropAnnotation#getValues()}), never {@code null}
     * @throws NullPointerException if either argument is {@code null} (fail-fast: a missing half of the
     *                              pair is a programming error, not a recoverable runtime condition)
     */
    public MethodTrigger(@NotNull KekropPlainMethod method, @NotNull KekropAnnotation annotation) {
        this.method = Objects.requireNonNull(method, "method");
        this.annotation = Objects.requireNonNull(annotation, "annotation");
    }

    /**
     * Returns the declared method that triggered the handler — the method carrying the handler's
     * annotation. Its plain-method identity (name + parameters) is what a handler uses to locate and act
     * on the method inside {@link Context#editClass()}.
     *
     * @return the triggering method, never {@code null}
     */
    @NotNull
    public KekropPlainMethod method() {
        return method;
    }

    /**
     * Returns the matched annotation instance found on {@link #method()} — the running handler's own
     * annotation, carrying its parameters (via {@link KekropAnnotation#getValues()}) so the handler can
     * read how the trigger was configured.
     *
     * @return the matched annotation instance, never {@code null}
     */
    @NotNull
    public KekropAnnotation annotation() {
        return annotation;
    }
}
