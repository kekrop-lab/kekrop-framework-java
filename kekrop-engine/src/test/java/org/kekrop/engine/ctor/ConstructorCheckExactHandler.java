package org.kekrop.engine.ctor;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.null_.NullExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

/**
 * The editing handler for the "exact match" half of the write-back oracle: it owns
 * {@link ConstructorCheckFeature} and adds one instance method, built entirely as model AST, whose body
 * constructs a {@link MapConsumer} from a local declared as the exact type its (only) constructor
 * declares:
 * <pre>{@code
 * public MapConsumer exact() {
 *     Map<String, String> m = null;   // declared java.util.Map — exactly the real ctor param type
 *     return new MapConsumer(m);      // synthesises "(Ljava/util/Map;)V" — MapConsumer declares exactly this
 * }
 * }</pre>
 * The synthesised descriptor names the real constructor {@link MapConsumer} declares, so the wired
 * {@link org.kekrop.engine.ClasspathConstructorResolver} must confirm it and let the write proceed —
 * proving the check does not reject a legitimate construction.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class ConstructorCheckExactHandler implements Handler {

    /** The name of the generated method. */
    public static final String METHOD_NAME = "exact";

    public ConstructorCheckExactHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return ConstructorCheckFeature.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        KekropComplexType mapConsumerType = complexType(MapConsumer.class.getName());
        KekropComplexType mapType = complexType("java.util.Map");

        KekropLocalVariable local = new KekropLocalVariableBuilder("m", mapType).build();
        KekropStatement defineLocal =
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(local)
                        .withInitializer(new NullExpressionBuilder().build())
                        .build();

        KekropExpression creation =
                new NewExpressionBuilder()
                        .withType(mapConsumerType)
                        .withArgument(
                                new LocalVariableReferenceExpressionBuilder()
                                        .withLocalVariable(local)
                                        .build())
                        .build();

        KekropReturnType returnType = new KekropReturnTypeBuilder(mapConsumerType).build();
        KekropPlainMethod method =
                new KekropPlainMethodBuilder(METHOD_NAME, returnType)
                        .withOwnClass(ctx.currentClass())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(defineLocal)
                        .withStatement(
                                new ReturnStatementBuilder().withExpression(creation).build())
                        .build();

        ((KekropPlainClassBuilder) ctx.editClass()).withMethod(method);
    }

    private static KekropComplexType complexType(@NotNull String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }
}
