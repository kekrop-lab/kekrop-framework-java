package org.kekrop.bytecode.read;

import java.lang.classfile.Signature;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.bytecode.type.TypeMapper;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayTypeBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.variable.KekropTypeVariableBuilder;
import org.kekrop.model.ast.type.wildcard.KekropWildcardType.BoundType;
import org.kekrop.model.ast.type.wildcard.KekropWildcardTypeBuilder;
import org.kekrop.model.ast.typearg.KekropTypeArgument;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;
import org.kekrop.model.ast.typearg.list.KekropTypeArgumentList;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;
import org.kekrop.model.ast.typeparam.KekropTypeParameterBuilder;

/**
 * Read-side decoder of a {@code Signature} attribute into the model's generic shape: formal type
 * parameters ({@link KekropTypeParameter}), the generic superclass and the generic superinterfaces
 * ({@link KekropComplexType} carrying {@code argumentList} / {@link org.kekrop.model.ast.type.variable.KekropTypeVariable}
 * / {@link org.kekrop.model.ast.type.wildcard.KekropWildcardType}). Reusable read half of the
 * signature pair (BYTECODE-GENERICS-1); the class-, field- and method-signature paths share the same
 * type-tree walk.
 * <p>
 * The signature string is parsed by the Class-File API into a {@code ClassSignature}, {@code MethodSignature}
 * or {@code Signature} tree, which is then walked; a malformed signature is rejected by the parser and
 * surfaces as a {@link BytecodeException}.
 * <p>
 * <strong>Two-phase resolution (BYTECODE-GENERICS-3, rule 1).</strong> The parsed tree names a use of
 * {@code T} only by its identifier ({@code Signature.TypeVarSig}) while
 * {@link org.kekrop.model.ast.type.variable.KekropTypeVariable} references the declaring
 * {@link KekropTypeParameter}. Because a bound may forward- or self-reference its own parameter
 * ({@code <T extends Comparable<T>>}), the reader makes <em>two</em> passes over the same parsed signature:
 * pass 1 collects every formal type-parameter name into a name-only {@link Scope}; pass 2 builds the
 * declarations / superclass / interfaces, resolving each type-variable use against that scope.
 * <p>
 * <strong>Name-only use sites (BYTECODE-GENERICS-4, rule 2).</strong> A {@code KekropTypeVariable} use carries a
 * name-only {@link KekropTypeParameter} (the scope placeholder, no bounds); the bounds live only on the
 * declaration in the returned {@link ClassSignature}. This keeps {@code <T extends Comparable<T>>} finite.
 * <p>
 * <strong>Implicit {@code java.lang.Object} class bound is dropped.</strong> An unbounded {@code <T>} is
 * {@code <T:Ljava/lang/Object;>} in bytecode; that sole {@code Object} class bound maps to an
 * <em>empty</em> bound list, so a read-built {@code <T>} equals a hand-built name-only parameter. Before
 * interface bounds it is kept, being the first bound (BYTECODE-GENERICS-13).
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the read pipeline.
 */
public final class SignatureModelReader {

    private static final String OBJECT_QNAME = "java.lang.Object";

    private SignatureModelReader() {
        // Pure utility: no instances.
    }

    /**
     * Decodes a class {@code Signature} attribute into its generic model parts.
     *
     * @param signature the class signature string (JVMS §4.7.9.1)
     * @return the decoded type parameters, superclass (nullable) and interfaces
     * @throws BytecodeException if the signature is malformed or references an unknown type variable
     */
    @NotNull
    public static ClassSignature readClassSignature(@NotNull String signature) {
        return readClassSignature(signature, false);
    }

    /**
     * {@link #readClassSignature(String)} for a class that may name a variable of an enclosing declaration.
     *
     * @param signature the class signature string
     * @param enclosed  whether the class is a member, local or anonymous class, where a name the signature does
     *                  not declare is a variable of an enclosing class or method (BYTECODE-GENERICS-3)
     * @return the decoded type parameters, superclass (nullable) and interfaces
     * @throws BytecodeException if the signature is malformed or references an unknown type variable
     */
    @NotNull
    public static ClassSignature readClassSignature(@NotNull String signature, boolean enclosed) {
        try {
            java.lang.classfile.ClassSignature parsed =
                    java.lang.classfile.ClassSignature.parseFrom(signature);
            Scope scope = new Scope(enclosed);
            // Pass 1: declare the names so a self-/forward-referencing bound can resolve them (rule
            // 1).
            for (Signature.TypeParam typeParam : parsed.typeParameters()) {
                scope.declare(typeParam.identifier());
            }
            // Pass 2: build the declarations, superclass and interfaces against the populated
            // scope.
            List<KekropTypeParameter> typeParameters =
                    typeParameters(parsed.typeParameters(), scope);
            KekropComplexType superClass = asComplex(type(parsed.superclassSignature(), scope));
            List<KekropComplexType> interfaces = new ArrayList<>();
            for (Signature.ClassTypeSig itf : parsed.superinterfaceSignatures()) {
                interfaces.add(asComplex(type(itf, scope)));
            }
            return new ClassSignature(
                    List.copyOf(typeParameters), superClass, List.copyOf(interfaces));
        } catch (BytecodeException e) {
            throw e;
        } catch (RuntimeException e) {
            // Surface any lower-level parsing/model error as the facade's single failure type.
            throw new BytecodeException("Malformed generic class signature: " + signature, e);
        }
    }

    /**
     * Decodes a single {@code FieldTypeSignature} (a field's or any node's generic type) into a model
     * type, resolving every type-variable use against the given scope. A field declares no type
     * parameters of its own, but its type may reference the ENCLOSING class's type parameters
     * ({@code class Box<T> { T value; }} → field signature {@code TT;}); the caller therefore passes the
     * enclosing class's formal type-parameter names (BYTECODE-GENERICS-1).
     *
     * @param signature         the field/type signature (a single {@code FieldTypeSignature})
     * @param typeVariableNames the in-scope type-variable names (the enclosing class's type parameters)
     * @return the decoded model type
     * @throws BytecodeException if the signature is malformed or references an unknown type variable
     */
    @NotNull
    public static KekropType readTypeSignature(
            @NotNull String signature, @NotNull Iterable<String> typeVariableNames) {
        return readTypeSignature(signature, typeVariableNames, false);
    }

    /**
     * {@link #readTypeSignature(String, Iterable)} for a member of a class that may name a variable of an
     * enclosing declaration.
     *
     * @param signature         the field/type signature
     * @param typeVariableNames the class's type-variable names
     * @param enclosed          whether the class is a member, local or anonymous class, where any other name is a
     *                          variable of an enclosing class or method (BYTECODE-GENERICS-3)
     * @return the decoded model type
     * @throws BytecodeException if the signature is malformed or references an unknown type variable
     */
    @NotNull
    public static KekropType readTypeSignature(
            @NotNull String signature,
            @NotNull Iterable<String> typeVariableNames,
            boolean enclosed) {
        try {
            Scope scope = new Scope(enclosed);
            for (String name : typeVariableNames) {
                scope.declare(name);
            }
            return type(Signature.parseFrom(signature), scope);
        } catch (BytecodeException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new BytecodeException("Malformed field type signature: " + signature, e);
        }
    }

    /**
     * Decodes a method {@code Signature} attribute ({@code [<formals>] (params) Result ^throws*}) into its
     * generic model parts (BYTECODE-GENERICS-1). A method introduces its OWN formal type parameters
     * <em>over</em> the enclosing class's, and its signature may reference both
     * ({@code interface Box<T> { <R> R map(R r, T t); }}). The read scope is therefore the enclosing
     * class's type-parameter names <em>plus</em> the method's own formal parameters, resolved two-phase
     * (BYTECODE-GENERICS-3, rule 1) exactly as the class signature: phase 1 declares every method formal name over
     * the class scope, phase 2 builds the declarations, parameter types, return type and {@code throws}.
     * <p>
     * <strong>{@code throws} is captured but not model-bound.</strong> The only generic {@code throws} form
     * is a type variable (exceptions cannot be parameterized), which {@code KekropThrowable} cannot
     * represent — a documented model gap. A method that throws a <em>concrete</em> exception keeps it in
     * the {@code Exceptions} attribute (erased), omitted from the signature, so it round-trips via the
     * BYTECODE-METHODS-3 path; the {@code throwsTypes} component is returned for contract fidelity but the
     * caller binds {@code throws} from the {@code Exceptions} attribute, not from here.
     *
     * @param signature the method signature string (JVMS §4.7.9.1)
     * @param classTypeVariableNames the enclosing class's in-scope type-parameter names
     * @return the decoded type parameters, parameter types, return type and {@code throws} types
     * @throws BytecodeException if the signature is malformed or references an unknown type variable
     */
    @NotNull
    public static MethodSignature readMethodSignature(
            @NotNull String signature, @NotNull Iterable<String> classTypeVariableNames) {
        return readMethodSignature(signature, classTypeVariableNames, false);
    }

    /**
     * {@link #readMethodSignature(String, Iterable)} for a method of a class that may name a variable of an
     * enclosing declaration.
     *
     * @param signature              the method signature string
     * @param classTypeVariableNames the class's type-parameter names
     * @param enclosed               whether the class is a member, local or anonymous class, where a name neither
     *                               the method nor the class declares is a variable of an enclosing class or method
     *                               (BYTECODE-GENERICS-3)
     * @return the decoded type parameters, parameter types, return type and {@code throws} types
     * @throws BytecodeException if the signature is malformed or references an unknown type variable
     */
    @NotNull
    public static MethodSignature readMethodSignature(
            @NotNull String signature,
            @NotNull Iterable<String> classTypeVariableNames,
            boolean enclosed) {
        try {
            java.lang.classfile.MethodSignature parsed =
                    java.lang.classfile.MethodSignature.parseFrom(signature);
            Scope scope = new Scope(enclosed);
            for (String name : classTypeVariableNames) {
                scope.declare(name);
            }
            // Pass 1: declare the method's own formal names over the class scope, so a
            // self-/forward-
            // referencing bound (or a parameter type) can resolve them (rule 1).
            for (Signature.TypeParam typeParam : parsed.typeParameters()) {
                scope.declare(typeParam.identifier());
            }
            // Pass 2: build the declarations, parameter types, return type and throws against the
            // scope.
            List<KekropTypeParameter> typeParameters =
                    typeParameters(parsed.typeParameters(), scope);
            List<KekropType> parameterTypes = new ArrayList<>();
            for (Signature argument : parsed.arguments()) {
                parameterTypes.add(type(argument, scope));
            }
            KekropType returnType = type(parsed.result(), scope);
            List<KekropType> throwsTypes = new ArrayList<>();
            for (Signature.ThrowableSig thrown : parsed.throwableSignatures()) {
                // Captured for contract fidelity; the caller binds throws from the Exceptions
                // attribute
                // (model gap BYTECODE-GENERICS-8).
                throwsTypes.add(type(thrown, scope));
            }
            return new MethodSignature(
                    List.copyOf(typeParameters),
                    List.copyOf(parameterTypes),
                    returnType,
                    List.copyOf(throwsTypes));
        } catch (BytecodeException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new BytecodeException("Malformed generic method signature: " + signature, e);
        }
    }

    /**
     * The parameter types of a constructor as its {@code Signature} gives them (BYTECODE-GENERICS-12). The erased
     * type stays where the signature lists fewer parameters than the descriptor, and for a parameter whose type
     * names a variable the class does not declare, the constructor's own included.
     *
     * @param signature              the constructor's signature
     * @param classTypeVariableNames the names of the class's type parameters
     * @param erased                 the parameter types of the descriptor
     * @return one type per parameter of the descriptor
     * @throws BytecodeException if the signature is malformed
     */
    @NotNull
    public static List<KekropType> readConstructorParameterTypes(
            @NotNull String signature,
            @NotNull List<String> classTypeVariableNames,
            @NotNull List<KekropType> erased) {
        java.lang.classfile.MethodSignature parsed;
        try {
            parsed = java.lang.classfile.MethodSignature.parseFrom(signature);
        } catch (RuntimeException e) {
            throw new BytecodeException("Malformed generic constructor signature: " + signature, e);
        }
        if (parsed.arguments().size() != erased.size()) {
            return erased;
        }
        // Strict: a name the class does not declare keeps the erased type (BYTECODE-GENERICS-12).
        Scope scope = new Scope(false);
        List<String> own =
                parsed.typeParameters().stream().map(Signature.TypeParam::identifier).toList();
        for (String name : classTypeVariableNames) {
            if (!own.contains(name)) {
                scope.declare(name);
            }
        }
        List<KekropType> types = new ArrayList<>();
        for (int i = 0; i < erased.size(); i++) {
            try {
                types.add(type(parsed.arguments().get(i), scope));
            } catch (BytecodeException e) {
                // A variable outside the class's scope has no model form here.
                types.add(erased.get(i));
            }
        }
        return types;
    }

    /**
     * Whether {@code type} is <em>not</em> the raw {@code java.lang.Object} — i.e. a real class bound
     * that must be kept rather than the implicit, droppable {@code Object} bound.
     */
    private static boolean isNotObject(@NotNull KekropType type) {
        return !(type instanceof KekropComplexType complex
                && complex.getName().equals(OBJECT_QNAME)
                && complex.getArgumentList().isEmpty());
    }

    /** A class type is required wherever a superclass / superinterface appears. */
    @NotNull
    private static KekropComplexType asComplex(@NotNull KekropType type) {
        if (type instanceof KekropComplexType complex) {
            return complex;
        }
        throw new BytecodeException(
                "Expected a class type in the class signature, got " + type.getClass().getName());
    }

    /**
     * The decoded generic parts of a class signature.
     *
     * @param typeParameters the class's formal type parameters, with bounds; empty if none
     * @param superClass     the generic superclass; declared nullable, but {@link #readClassSignature} always
     *                       supplies one (a class signature carries its superclass)
     * @param interfaces     the generic superinterfaces, in declaration order; empty if none
     */
    public record ClassSignature(
            @NotNull List<KekropTypeParameter> typeParameters,
            @Nullable KekropComplexType superClass,
            @NotNull List<KekropComplexType> interfaces) {}

    /**
     * The decoded generic parts of a method signature (BYTECODE-GENERICS-1): the method's own formal
     * type parameters (with bounds), the generic parameter types by position, the generic return type, and
     * the {@code throws} types. {@code throwsTypes} is captured for contract fidelity but is a model gap on
     * the bind side (see {@link #readMethodSignature}); the caller takes {@code throws} from the
     * {@code Exceptions} attribute instead.
     *
     * @param typeParameters the method's own formal type parameters, with bounds; empty if none
     * @param parameterTypes the generic parameter types, by position
     * @param returnType     the generic return type
     * @param throwsTypes    the generic {@code throws} types as the signature spells them; empty if none
     */
    public record MethodSignature(
            @NotNull List<KekropTypeParameter> typeParameters,
            @NotNull List<KekropType> parameterTypes,
            @NotNull KekropType returnType,
            @NotNull List<KekropType> throwsTypes) {}

    /** Name → name-only {@link KekropTypeParameter} placeholder, shared by both passes. */
    private static final class Scope {

        private final Map<String, KekropTypeParameter> byName = new LinkedHashMap<>();

        /** Whether an undeclared name is a variable of an enclosing declaration (BYTECODE-GENERICS-3). */
        private final boolean enclosed;

        Scope(boolean enclosed) {
            this.enclosed = enclosed;
        }

        void declare(@NotNull String name) {
            // Name-only placeholder (rule 2): a USE never carries bounds; only the declaration
            // does.
            byName.put(name, new KekropTypeParameterBuilder(name).build());
        }

        @NotNull
        KekropTypeParameter resolve(@NotNull String name) {
            KekropTypeParameter parameter = byName.get(name);
            if (parameter == null && enclosed) {
                declare(name);
                return byName.get(name);
            }
            if (parameter == null) {
                throw new BytecodeException("Type variable '" + name + "' is not in scope");
            }
            return parameter;
        }
    }

    /**
     * Builds the formal type-parameter declarations (with bounds) of a class or method signature. The
     * class bound comes first, then the interface bounds, as in the class file.
     */
    @NotNull
    private static List<KekropTypeParameter> typeParameters(
            @NotNull List<Signature.TypeParam> formals, @NotNull Scope scope) {
        List<KekropTypeParameter> result = new ArrayList<>();
        for (Signature.TypeParam formal : formals) {
            KekropTypeParameterBuilder builder =
                    new KekropTypeParameterBuilder(formal.identifier());
            List<Signature.RefTypeSig> bounds = new ArrayList<>();
            formal.classBound().ifPresent(bounds::add);
            bounds.addAll(formal.interfaceBounds());
            for (Signature.RefTypeSig bound : bounds) {
                KekropTypeArgument boundArgument =
                        new KekropTypeArgumentBuilder(type(bound, scope)).build();
                // Drop the implicit java.lang.Object class bound so an unbounded <T> round-trips to
                // empty bounds (BYTECODE-GENERICS-1). Before interface bounds it stays: it is the
                // first bound, which the variable erases to (BYTECODE-GENERICS-13).
                if (isNotObject(boundArgument.getType()) || bounds.size() > 1) {
                    builder.withBound(boundArgument);
                }
            }
            result.add(builder.build());
        }
        return result;
    }

    /** Builds the model type of one type position (a bound, a superclass/interface, a type argument or an array component). */
    @NotNull
    private static KekropType type(@NotNull Signature signature, @NotNull Scope scope) {
        return switch (signature) {
            // Terminal: a primitive (or void as a method result).
            case Signature.BaseTypeSig base ->
                    TypeMapper.fromDescriptor(String.valueOf(base.baseType()));
            // Terminal: a use of T resolves to the name-only scope placeholder (rule 2).
            case Signature.TypeVarSig variable ->
                    new KekropTypeVariableBuilder()
                            .withParameter(scope.resolve(variable.identifier()))
                            .build();
            case Signature.ArrayTypeSig array ->
                    new KekropArrayTypeBuilder()
                            .withType(type(array.componentSignature(), scope))
                            .build();
            case Signature.ClassTypeSig classType -> classType(classType, scope);
        };
    }

    @NotNull
    private static KekropComplexType classType(
            @NotNull Signature.ClassTypeSig classType, @NotNull Scope scope) {
        // The model has no place for the arguments of an outer level (B<String>.C): the nested
        // class carries its own only, and an unchanged member keeps its original Signature
        // (BYTECODE-GENERICS-1).
        List<KekropTypeArgument> arguments = new ArrayList<>();
        for (Signature.TypeArg argument : classType.typeArgs()) {
            arguments.add(argument(argument, scope));
        }
        return new KekropComplexTypeBuilder()
                .withQName(internalName(classType).replace('/', '.'))
                .withArgumentList(KekropTypeArgumentList.copyOf(arguments))
                .build();
    }

    /**
     * The binary name of a possibly nested class type: a nested generic type ({@code Outer<T>.Inner}) is
     * kept consistent as {@code Outer$Inner} so the top-level cases stay correct.
     */
    @NotNull
    private static String internalName(@NotNull Signature.ClassTypeSig classType) {
        return classType
                .outerType()
                .map(outer -> internalName(outer) + "$" + classType.className())
                .orElseGet(classType::className);
    }

    @NotNull
    private static KekropTypeArgument argument(
            @NotNull Signature.TypeArg argument, @NotNull Scope scope) {
        return switch (argument) {
            // Unbounded wildcard '*'.
            case Signature.TypeArg.Unbounded ignored ->
                    new KekropTypeArgumentBuilder(
                                    new KekropWildcardTypeBuilder()
                                            .withBoundType(BoundType.UNBOUNDED)
                                            .build())
                            .build();
            case Signature.TypeArg.Bounded bounded -> {
                KekropType bound = type(bounded.boundType(), scope);
                KekropType value =
                        switch (bounded.wildcardIndicator()) {
                            case EXTENDS ->
                                    new KekropWildcardTypeBuilder()
                                            .withBoundType(BoundType.EXTENDS)
                                            .withBound(new KekropTypeArgumentBuilder(bound).build())
                                            .build();
                            case SUPER ->
                                    new KekropWildcardTypeBuilder()
                                            .withBoundType(BoundType.SUPER)
                                            .withBound(new KekropTypeArgumentBuilder(bound).build())
                                            .build();
                            // NONE: an invariant argument is the bare type.
                            case NONE -> bound;
                        };
                yield new KekropTypeArgumentBuilder(value).build();
            }
        };
    }
}
