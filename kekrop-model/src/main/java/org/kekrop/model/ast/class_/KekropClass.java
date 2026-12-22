package org.kekrop.model.ast.class_;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.class_.list.ReadOnlyKekropPermittedSubclassList;
import org.kekrop.model.ast.class_.map.ReadOnlyKekropClassMap;
import org.kekrop.model.ast.field.KekropField;
import org.kekrop.model.ast.field.list.KekropFieldList;
import org.kekrop.model.ast.field.list.ReadOnlyKekropFieldList;
import org.kekrop.model.ast.field.map.ReadOnlyKekropFieldMap;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.method.KekropMethod;
import org.kekrop.model.ast.method.list.KekropMethodList;
import org.kekrop.model.ast.method.list.ReadOnlyKekropMethodList;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.module.module.KekropModule;
import org.kekrop.model.ast.type.complex.KekropComplexType;

/**
 * Abstract class representing a Java class and its structure in the Kekrop framework.
 *
 * @param <M> the type of methods contained in this class
 */
public abstract class KekropClass<M extends KekropMethod> {
    /**
     * The fully qualified name of the class (e.g., "com.example.MyClass").
     */
    @NotNull private final String qName;

    /**
     * The list of modifiers for the class.
     */
    @NotNull private final ReadOnlyKekropModifierList modifierList;

    /**
     * The list of methods in the class.
     */
    @NotNull private final ReadOnlyKekropMethodList<M> methodList;

    /**
     * The complex type representation of this class.
     */
    @NotNull private final KekropComplexType type;

    /**
     * The map of annotations for the class.
     */
    @NotNull private final ReadOnlyKekropAnnotationMap annotationMap;

    /**
     * The map of fields declared in the class.
     */
    @NotNull private final ReadOnlyKekropFieldMap<? extends KekropField> fieldMap;

    /**
     * The class that declares this class, if any (for nested classes).
     */
    @Nullable private final KekropClass<?> declaringClass;

    /**
     * The map of nested classes within this class.
     */
    @NotNull private final ReadOnlyKekropClassMap nestedClassMap;

    /**
     * The list of permitted subclasses for a sealed class or interface.
     */
    @NotNull private final ReadOnlyKekropPermittedSubclassList permittedSubclassList;

    /**
     * The module that contains this class.
     */
    @Nullable private final KekropModule module;

    /**
     * Constructs a new {@code KekropClass} with the specified properties.
     *
     * @param type           the complex type of the class
     * @param modifierList   the list of modifiers for the class
     * @param methodList     the list of methods in the class
     * @param annotationMap  the map of annotations for the class
     * @param fieldMap       the map of fields declared in the class
     * @param declaringClass         the class that declares this class (can be null)
     * @param nestedClassMap         the map of nested classes
     * @param permittedSubclassList the list of permitted subclasses
     * @param module         the module that contains this class (can be null)
     */
    protected KekropClass(
            @NotNull KekropComplexType type,
            @NotNull ReadOnlyKekropModifierList modifierList,
            @NotNull ReadOnlyKekropMethodList<M> methodList,
            @NotNull ReadOnlyKekropAnnotationMap annotationMap,
            @NotNull ReadOnlyKekropFieldMap<? extends KekropField> fieldMap,
            @Nullable KekropClass<?> declaringClass,
            @NotNull ReadOnlyKekropClassMap nestedClassMap,
            @NotNull ReadOnlyKekropPermittedSubclassList permittedSubclassList,
            @Nullable KekropModule module) {
        this.type = type;
        this.qName = type.getName();
        this.modifierList = modifierList;
        this.methodList = methodList;
        this.annotationMap = annotationMap;
        this.fieldMap = fieldMap;
        this.declaringClass = declaringClass;
        this.nestedClassMap = nestedClassMap;
        this.permittedSubclassList = permittedSubclassList;
        this.module = module;
    }

    /**
     * Creates a builder for modifying or replicating this class.
     *
     * @return a new builder instance for this class
     */
    @NotNull
    public abstract KekropClassBuilder<?, ?, ?> createBuilder();

    /**
     * Searches for a named method with the specified parameter list.
     * <p>
     * Only elements that are {@link KekropPlainMethod} are considered: constructors,
     * initializers, and other non-plain method kinds carry no name/parameter signature
     * to match against and are skipped. As a consequence, class types whose method list
     * never contains a {@code KekropPlainMethod} (e.g. a record's synthesized members)
     * will always yield {@code null} from this lookup.
     *
     * @param methodName    the name of the method
     * @param parameterList the list of parameters for the method
     * @return the matching plain method, or {@code null} if no such method exists
     */
    @Nullable
    public M getMethod(
            @NotNull String methodName,
            @NotNull ReadOnlyKekropFieldList<KekropMethodParameter> parameterList) {
        for (M method : methodList) {
            if (method instanceof KekropPlainMethod plainMethod) {
                if (plainMethod.getName().equals(methodName)
                        && plainMethod.getParameterList().equals(parameterList)) {
                    return method;
                }
            }
        }
        return null;
    }

    /**
     * Returns a read-only view of the class's annotations.
     *
     * @return the map of annotations
     */
    @NotNull
    public ReadOnlyKekropAnnotationMap getAnnotationMap() {
        return annotationMap;
    }

    /**
     * Checks if the class has an annotation of the specified type.
     *
     * @param annotationType the type of the annotation to check for
     * @return {@code true} if the annotation is present, {@code false} otherwise
     */
    public boolean hasAnnotation(@NotNull KekropComplexType annotationType) {
        return annotationMap.get(annotationType) != null;
    }

    /**
     * Returns a read-only view of the class's modifiers.
     *
     * @return the list of modifiers
     */
    @NotNull
    public ReadOnlyKekropModifierList getModifierList() {
        return modifierList;
    }

    /**
     * Returns the class that declares this class, if any.
     *
     * @return the declaring class, or {@code null} if this is a top-level class
     */
    @Nullable
    public KekropClass<?> getDeclaringClass() {
        return declaringClass;
    }

    /**
     * Returns a read-only view of the nested classes within this class.
     *
     * @return the map of nested classes
     */
    @NotNull
    public ReadOnlyKekropClassMap getNestedClassMap() {
        return nestedClassMap;
    }

    /**
     * Returns the module that contains this class.
     *
     * @return the module, or {@code null} if the class is not in a module
     */
    @Nullable
    public KekropModule getModule() {
        return module;
    }

    /**
     * Returns the fully qualified name of the class.
     *
     * @return the class name
     */
    @NotNull
    public String getQName() {
        return qName;
    }

    /**
     * Returns the list of permitted subclasses for a sealed class or interface.
     *
     * @return the list of permitted subclasses
     */
    @NotNull
    public ReadOnlyKekropPermittedSubclassList getPermittedSubclassList() {
        return permittedSubclassList;
    }

    /**
     * Returns the complex type representation of this class.
     *
     * @return the class type
     */
    @NotNull
    public KekropComplexType getType() {
        return type;
    }

    /**
     * Returns a read-only view of the fields declared in this class.
     *
     * @return the map of fields
     */
    @NotNull
    public ReadOnlyKekropFieldMap<? extends KekropField> getFieldMap() {
        return fieldMap;
    }

    /**
     * Returns a read-only view of the fields declared in this class.
     *
     * @return the list of fields
     */
    @NotNull
    public ReadOnlyKekropFieldList<? extends KekropField> getDeclaredFields() {
        // Derived on demand from the field map to avoid materializing a redundant list
        // in memory on every class construction (including intermediate Builder states).
        if (fieldMap.isEmpty()) {
            return KekropFieldList.empty();
        }
        // Seal the derived snapshot so a caller cannot downcast this published ReadOnly* view
        // back to its mutable type, honoring the seal-everywhere immutability contract.
        KekropFieldList<? extends KekropField> declaredFields =
                KekropFieldList.copyOf(fieldMap.values());
        declaredFields.seal();
        return declaredFields;
    }

    /**
     * Returns all methods that are annotated with the specified annotation type.
     *
     * @param annotationType the type of the annotation to search for
     * @return a list of matching methods
     */
    @NotNull
    public ReadOnlyKekropMethodList<M> getAnnotatedMethods(
            @NotNull KekropComplexType annotationType) {
        if (methodList.isEmpty()) {
            return ReadOnlyKekropMethodList.empty();
        }

        KekropMethodList<M> result = KekropMethodList.of();
        for (M method : methodList) {
            if (method.hasAnnotation(annotationType)) {
                result.add(method);
            }
        }

        // Avoid leaking a freshly allocated empty list for the common no-match case;
        // honor the shared singleton-empty contract instead.
        if (result.isEmpty()) {
            return ReadOnlyKekropMethodList.empty();
        }
        // Seal the derived snapshot so a caller cannot downcast this published ReadOnly* view
        // back to its mutable type, honoring the seal-everywhere immutability contract.
        result.seal();
        return result;
    }

    /**
     * Returns a read-only view of the methods declared in this class.
     *
     * @return the list of declared methods
     */
    @NotNull
    public ReadOnlyKekropMethodList<M> getDeclaredMethods() {
        return methodList;
    }

    /**
     * Class identity is intentionally the fully qualified name alone: two classes with the same
     * {@code qName} are considered equal regardless of their members, modifiers or annotations.
     * As a consequence, structurally different classes that share a qualified name collide in any
     * {@link java.util.Set} or {@link java.util.Map} keyed by {@code KekropClass}. This mirrors the
     * JVM's "one type per fully qualified name" rule and is relied on by caches that group nodes by
     * logical type identity.
     */
    @Override
    public boolean equals(Object o) {
        if (o == null || getClass() != o.getClass()) return false;
        KekropClass<?> that = (KekropClass<?>) o;
        return Objects.equals(qName, that.qName);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(qName);
    }
}
