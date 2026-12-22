package org.kekrop.engine.member;

import java.lang.annotation.Annotation;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.MethodTrigger;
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
 * The execution-oracle handler for the member-trigger SPI ({@code Context.triggeringMethods()}).
 * It owns {@link MethodMarked} exactly like {@code MethodMarkedHandler}, but instead of a fixed edit it
 * <b>echoes what it read from the trigger SPI into generated methods</b>, so a reload+reflection oracle can
 * assert end-to-end that the handler was handed the RIGHT method and its RIGHT annotation parameter:
 * <ul>
 *   <li>always adds {@code public int triggerCount() { return N; }} where {@code N} is
 *       {@code ctx.triggeringMethods().size()} — {@code 1} for a member-level trigger, {@code 0} when the
 *       handler fired at class level only;</li>
 *   <li>for each trigger, adds {@code public int }{@value #SEEN_PREFIX}{@code <methodName>() { return M; }}
 *       where {@code M} is the trigger annotation's {@code magic()} parameter — proving both the method
 *       identity (encoded in the generated name) and the annotation instance (encoded in the value) were
 *       read correctly, not merely that some trigger existed.</li>
 * </ul>
 * Everything is built as model AST (the {@code MethodMarkedHandler} idiom); requesting the builder via
 * {@link Context#editClass()} does not, by itself, mark the class changed — only the
 * mutator calls this handler performs on it do, so the engine writes it back. Public with a public
 * no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class TriggerReadingHandler implements Handler {

    /** The name of the method whose return value echoes {@code triggeringMethods().size()}. */
    public static final String COUNT_METHOD = "triggerCount";

    /** Prefix of the per-trigger echo method; the suffix is the trigger method's own name. */
    public static final String SEEN_PREFIX = "seen_";

    /** The {@code @MethodMarked} member the handler reads off the matched annotation instance. */
    public static final String MAGIC_PARAM = "magic";

    public TriggerReadingHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return MethodMarked.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        List<MethodTrigger> triggers = ctx.triggeringMethods();

        // editClass() alone does not mark the class changed — the mutator calls below on
        // this builder do; narrow to the concrete builder to add the echo methods.
        KekropPlainClassBuilder builder = (KekropPlainClassBuilder) ctx.editClass();

        // Proof #1: the number of member triggers, observable as triggerCount()'s return value.
        builder.withMethod(intMethod(ctx, COUNT_METHOD, triggers.size()));

        // Proof #2: for each trigger, echo its method NAME (into the generated method name) and its
        // matched
        // annotation's magic() PARAMETER (into the return value) — the end-to-end "read the right
        // member".
        for (MethodTrigger trigger : triggers) {
            String echoName = SEEN_PREFIX + trigger.method().getName();
            int magic =
                    (int)
                            Objects.requireNonNull(
                                            trigger.annotation().getValues().get(MAGIC_PARAM),
                                            "fixture invariant: @MethodMarked always carries its magic() member")
                                    .getValue();
            builder.withMethod(intMethod(ctx, echoName, magic));
        }
    }

    /** Builds {@code public int <name>() { return <value>; }} owned by the current class, as model AST. */
    @NotNull
    private static KekropPlainMethod intMethod(
            @NotNull Context ctx, @NotNull String name, int value) {
        return new KekropPlainMethodBuilder(
                        name,
                        new KekropReturnTypeBuilder(
                                        new KekropSimpleTypeBuilder()
                                                .withType(SimpleTypeEnum.INT)
                                                .build())
                                .build())
                .withOwnClass(ctx.currentClass())
                .withAccessLevel(AccessLevel.PUBLIC)
                .withStatement(
                        new ReturnStatementBuilder()
                                .withExpression(
                                        new IntLiteralExpressionBuilder().withValue(value).build())
                                .build())
                .build();
    }
}
