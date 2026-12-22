package org.kekrop.engine.e5;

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
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * The editing handler for the single-level end-to-end neighbor oracle: it owns {@link FeatureA}
 * (so it fires on the <i>handled</i> class), but instead of editing that class it reaches a fixed
 * <b>neighbor</b> ({@code org.kekrop.engine.e5.Outer$Inner}) through the public {@link Context} surface
 * and adds {@code public int reached() { return 7; }} to it, built entirely as model AST.
 * <p>
 * This is the driving scenario exercised through a live {@link org.kekrop.engine.KekropEngine#run}:
 * the handler never calls {@code editClass()} (so the handled class stays untouched), and reaches the
 * neighbor only via {@code editNeighbor(qName)} / {@code neighbor(qName)}. The neighbor therefore enters
 * the run-scoped world <b>lazily, mid-pass, via the on-demand loader</b> (not via {@code enter}), and the
 * oracle proves it still lands in the changed set and is written back as valid, executable bytecode.
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class EditNeighborHandler implements Handler {

    /** The qualified name of the neighbor this handler reaches and edits ({@code Outer$Inner}). */
    @NotNull public static final String NEIGHBOR_QNAME = Outer.Inner.class.getName();

    /** The name of the method this handler adds to the neighbor; the oracle asserts its presence. */
    public static final String METHOD_NAME = "reached";

    /** The constant the generated neighbor method returns; the reload oracle asserts exactly this value. */
    public static final int VALUE = 7;

    public EditNeighborHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureA.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        // Reach the neighbor by qName and build a method owned by the NEIGHBOR's model
        // (ctx.neighbor),
        // exactly as a handler reaching another class would.
        KekropPlainMethod method =
                new KekropPlainMethodBuilder(
                                METHOD_NAME,
                                new KekropReturnTypeBuilder(
                                                new KekropSimpleTypeBuilder()
                                                        .withType(SimpleTypeEnum.INT)
                                                        .build())
                                        .build())
                        .withOwnClass(ctx.neighbor(NEIGHBOR_QNAME))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new IntLiteralExpressionBuilder()
                                                        .withValue(VALUE)
                                                        .build())
                                        .build())
                        .build();

        // editNeighbor() alone does not mark the neighbor changed — the withMethod(...)
        // mutator call right below does. The cursor (the handled class) is never edited either way.
        ((KekropPlainClassBuilder) ctx.editNeighbor(NEIGHBOR_QNAME)).withMethod(method);
    }
}
