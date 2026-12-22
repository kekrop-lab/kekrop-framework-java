package org.kekrop.engine.relocate;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.operator.BinaryOperator;
import org.kekrop.model.ast.expression.this_.ThisExpressionBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * The end-to-end handler: it relocates the opaque body of {@code m()} into a renamed
 * helper via the new {@link Context#relocateBodyToHelper(KekropPlainMethod, String)} operation, then adds
 * a freshly generated {@code m} wrapper — built entirely as model AST — that delegates to the helper and
 * adds a constant:
 * <pre>{@code
 * // before: public int m() { <opaque original body: return 42> }
 * // after:  public int m$original() { <opaque original body: return 42> }   (relocated verbatim)
 * //         public int m()          { return this.m$original() + 100; }      (generated wrapper)
 * }</pre>
 * The relocation frees the original name {@code m}, so the wrapper is added through the ordinary builder
 * path ({@code editClass().withMethod(...)}). This is the exact "delegation, not body edit" shape the
 * method-body-opacity invariant prescribes (BYTECODE-OPACITY-2): the existing body is moved as one unit, never
 * inspected or rewritten.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class RelocateBodyToHelperHandler implements Handler {

    /** The original method's name; also the wrapper's name after the original is relocated away. */
    public static final String METHOD_NAME = "m";

    /** The renamed helper the opaque body is relocated into (the {@code $original} scheme). */
    public static final String HELPER_NAME = "m$original";

    /** The constant the generated wrapper adds on top of the delegated original result. */
    public static final int WRAPPER_DELTA = 100;

    public RelocateBodyToHelperHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return RelocateFeature.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        // The original opaque method the engine read from bytecode.
        KekropPlainMethod original = findMethod(ctx.currentClass(), METHOD_NAME);

        // Relocate its opaque body into the renamed helper: removes `m`, adds `m$original` carrying
        // the
        // verbatim body, records helperKey <- originalKey in the run's per-class remap, marks
        // changed.
        ctx.relocateBodyToHelper(original, HELPER_NAME);

        // After the relocation the class model shows the helper (and the original name is free);
        // grab the
        // helper so the wrapper can delegate to it.
        KekropPlainMethod helper = findMethod(ctx.currentClass(), HELPER_NAME);

        // Build `this.m$original()` — an internal same-class invocation.
        KekropExpression delegate =
                new MethodInvocationExpressionBuilder()
                        .withTarget(new ThisExpressionBuilder().build())
                        .withMethod(helper)
                        .build();

        // Build `this.m$original() + WRAPPER_DELTA`.
        KekropExpression sum =
                new BinaryOperationExpressionBuilder()
                        .withLeft(delegate)
                        .withOperator(BinaryOperator.PLUS)
                        .withRight(
                                new IntLiteralExpressionBuilder().withValue(WRAPPER_DELTA).build())
                        .build();

        // Build the wrapper `public int m() { return <sum>; }` and add it via the ordinary builder
        // path.
        KekropPlainMethod wrapper =
                new KekropPlainMethodBuilder(METHOD_NAME, intReturn())
                        .withOwnClass(ctx.currentClass())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new ReturnStatementBuilder().withExpression(sum).build())
                        .build();

        ((KekropPlainClassBuilder) ctx.editClass()).withMethod(wrapper);
    }

    @NotNull
    private static KekropPlainMethod findMethod(
            @NotNull KekropClass<?> clazz, @NotNull String name) {
        for (KekropPlainMethod method : ((KekropPlainClass) clazz).getDeclaredMethods()) {
            if (method.getName().equals(name)) {
                return method;
            }
        }
        throw new IllegalStateException(
                "test fixture invariant: no method '" + name + "' on " + clazz.getQName());
    }

    @NotNull
    private static KekropReturnType intReturn() {
        return new KekropReturnTypeBuilder(
                        new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build())
                .build();
    }
}
