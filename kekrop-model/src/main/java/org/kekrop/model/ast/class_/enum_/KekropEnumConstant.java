package org.kekrop.model.ast.class_.enum_;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.expression.list.ReadOnlyKekropExpressionList;

/**
 * A constant of an enumeration: its name, constructor arguments, optional constant-specific body and own
 * annotations.
 *
 * <p>Immutable once built by {@link KekropEnumConstantBuilder}: every collection it publishes is a sealed
 * ReadOnly view. A constant read from a class file carries only its name and its annotations, since the
 * constructor call and the body live in method code the read side does not decode.
 */
public final class KekropEnumConstant {
    /**
     * The name of the constant.
     */
    @NotNull private final String name;

    /**
     * The list of arguments passed to the constructor.
     */
    @NotNull private final ReadOnlyKekropExpressionList arguments;

    /**
     * The body of the constant (for anonymous internal classes).
     */
    @Nullable private final KekropClass<?> body;

    /**
     * The annotations declared on the constant itself, sealed; empty when it carries none.
     */
    @NotNull private final ReadOnlyKekropAnnotationMap annotationMap;

    /**
     * Constructs a constant from already-validated parts; package-private so that only
     * {@link KekropEnumConstantBuilder} can create one, after it has checked the name and sealed the
     * collections.
     *
     * @param name          the name of the constant, never {@code null}
     * @param arguments     the constructor arguments, sealed, never {@code null}
     * @param body          the constant-specific body, or {@code null} when it has none
     * @param annotationMap the annotations of the constant, sealed, never {@code null}
     */
    KekropEnumConstant(
            @NotNull String name,
            @NotNull ReadOnlyKekropExpressionList arguments,
            @Nullable KekropClass<?> body,
            @NotNull ReadOnlyKekropAnnotationMap annotationMap) {
        this.name = name;
        this.arguments = arguments;
        this.body = body;
        this.annotationMap = annotationMap;
    }

    /**
     * Returns the name of the constant.
     *
     * @return the constant name
     */
    @NotNull
    public String getName() {
        return name;
    }

    /**
     * Returns a read-only view of the constructor arguments.
     *
     * @return the list of arguments
     */
    @NotNull
    public ReadOnlyKekropExpressionList getArguments() {
        return arguments;
    }

    /**
     * Returns the body of the constant, if any.
     *
     * @return the body class, or {@code null} if none
     */
    @Nullable
    public KekropClass<?> getBody() {
        return body;
    }

    /**
     * Returns the annotations declared on the constant itself (not those of the enum type), for example
     * the code annotation that gives the constant its wire code.
     *
     * @return a ReadOnly view, sealed, never {@code null}; empty when the constant carries no annotation
     */
    @NotNull
    public ReadOnlyKekropAnnotationMap getAnnotationMap() {
        return annotationMap;
    }
}
