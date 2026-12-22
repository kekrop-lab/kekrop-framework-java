package org.kekrop.engine.relocate;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.this_.ThisExpressionBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Over a class that declares {@code join} and {@code changed}: wraps {@code join} by relocating its body,
 * adds a method {@code added} with the parameters of {@code join}, and replaces {@code changed} with a method
 * of the same name and one more parameter.
 */
public final class RelocateVarargsHandler implements Handler {

    public RelocateVarargsHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return RelocateFeature.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        KekropPlainMethod join = find(ctx, "join");
        KekropPlainMethod changed = find(ctx, "changed");
        ctx.relocateBodyToHelper(join, "join$original");
        KekropPlainMethod helper = find(ctx, "join$original");

        MethodInvocationExpressionBuilder call =
                new MethodInvocationExpressionBuilder()
                        .withTarget(new ThisExpressionBuilder().build())
                        .withMethod(helper);
        for (KekropMethodParameter parameter : join.getParameterList()) {
            call.withArgument(
                    new MethodParameterReferenceExpressionBuilder()
                            .withMethodParameter(parameter)
                            .build());
        }
        KekropPlainMethodBuilder wrapper = method(ctx, "join", join.getReturnType());
        KekropPlainMethodBuilder added = method(ctx, "added", join.getReturnType());
        for (KekropMethodParameter parameter : join.getParameterList()) {
            wrapper.withParameter(parameter);
            added.withParameter(parameter);
        }
        wrapper.withStatement(new ReturnStatementBuilder().withExpression(call.build()).build());
        added.withStatement(constant("added"));

        KekropPlainMethodBuilder replacement = method(ctx, "changed", changed.getReturnType());
        for (KekropMethodParameter parameter : changed.getParameterList()) {
            replacement.withParameter(parameter);
        }
        replacement.withParameter(
                new KekropMethodParameterBuilder(
                                "extra",
                                new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build())
                        .build());
        replacement.withStatement(constant("changed"));

        KekropPlainClassBuilder builder = (KekropPlainClassBuilder) ctx.editClass();
        builder.withoutMethod(changed);
        builder.withMethod(wrapper.build());
        builder.withMethod(added.build());
        builder.withMethod(replacement.build());
    }

    @NotNull
    private static KekropPlainMethodBuilder method(
            @NotNull Context ctx, @NotNull String name, @NotNull KekropReturnType returnType) {
        return new KekropPlainMethodBuilder(name, returnType)
                .withOwnClass(ctx.currentClass())
                .withAccessLevel(AccessLevel.PUBLIC);
    }

    @NotNull
    private static KekropStatement constant(@NotNull String value) {
        return new ReturnStatementBuilder()
                .withExpression(new StringLiteralExpressionBuilder().withValue(value).build())
                .build();
    }

    @NotNull
    private static KekropPlainMethod find(@NotNull Context ctx, @NotNull String name) {
        for (KekropPlainMethod method :
                ((KekropPlainClass) ctx.currentClass()).getDeclaredMethods()) {
            if (method.getName().equals(name)) {
                return method;
            }
        }
        throw new IllegalStateException("test fixture invariant: no method '" + name + "'");
    }
}
