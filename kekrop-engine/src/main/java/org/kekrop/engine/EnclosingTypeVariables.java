package org.kekrop.engine;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.bytecode.type.TypeErasure;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.cast.CastExpressionBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.variable.KekropTypeVariable;
import org.kekrop.model.ast.type.wildcard.KekropWildcardType;
import org.kekrop.model.ast.typearg.KekropTypeArgument;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;
import org.kekrop.model.ast.typeparam.KekropTypeParameterBuilder;

/**
 * The type variables a desugared satellite takes over from the class and method around it (ENGINE-DESUGAR-5): it
 * declares each one its supertype and members name, without its bounds. So they erase to {@code java.lang.Object}
 * there, which is what a member called through the supertype needs, no bridge being generated
 * (BYTECODE-BRIDGES-12).
 */
final class EnclosingTypeVariables {

    private EnclosingTypeVariables() {}

    /**
     * The type parameters visible in a method's body, a method's own hiding the class's of the same name.
     *
     * @param owner  the method's class
     * @param method the method
     * @return the visible parameters, the class's first
     */
    @NotNull
    static List<KekropTypeParameter> visibleIn(
            @NotNull KekropPlainClass owner, @NotNull KekropPlainMethod method) {
        Map<String, KekropTypeParameter> visible = new LinkedHashMap<>();
        owner.getTypeParameterList().forEach(p -> visible.put(p.getName(), p));
        method.getTypeParameterList().forEach(p -> visible.put(p.getName(), p));
        return List.copyOf(visible.values());
    }

    /**
     * Declares on {@code satellite}, without bounds, those of {@code enclosing} that its supertypes, fields or
     * methods name.
     *
     * @param satellite the satellite, with all its members
     * @param enclosing the visible type parameters of the enclosing method and class
     */
    static void declareNamed(
            @NotNull KekropPlainClassBuilder satellite,
            @NotNull List<KekropTypeParameter> enclosing) {
        if (enclosing.isEmpty()) {
            return;
        }
        KekropPlainClass built = satellite.build();
        Set<String> named = new HashSet<>();
        collect(built.getSuperClassType(), Set.of(), named);
        built.getInterfaceList().forEach(type -> collect(type, Set.of(), named));
        for (KekropClassField field : built.getFieldMap().values()) {
            collect(field.getType(), Set.of(), named);
        }
        for (KekropPlainMethod method : built.getDeclaredMethods()) {
            Set<String> own = new HashSet<>();
            method.getTypeParameterList().forEach(p -> own.add(p.getName()));
            for (KekropTypeParameter parameter : method.getTypeParameterList()) {
                for (KekropTypeArgument bound : parameter.getBounds()) {
                    collect(bound.getType(), own, named);
                }
            }
            for (KekropMethodParameter parameter : method.getParameterList()) {
                collect(parameter.getType(), own, named);
            }
            collect(method.getReturnType().getType(), own, named);
        }
        for (KekropTypeParameter parameter : enclosing) {
            if (named.contains(parameter.getName())) {
                satellite.withTypeParameter(
                        new KekropTypeParameterBuilder(parameter.getName()).build());
            }
        }
    }

    /**
     * The argument that passes a captured value to the satellite's constructor. The enclosing method erases the
     * value's type by its bounds and the satellite does not, so a value whose type the satellite erases is cast to
     * that erasure: the constructor invocation then names the descriptor the satellite declares.
     *
     * @param value    the captured value, in the enclosing method
     * @param type     its type
     * @param declared the satellite's type parameters
     * @return {@code value}, cast where its type names a type variable
     */
    @NotNull
    static KekropExpression passedAs(
            @NotNull KekropExpression value,
            @NotNull KekropType type,
            @NotNull Iterable<KekropTypeParameter> declared) {
        KekropType erased = TypeErasure.erase(type, List.of(declared));
        return erased.equals(type)
                ? value
                : new CastExpressionBuilder().withType(erased).withExpression(value).build();
    }

    private static void collect(
            @Nullable KekropType type, @NotNull Set<String> hidden, @NotNull Set<String> named) {
        switch (type) {
            case KekropTypeVariable variable -> {
                if (!hidden.contains(variable.getName())) {
                    named.add(variable.getName());
                }
            }
            case KekropArrayType array -> collect(array.getType(), hidden, named);
            case KekropComplexType complex ->
                    complex.getArgumentList()
                            .forEach(argument -> collect(argument.getType(), hidden, named));
            case KekropWildcardType wildcard -> {
                // getBound() throws for an unbounded wildcard, so the kind is checked first.
                if (wildcard.getBoundType() != KekropWildcardType.BoundType.UNBOUNDED) {
                    collect(wildcard.getBound().getType(), hidden, named);
                }
            }
            case null, default -> {}
        }
    }
}
