package org.kekrop.engine.e7;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * The creating handler for the new-class end-to-end oracle: it owns {@link FeatureA} (so it fires on
 * the <i>handled</i> trigger class) but, instead of editing that class, creates a brand-new class from
 * scratch through the public {@link Context#createClass(String)} surface and builds
 * {@code public static int generated() { return 4242; }} on it, entirely as model AST.
 * <p>
 * The new class is born <b>changed</b> (the act of {@code createClass} registers a changed entry — no
 * {@code editClass()} is involved) and carries <b>no original bytes</b> (a from-scratch class has no opaque
 * body), so the engine writes it back via the {@code write(model, null, resolver)} path, creating its
 * package folder under {@code classesDir} first. The generated method is {@code static} on purpose: a
 * from-scratch class has no constructor, so the execution oracle invokes it without instantiating the class.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class NewClassHandler implements Handler {

    /** The qualified name of the brand-new class this handler creates; its {@code .class} lands under it. */
    @NotNull public static final String GENERATED_QNAME = "org.kekrop.engine.e7.Generated";

    /** The name of the method this handler builds on the new class; the oracle asserts its presence. */
    @NotNull public static final String METHOD_NAME = "generated";

    /** The constant the generated static method returns; the reload oracle asserts exactly this value. */
    public static final int VALUE = 4242;

    public NewClassHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureA.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        // Create the brand-new class from scratch; the returned builder IS the new class's builder.
        KekropPlainClassBuilder builder = ctx.createClass(GENERATED_QNAME);

        // Build `public static int generated() { return 4242; }` owned by the new class. The owning
        // class is
        // a snapshot of the builder so far (no method yet) — the same idiom the editing handlers
        // use, where
        // ownClass only supplies the owner's name to the body back-end.
        KekropPlainMethod method =
                new KekropPlainMethodBuilder(
                                METHOD_NAME,
                                new KekropReturnTypeBuilder(
                                                new KekropSimpleTypeBuilder()
                                                        .withType(SimpleTypeEnum.INT)
                                                        .build())
                                        .build())
                        .withOwnClass(builder.build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new IntLiteralExpressionBuilder()
                                                        .withValue(VALUE)
                                                        .build())
                                        .build())
                        .build();

        builder.withMethod(method);
    }
}
