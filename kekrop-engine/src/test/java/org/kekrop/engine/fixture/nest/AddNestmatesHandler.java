package org.kekrop.engine.fixture.nest;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpressionBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.unparsed.UnparsedStatementBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Creates a class {@code <host>$Added} declaring each compiled host, without editing any host. The one
 * of {@link ClassHost} calls the host's private static method.
 */
public final class AddNestmatesHandler implements Handler {

    private static final String PACKAGE = "org.kekrop.engine.fixture.nest.";

    public AddNestmatesHandler() {}

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureA.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        KekropPlainClassBuilder caller = create(ctx, "ClassHost");
        KekropPlainMethod secret =
                new KekropPlainMethodBuilder(
                                "secret",
                                new KekropReturnTypeBuilder(
                                                new KekropSimpleTypeBuilder()
                                                        .withType(SimpleTypeEnum.INT)
                                                        .build())
                                        .build())
                        .withOwnClass(NestModels.stub(PACKAGE + "ClassHost"))
                        .withAccessLevel(AccessLevel.PRIVATE)
                        .withModifier(KekropModifier.STATIC)
                        .withStatement(new UnparsedStatementBuilder().build())
                        .build();
        caller.withMethod(
                NestModels.intMethod(
                        caller.build(),
                        "read",
                        true,
                        new MethodInvocationExpressionBuilder().withMethod(secret).build()));

        for (String host :
                new String[] {"InterfaceHost", "EnumHost", "RecordHost", "ClassHost$Member"}) {
            KekropPlainClassBuilder added = create(ctx, host);
            added.withMethod(
                    NestModels.intMethod(
                            added.build(),
                            "read",
                            true,
                            new IntLiteralExpressionBuilder().withValue(1).build()));
        }
    }

    @NotNull
    private static KekropPlainClassBuilder create(@NotNull Context ctx, @NotNull String host) {
        KekropPlainClassBuilder added = ctx.createClass(PACKAGE + host + "$Added");
        added.withDeclaringClass(NestModels.stub(PACKAGE + host));
        return added;
    }
}
