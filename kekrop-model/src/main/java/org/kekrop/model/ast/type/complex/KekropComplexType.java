package org.kekrop.model.ast.type.complex;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.typearg.list.KekropTypeArgumentList;
import org.kekrop.model.ast.typearg.list.ReadOnlyKekropTypeArgumentList;

/**
 * Represents a complex (reference) type with optional type arguments.
 */
public final class KekropComplexType extends KekropType {

    /**
     * Type arguments for this type (e.g., for {@code List<String>}).
     */
    @NotNull private final ReadOnlyKekropTypeArgumentList argumentList;

    /**
     * Constructs a new {@code KekropComplexType} with the specified qualified name, arguments and annotations.
     *
     * @param qName         the fully qualified name
     * @param argumentList  the type argument list
     * @param annotationMap the annotation map
     */
    KekropComplexType(
            @NotNull String qName,
            @NotNull ReadOnlyKekropTypeArgumentList argumentList,
            @NotNull ReadOnlyKekropAnnotationMap annotationMap) {
        super(qName, annotationMap);
        // Seal the defensive copy so a caller cannot downcast the published ReadOnly view back
        // to KekropTypeArgumentList and mutate this immutable type node.
        KekropTypeArgumentList arguments = KekropTypeArgumentList.copyOf(argumentList);
        arguments.seal();
        this.argumentList = arguments;
    }

    /**
     * Best-effort resolution of the {@link Class} for this type's qualified name using the
     * defining classloader of the framework ({@code KekropComplexType}'s own loader), as
     * {@link Class#forName(String)} resolves against the caller class's classloader.
     * <p>
     * For a code-generation DSL the modeled type frequently does not yet exist on the generator's
     * classpath (it is the very type being generated), so this overload is only valid for types
     * already visible to the framework's loader. When a specific loader is available (e.g. the
     * thread context classloader), prefer {@link #getTypedClass(ClassLoader)}.
     *
     * @return the {@link Class} instance
     * @throws ClassNotFoundException if the class cannot be found by the framework's classloader
     */
    @NotNull
    public Class<?> getTypedClass() throws ClassNotFoundException {
        return Class.forName(this.getName());
    }

    /**
     * Resolves the {@link Class} for this type's qualified name using the supplied classloader.
     *
     * @param classLoader the classloader to resolve the type against
     * @return the {@link Class} instance
     * @throws ClassNotFoundException if the class cannot be found by the given classloader
     */
    @NotNull
    public Class<?> getTypedClass(@NotNull ClassLoader classLoader) throws ClassNotFoundException {
        return Class.forName(this.getName(), true, classLoader);
    }

    /**
     * Returns the list of type arguments.
     *
     * @return the type argument list
     */
    @NotNull
    public ReadOnlyKekropTypeArgumentList getArgumentList() {
        return argumentList;
    }

    /**
     * Two complex types are equal only if they share the same qualified name,
     * annotations (per {@link KekropType#equals}) and the exact same type arguments.
     * Without comparing {@code argumentList}, distinct generic instantiations such as
     * {@code List<String>} and {@code List<Integer>} would be conflated, corrupting
     * annotation-map keys and method-signature comparison.
     * <p>
     * Equality and {@link #hashCode()} delegate to the content-only equality of the underlying
     * {@code Kekrop*} collection(s), which intentionally ignores each collection's concrete kind
     * (see {@code KekropList}/{@code KekropMap}). Two otherwise-identical nodes whose collections
     * differ only in <em>kind</em>, not contents, can therefore collide; avoid relying on
     * cross-kind distinctness when using this node as a {@code Set} element or {@code Map} key.
     */
    @Override
    public boolean equals(Object o) {
        if (!super.equals(o)) {
            return false;
        }
        KekropComplexType that = (KekropComplexType) o;
        return Objects.equals(argumentList, that.argumentList);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), argumentList);
    }
}
