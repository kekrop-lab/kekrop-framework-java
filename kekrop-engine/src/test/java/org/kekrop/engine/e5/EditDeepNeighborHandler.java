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
 * The editing handler for the <b>deep-nesting</b> execution oracle: it owns {@link FeatureA} (so it
 * fires on the <i>handled</i> class), but instead of editing that class it reaches a fixed <b>three-level
 * deep</b> neighbor ({@code org.kekrop.engine.e5.Outer$Inner$Deep}) through the public {@link Context}
 * surface and adds {@code public int deepReached() { return 42; }} to it, built entirely as model AST.
 * <p>
 * This mirrors {@link EditNeighborHandler} (the single-level driver) but one nesting level deeper: the
 * deep neighbor carries no handled annotation, so it is never {@code enter}ed by the folder walk and enters
 * the run-scoped world <b>lazily, mid-pass, via the on-demand loader</b>. The oracle proves the flat loader
 * resolves arbitrary depth ({@code pkg.Outer$Inner$Deep} &rarr;
 * {@code classesDir/pkg/Outer$Inner$Deep.class}) with no extra recursion, and that only the edited deep
 * neighbor is written back — its parents ({@code Outer}, {@code Outer$Inner}), its sibling
 * ({@code Outer$Inner$Sibling}) and the handled class all stay byte-for-byte on disk. Public with a public
 * no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class EditDeepNeighborHandler implements Handler {

    /** The qualified name of the deep neighbor this handler reaches and edits ({@code Outer$Inner$Deep}). */
    @NotNull public static final String NEIGHBOR_QNAME = Outer.Inner.Deep.class.getName();

    /** The name of the method this handler adds to the deep neighbor; the oracle asserts its presence. */
    public static final String METHOD_NAME = "deepReached";

    /** The constant the generated deep-neighbor method returns; the reload oracle asserts exactly this value. */
    public static final int VALUE = 42;

    public EditDeepNeighborHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureA.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        // Reach the deep neighbor by qName and build a method owned by the NEIGHBOR's model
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

        // editNeighbor() alone does not mark the deep neighbor changed — the withMethod(...)
        // mutator call right below does. The cursor (the handled class) is never edited either way.
        ((KekropPlainClassBuilder) ctx.editNeighbor(NEIGHBOR_QNAME)).withMethod(method);
    }
}
