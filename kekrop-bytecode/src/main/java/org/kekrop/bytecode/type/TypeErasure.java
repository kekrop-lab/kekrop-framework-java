package org.kekrop.bytecode.type;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.record.KekropRecord;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayType;
import org.kekrop.model.ast.type.array.KekropArrayTypeBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.variable.KekropTypeVariable;
import org.kekrop.model.ast.typearg.KekropTypeArgument;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;

/**
 * The one erasure of a model type to what a descriptor names (BYTECODE-GENERICS-13): a type variable is its first
 * bound, through a bound that is itself a variable, and {@code java.lang.Object} where it declares none; an array
 * of one is the array of that erasure. Every other type is returned as is, since a descriptor drops type
 * arguments anyway.
 *
 * <p>A use of a variable in a read model carries no bound, so the declarations in scope are passed in, the nearest
 * first (a method's own parameters before its class's). A variable that no scope declares and whose own parameter
 * carries no bound is, in a read model, one of an enclosing class or method (BYTECODE-GENERICS-4): {@link #erase}
 * takes it for unbounded, {@link #eraseDeclared} answers that its erasure is unknown. Stateless and thread-safe.
 *
 * <p><strong>Not part of the published API</strong> — an internal building block of the translator.
 */
public final class TypeErasure {

    private static final KekropComplexType OBJECT =
            new KekropComplexTypeBuilder().withQName("java.lang.Object").build();

    private TypeErasure() {
        // Pure utility: no instances.
    }

    /**
     * The erasure of {@code type}.
     *
     * @param type   the type to erase
     * @param scopes the type-parameter declarations in scope, the nearest first; a variable is looked up by name
     *               and, when no scope declares it, by the declaration it references itself
     * @return the erased type
     * @throws BytecodeException if the bounds of a variable lead back to it
     */
    @NotNull
    public static KekropType erase(
            @NotNull KekropType type,
            @NotNull List<? extends Iterable<KekropTypeParameter>> scopes) {
        return Objects.requireNonNull(erase(type, scopes, false, new HashSet<>()));
    }

    /**
     * The erasure of {@code type} where nothing may be assumed about an undeclared variable, as in the
     * declaration of a member (BYTECODE-GENERICS-13).
     *
     * @param type   the type to erase
     * @param scopes the type-parameter declarations in scope, the nearest first
     * @return the erased type, or {@code null} when the type is, is an array of or is bounded by a variable that
     *         no scope declares and whose own parameter carries no bound
     * @throws BytecodeException if the bounds of a variable lead back to it
     */
    @Nullable
    public static KekropType eraseDeclared(
            @NotNull KekropType type,
            @NotNull List<? extends Iterable<KekropTypeParameter>> scopes) {
        return erase(type, scopes, true, new HashSet<>());
    }

    /**
     * The formal type parameters a class declares.
     *
     * @param type the class
     * @return its type parameters, empty for a kind that can declare none
     */
    @NotNull
    public static Iterable<KekropTypeParameter> typeParametersOf(@NotNull KekropClass<?> type) {
        return switch (type) {
            case KekropPlainClass plain -> plain.getTypeParameterList();
            case KekropRecord record -> record.getTypeParameterList();
            case KekropInterface face -> face.getTypeParameterList();
            default -> List.of();
        };
    }

    @Nullable
    private static KekropType erase(
            @NotNull KekropType type,
            @NotNull List<? extends Iterable<KekropTypeParameter>> scopes,
            boolean declaredOnly,
            @NotNull Set<KekropTypeParameter> seen) {
        if (type instanceof KekropArrayType array) {
            KekropType component = erase(array.getType(), scopes, declaredOnly, seen);
            return component == null
                    ? null
                    : new KekropArrayTypeBuilder().withType(component).build();
        }
        if (!(type instanceof KekropTypeVariable variable)) {
            return type;
        }
        KekropTypeParameter declaration = null;
        // A bound resolves from the scope that declares its variable outwards: a method's own name
        // does not reach into a bound of the class.
        List<? extends Iterable<KekropTypeParameter>> outward = scopes;
        for (int i = 0; declaration == null && i < scopes.size(); i++) {
            declaration = find(scopes.get(i), variable.getName());
            outward = scopes.subList(i, scopes.size());
        }
        if (declaration == null) {
            declaration = variable.getParameter();
            outward = scopes;
            if (declaredOnly && !declaration.getBounds().iterator().hasNext()) {
                return null;
            }
        }
        if (!seen.add(declaration)) {
            throw new BytecodeException(
                    "The bounds of type variable '" + variable.getName() + "' lead back to it");
        }
        for (KekropTypeArgument bound : declaration.getBounds()) {
            return erase(bound.getType(), outward, declaredOnly, seen);
        }
        return OBJECT;
    }

    @Nullable
    private static KekropTypeParameter find(
            @NotNull Iterable<KekropTypeParameter> parameters, @NotNull String name) {
        for (KekropTypeParameter parameter : parameters) {
            if (parameter.getName().equals(name)) {
                return parameter;
            }
        }
        return null;
    }
}
