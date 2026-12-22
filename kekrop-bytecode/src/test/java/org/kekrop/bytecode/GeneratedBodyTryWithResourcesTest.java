package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.assignment.AssignmentExpressionBuilder;
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpressionBuilder;
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.null_.NullExpressionBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.expression.operator.BinaryOperator;
import org.kekrop.model.ast.expression.staticclassref.StaticClassReferenceBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.block.BlockStatementBuilder;
import org.kekrop.model.ast.statement.break_.BreakStatementBuilder;
import org.kekrop.model.ast.statement.continue_.ContinueStatementBuilder;
import org.kekrop.model.ast.statement.for_.ForStatementBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.throw_.ThrowStatementBuilder;
import org.kekrop.model.ast.statement.try_.TryStatementBuilder;
import org.kekrop.model.ast.statement.variable.assignment.VariableAssignmentStatementBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.list.KekropTypeList;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Execution specification for the write-side lowering of a {@code try}-with-resources ({@code TryStatement}
 * whose {@code resources} list is non-empty) per JLS §14.20.3 — the variable-definition
 * resource form, extended by the JLS 9+ existing-variable form {@code try (r) {…}}.
 * <p>
 * The oracle is <strong>execution</strong>, not bytecode equivalence (BYTECODE-OPACITY-8): each
 * body is built through the public model builders, written to a {@code byte[]}, verified through
 * {@code BytecodeAssertions}, loaded through a custom {@code ClassLoader}, and <em>invoked</em> so its runtime
 * behaviour is observed. Resources record their {@code close()} into {@link TryWithResourcesProbe}; scenarios
 * 1–7 cover the variable-definition cases, 8–10 the abrupt exits crossing the resource scope, 11–15 the
 * existing-variable resource form and the narrowed fail-fast, and 16–20 the crossing of the two
 * axes — an abrupt exit out of a <em>reference-form</em> resource, where the resource slot sits outside the
 * resource scope mark (for a parameter, among the seeded base slots).
 */
@DisplayName("generated bodies with try-with-resources close per JLS §14.20.3")
class GeneratedBodyTryWithResourcesTest {

    private static final String PROBE = "org.kekrop.bytecode.TryWithResourcesProbe";
    private static final String RECORDER = "org.kekrop.bytecode.TryWithResourcesProbe$Recorder";
    private static final String EXPLODING = "org.kekrop.bytecode.TryWithResourcesProbe$Exploding";
    private static final String ISE = "java.lang.IllegalStateException";

    @BeforeEach
    void resetProbe() {
        TryWithResourcesProbe.reset();
    }

    // BYTECODE-FINALLY-6
    @Test
    @DisplayName("(1) single resource, normal completion — close() runs exactly once")
    void singleResourceNormalCompletionClosesOnce() throws Exception {
        // int x = 0; try (Recorder r = new Recorder("r")) { x = 1; } return x;
        KekropLocalVariable x = local("x");
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withResource(resourceDef("r", RECORDER, newResource(RECORDER, "r")))
                        .withTryBlock(blockOf(assign(x, intLiteral(1))))
                        .build();

        Object result =
                run(
                        "single_normal",
                        intType(),
                        define(x, intLiteral(0)),
                        tryStmt,
                        returnOf(ref(x)));

        assertThat(result).isEqualTo(1);
        assertThat(TryWithResourcesProbe.EVENTS).containsExactly("r");
    }

    @Test
    @DisplayName("(2) body throws — close() still runs and the body exception propagates")
    void bodyThrowsClosesAndPropagates() throws Exception {
        // try (Recorder r = new Recorder("r")) { throw new IllegalStateException(); }
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withResource(resourceDef("r", RECORDER, newResource(RECORDER, "r")))
                        .withTryBlock(blockOf(throwNew(ISE)))
                        .build();
        Method method = method("body_throws", voidType(), tryStmt);

        assertThatThrownBy(() -> method.invoke(null))
                .isInstanceOf(InvocationTargetException.class)
                .hasCauseInstanceOf(IllegalStateException.class);
        assertThat(TryWithResourcesProbe.EVENTS).containsExactly("r");
    }

    // BYTECODE-FINALLY-6
    @Test
    @DisplayName(
            "(3) body throws and close() throws — body propagates, close is getSuppressed()[0]")
    void bodyAndCloseThrowSuppressesCloseException() throws Exception {
        // try (Exploding r = new Exploding("r")) { throw new IllegalStateException(); }
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withResource(resourceDef("r", EXPLODING, newResource(EXPLODING, "r")))
                        .withTryBlock(blockOf(throwNew(ISE)))
                        .build();
        Method method = method("suppressed", voidType(), tryStmt);

        Throwable thrown = catchThrowable(() -> method.invoke(null));

        assertThat(thrown).isInstanceOf(InvocationTargetException.class);
        Throwable primary = thrown.getCause();
        assertThat(primary).isInstanceOf(IllegalStateException.class);
        assertThat(primary.getSuppressed()).hasSize(1);
        assertThat(primary.getSuppressed()[0])
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("close-boom:r");
        assertThat(TryWithResourcesProbe.EVENTS).containsExactly("r");
    }

    // BYTECODE-FINALLY-6
    @Test
    @DisplayName("(4) multiple resources — closed in reverse declaration order")
    void multipleResourcesClosedInReverseOrder() throws Exception {
        // try (Recorder a = new Recorder("a"); Recorder b = new Recorder("b")) { }
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withResource(resourceDef("a", RECORDER, newResource(RECORDER, "a")))
                        .withResource(resourceDef("b", RECORDER, newResource(RECORDER, "b")))
                        .withTryBlock(markerBody())
                        .build();

        run("reverse_order", intType(), tryStmt, returnOf(intLiteral(0)));

        // Declared a then b; JLS §14.20.3 closes in reverse, so b closes before a.
        assertThat(TryWithResourcesProbe.EVENTS).containsExactly("b", "a");
    }

    // BYTECODE-FINALLY-6
    @Test
    @DisplayName(
            "(5a) composition with an explicit finally, normal path — finally runs after the close")
    void compositionWithExplicitFinallyNormalPath() throws Exception {
        // Models an empty try-with-resources block followed by an explicit finally that sets the
        // probe stamp to 1.
        KekropClassField stamp = staticIntField("finallyStamp");
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withResource(resourceDef("r", RECORDER, newResource(RECORDER, "r")))
                        .withTryBlock(markerBody())
                        .withFinallyBlock(blockOf(assignProbeStatic(stamp, intLiteral(1))))
                        .build();

        Object result = run("finally_normal", intType(), tryStmt, returnOf(intLiteral(0)));

        assertThat(result).isEqualTo(0);
        assertThat(TryWithResourcesProbe.EVENTS).containsExactly("r");
        assertThat(TryWithResourcesProbe.finallyStamp).isEqualTo(1); // the explicit finally ran
        assertThat(TryWithResourcesProbe.finallyStampSeenByClose).isZero(); // close ran before it
    }

    @Test
    @DisplayName(
            "(5b) composition with an explicit finally, exceptional path — finally runs after the close")
    void compositionWithExplicitFinallyExceptionalPath() throws Exception {
        // Models a try-with-resources block that throws IllegalStateException, followed by an
        // explicit finally that sets the probe stamp to 1.
        KekropClassField stamp = staticIntField("finallyStamp");
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withResource(resourceDef("r", RECORDER, newResource(RECORDER, "r")))
                        .withTryBlock(blockOf(throwNew(ISE)))
                        .withFinallyBlock(blockOf(assignProbeStatic(stamp, intLiteral(1))))
                        .build();
        Method method = method("finally_exceptional", voidType(), tryStmt);

        assertThatThrownBy(() -> method.invoke(null))
                .isInstanceOf(InvocationTargetException.class)
                .hasCauseInstanceOf(IllegalStateException.class);
        assertThat(TryWithResourcesProbe.EVENTS).containsExactly("r");
        assertThat(TryWithResourcesProbe.finallyStamp).isEqualTo(1);
        assertThat(TryWithResourcesProbe.finallyStampSeenByClose).isZero();
    }

    @Test
    @DisplayName("(6) resource plus a catch clause — the catch is preserved alongside the close")
    void resourceWithCatchClausePreserved() throws Exception {
        // Models a try-with-resources block that throws IllegalStateException, caught by a catch
        // clause that returns 42.
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withResource(resourceDef("r", RECORDER, newResource(RECORDER, "r")))
                        .withTryBlock(blockOf(throwNew(ISE)))
                        .withCatchClause(
                                KekropTypeList.of(complex(ISE)),
                                "e",
                                blockOf(returnOf(intLiteral(42))))
                        .build();

        Object result = run("resource_catch", intType(), tryStmt);

        assertThat(result).isEqualTo(42);
        // The resource is closed before the enclosing catch handles the exception.
        assertThat(TryWithResourcesProbe.EVENTS).containsExactly("r");
    }

    // BYTECODE-FINALLY-6
    @Test
    @DisplayName("(7) null resource — close() is skipped by the != null guard, no NPE")
    void nullResourceSkipsCloseWithoutNpe() throws Exception {
        // try (Recorder r = null) { } return 7;
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withResource(resourceDef("r", RECORDER, nullValue()))
                        .withTryBlock(markerBody())
                        .build();

        Object result = run("null_resource", intType(), tryStmt, returnOf(intLiteral(7)));

        assertThat(result).isEqualTo(7);
        assertThat(TryWithResourcesProbe.EVENTS).isEmpty();
    }

    // --- Abrupt exits INSIDE the resource body (the crossing of the resource finally-scope)
    // -----------
    // Cases 1-7 above never make control leave the body abruptly, so none exercises the
    // inlined-close path that
    // fires when a return/break/continue crosses the resource finally-scope (the reason
    // ResourceCloseStatement is
    // registered as a FinallyScope). The four scenarios below drive exactly that crossing.

    @Test
    @DisplayName(
            "(8) return from inside the resource body — close() runs before the method returns, value intact")
    void returnFromResourceBodyClosesBeforeReturn() throws Exception {
        // try (Recorder r = new Recorder("r")) { return 42; }   (the try always returns; it is the
        // whole body)
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withResource(resourceDef("r", RECORDER, newResource(RECORDER, "r")))
                        .withTryBlock(blockOf(returnOf(intLiteral(42))))
                        .build();

        Object result = run("body_return", intType(), tryStmt);

        assertThat(result).isEqualTo(42); // the in-body return value survives the close
        assertThat(TryWithResourcesProbe.EVENTS)
                .containsExactly("r"); // close() ran as the return crossed the scope
    }

    @Test
    @DisplayName(
            "(9a) break from a resource body in a loop — close() runs once as break crosses the scope, loop exits")
    void breakFromResourceBodyInLoopClosesThenExits() throws Exception {
        // for (int i = 0; i < 3; i++) { try (Recorder r = new Recorder("r")) { break; } } return 0;
        KekropLocalVariable i = local("i");
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withResource(resourceDef("r", RECORDER, newResource(RECORDER, "r")))
                        .withTryBlock(blockOf(new BreakStatementBuilder().build()))
                        .build();
        KekropStatement loop = forLoop(i, tryStmt);

        Object result = run("body_break", intType(), loop, returnOf(intLiteral(0)));

        assertThat(result).isEqualTo(0);
        // The single close proves close() ran as the break crossed the resource finally-scope AND
        // that the break
        // left the loop after the first iteration (the two remaining iterations did not run).
        assertThat(TryWithResourcesProbe.EVENTS).containsExactly("r");
    }

    @Test
    @DisplayName(
            "(9b) continue from a resource body in a loop — close() runs on every iteration as continue crosses")
    void continueFromResourceBodyInLoopClosesEachIteration() throws Exception {
        // Models a three-iteration loop whose try-with-resources body continues at once, so each
        // iteration must close its resource; the method then returns 0.
        KekropLocalVariable i = local("i");
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withResource(resourceDef("r", RECORDER, newResource(RECORDER, "r")))
                        .withTryBlock(blockOf(new ContinueStatementBuilder().build()))
                        .build();
        KekropStatement loop = forLoop(i, tryStmt);

        Object result = run("body_continue", intType(), loop, returnOf(intLiteral(0)));

        assertThat(result).isEqualTo(0);
        // Three closes prove the resource is closed on every iteration as the continue crosses the
        // resource
        // finally-scope, and that the loop ran to completion (all three iterations).
        assertThat(TryWithResourcesProbe.EVENTS).containsExactly("r", "r", "r");
    }

    @Test
    @DisplayName(
            "(10) outer finally + resource + return from body — close() then the user finally, in that order")
    void returnFromResourceBodyThroughOuterFinallyRunsCloseThenFinally() throws Exception {
        // Models a return of 42 from inside a try-with-resources block nested in an outer try whose
        // finally sets the probe stamp to 1; close must run before the finally.
        KekropClassField stamp = staticIntField("finallyStamp");
        KekropStatement innerTry =
                new TryStatementBuilder()
                        .withResource(resourceDef("r", RECORDER, newResource(RECORDER, "r")))
                        .withTryBlock(blockOf(returnOf(intLiteral(42))))
                        .build();
        KekropStatement outerTry =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(innerTry))
                        .withFinallyBlock(blockOf(assignProbeStatic(stamp, intLiteral(1))))
                        .build();

        Object result = run("body_return_multicross", intType(), outerTry);

        assertThat(result).isEqualTo(42); // return value survives both crossings
        assertThat(TryWithResourcesProbe.EVENTS).containsExactly("r"); // the resource closed
        assertThat(TryWithResourcesProbe.finallyStamp).isEqualTo(1); // the user finally ran
        assertThat(TryWithResourcesProbe.finallyStampSeenByClose)
                .isZero(); // close ran BEFORE the user finally
    }

    // --- Existing-variable resource form, JLS 9+ `try (r) {…}`
    // ----------------------------------------
    // The resource is a bare reference rather than a definition: no variable is declared, the
    // already-resolved
    // slot is bound and the §14.20.3 desugaring above runs unchanged. Both reference forms are
    // covered — a local
    // declared earlier in the method, and a method parameter (the archetypal JLS-9 case).

    // BYTECODE-FINALLY-7
    @Test
    @DisplayName(
            "(11) existing local as the resource — `try (r) {}` closes the local declared before the try")
    void existingLocalResourceCloses() throws Exception {
        // Recorder r = new Recorder("r"); try (r) { } return 11;
        KekropLocalVariable r = localOf("r", RECORDER);
        KekropStatement tryStmt =
                new TryStatementBuilder().withResource(ref(r)).withTryBlock(markerBody()).build();

        Object result =
                run(
                        "existing_local",
                        intType(),
                        define(r, newResource(RECORDER, "r")),
                        tryStmt,
                        returnOf(intLiteral(11)));

        assertThat(result).isEqualTo(11);
        assertThat(TryWithResourcesProbe.EVENTS).containsExactly("r");
    }

    // BYTECODE-FINALLY-7
    @Test
    @DisplayName(
            "(12) method parameter as the resource — `void run(Recorder p) { try (p) {} }` closes the argument")
    void methodParameterResourceCloses() throws Exception {
        // static void run(Recorder p) { try (p) { } }
        KekropMethodParameter p = param("p", complex(RECORDER));
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withResource(paramRef(p))
                        .withTryBlock(markerBody())
                        .build();

        Method method = methodWithParameter("existing_param", voidType(), p, tryStmt);
        method.invoke(null, new TryWithResourcesProbe.Recorder("p"));

        assertThat(TryWithResourcesProbe.EVENTS).containsExactly("p");
    }

    @Test
    @DisplayName(
            "(13) existing-variable resource, body throws and close() throws — close is getSuppressed()[0]")
    void existingLocalResourceSuppressesCloseExceptionWhenBodyThrows() throws Exception {
        // Exploding r = new Exploding("r"); try (r) { throw new IllegalStateException(); }
        KekropLocalVariable r = localOf("r", EXPLODING);
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withResource(ref(r))
                        .withTryBlock(blockOf(throwNew(ISE)))
                        .build();
        Method method =
                method(
                        "existing_local_suppressed",
                        voidType(),
                        define(r, newResource(EXPLODING, "r")),
                        tryStmt);

        Throwable thrown = catchThrowable(() -> method.invoke(null));

        assertThat(thrown).isInstanceOf(InvocationTargetException.class);
        Throwable primary = thrown.getCause();
        assertThat(primary).isInstanceOf(IllegalStateException.class);
        assertThat(primary.getSuppressed()).hasSize(1);
        assertThat(primary.getSuppressed()[0])
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("close-boom:r");
        assertThat(TryWithResourcesProbe.EVENTS)
                .containsExactly("r"); // the close ran on the exceptional path
    }

    // BYTECODE-FINALLY-7
    @Test
    @DisplayName(
            "(14) mixed resource list `try (Recorder a = init; b)` — still closed in reverse declaration order")
    void mixedDefinitionAndReferenceResourcesCloseInReverseOrder() throws Exception {
        // Recorder b = new Recorder("b"); try (Recorder a = new Recorder("a"); b) { }
        KekropLocalVariable b = localOf("b", RECORDER);
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withResource(resourceDef("a", RECORDER, newResource(RECORDER, "a")))
                        .withResource(ref(b))
                        .withTryBlock(markerBody())
                        .build();

        run(
                "mixed_resources",
                intType(),
                define(b, newResource(RECORDER, "b")),
                tryStmt,
                returnOf(intLiteral(0)));

        // Resource order in the list is a then b; JLS §14.20.3 closes in reverse, whatever form
        // each resource has.
        assertThat(TryWithResourcesProbe.EVENTS).containsExactly("b", "a");
    }

    // BYTECODE-FINALLY-7
    @Test
    @DisplayName(
            "(15) an unsupported resource form (field access) is rejected fail-fast, naming the accepted forms")
    void unsupportedResourceFormIsRejected() {
        // try (TryWithResourcesProbe.finallyStamp) { } — a field-access resource: legal per JLS 9,
        // not lowered here.
        KekropExpression fieldResource =
                new FieldAccessorExpressionBuilder()
                        .withTarget(
                                new StaticClassReferenceBuilder().withType(complex(PROBE)).build())
                        .withField(staticIntField("finallyStamp"))
                        .build();
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withResource(fieldResource)
                        .withTryBlock(markerBody())
                        .build();

        // The emitter's fail-fast surfaces to the caller wrapped in the module's BytecodeException,
        // which
        // carries the underlying message.
        assertThatThrownBy(() -> method("unsupported_resource", voidType(), tryStmt))
                .isInstanceOf(BytecodeException.class)
                .hasRootCauseInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining(
                        "a try-with-resources resource must be a variable definition,"
                                + " a local-variable reference or a method-parameter reference");
    }

    // --- Abrupt exits crossing a REFERENCE-form resource (× the finally-scope crossing)
    // ---------------------
    // Scenarios 8-10 drive abrupt exits over a definition-form resource, whose slot is declared
    // inside the
    // construct's own resource scope; 11-15 drive the reference forms but never leave their body
    // abruptly. The
    // combination below is the one the slice actually changed: the resource slot is resolved from a
    // variable that
    // lives OUTSIDE the resource scope mark - for a method parameter, among the seeded base slots
    // (0..baseLocals-1),
    // i.e. below every anonymous temporary the abrupt-exit path allocates to stash the return
    // value. Each inlined
    // copy of the close must therefore still address the right slot, and must run at the right
    // moment.

    @Test
    @DisplayName(
            "(16) return out of a parameter-resource body — close() runs before the return, value intact")
    void returnFromParameterResourceBodyClosesBeforeReturn() throws Exception {
        // static int run(Recorder p) { try (p) { return 42; } }
        KekropMethodParameter p = param("p", complex(RECORDER));
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withResource(paramRef(p))
                        .withTryBlock(blockOf(returnOf(intLiteral(42))))
                        .build();

        Method method = methodWithParameter("param_body_return", intType(), p, tryStmt);
        Object result = method.invoke(null, new TryWithResourcesProbe.Recorder("p"));

        assertThat(result).isEqualTo(42); // the stashed return value survived the close
        assertThat(TryWithResourcesProbe.EVENTS)
                .containsExactly("p"); // the inlined close addressed the param slot
    }

    @Test
    @DisplayName(
            "(17) return out of an existing-local resource body — close() runs before the return, value intact")
    void returnFromExistingLocalResourceBodyClosesBeforeReturn() throws Exception {
        // Recorder r = new Recorder("r"); try (r) { return 42; }
        KekropLocalVariable r = localOf("r", RECORDER);
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withResource(ref(r))
                        .withTryBlock(blockOf(returnOf(intLiteral(42))))
                        .build();

        Object result =
                run(
                        "existing_local_body_return",
                        intType(),
                        define(r, newResource(RECORDER, "r")),
                        tryStmt);

        assertThat(result).isEqualTo(42);
        assertThat(TryWithResourcesProbe.EVENTS).containsExactly("r");
    }

    @Test
    @DisplayName(
            "(18) break out of a loop enclosing an existing-local resource — close() runs once, loop exits")
    void breakFromExistingLocalResourceBodyInLoopClosesThenExits() throws Exception {
        // Models an existing local resource used by try-with-resources inside a three-iteration
        // loop that breaks at once; the resource is closed and the loop exits.
        KekropLocalVariable r = localOf("r", RECORDER);
        KekropLocalVariable i = local("i");
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withResource(ref(r))
                        .withTryBlock(blockOf(new BreakStatementBuilder().build()))
                        .build();

        Object result =
                run(
                        "existing_local_body_break",
                        intType(),
                        define(r, newResource(RECORDER, "r")),
                        forLoop(i, tryStmt),
                        returnOf(intLiteral(0)));

        assertThat(result).isEqualTo(0);
        // Exactly one close: it ran as the break crossed the resource scope, and the break did
        // leave the loop
        // after the first iteration (two further iterations would have appended two further
        // entries).
        assertThat(TryWithResourcesProbe.EVENTS).containsExactly("r");
    }

    @Test
    @DisplayName(
            "(19) continue out of a loop enclosing a parameter resource — close() runs on every iteration")
    void continueFromParameterResourceBodyInLoopClosesEachIteration() throws Exception {
        // static void run(Recorder p) { for (int i = 0; i < 3; i++) { try (p) { continue; } } }
        KekropMethodParameter p = param("p", complex(RECORDER));
        KekropLocalVariable i = local("i");
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withResource(paramRef(p))
                        .withTryBlock(blockOf(new ContinueStatementBuilder().build()))
                        .build();

        Method method =
                methodWithParameter("param_body_continue", voidType(), p, forLoop(i, tryStmt));
        method.invoke(null, new TryWithResourcesProbe.Recorder("p"));

        // The same parameter slot is closed on each of the three iterations as the continue crosses
        // the scope.
        assertThat(TryWithResourcesProbe.EVENTS).containsExactly("p", "p", "p");
    }

    @Test
    @DisplayName(
            "(20) outer finally + parameter resource + return — close() then the user finally, in that order")
    void returnFromParameterResourceBodyThroughOuterFinallyRunsCloseThenFinally() throws Exception {
        // static int run(Recorder p) { try { try (p) { return 42; } } finally { probe.finallyStamp
        // = 1; } }
        KekropMethodParameter p = param("p", complex(RECORDER));
        KekropClassField stamp = staticIntField("finallyStamp");
        KekropStatement innerTry =
                new TryStatementBuilder()
                        .withResource(paramRef(p))
                        .withTryBlock(blockOf(returnOf(intLiteral(42))))
                        .build();
        KekropStatement outerTry =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(innerTry))
                        .withFinallyBlock(blockOf(assignProbeStatic(stamp, intLiteral(1))))
                        .build();

        Method method = methodWithParameter("param_return_multicross", intType(), p, outerTry);
        Object result = method.invoke(null, new TryWithResourcesProbe.Recorder("p"));

        assertThat(result).isEqualTo(42); // value survives both finally crossings
        assertThat(TryWithResourcesProbe.EVENTS)
                .containsExactly("p"); // the parameter resource closed
        assertThat(TryWithResourcesProbe.finallyStamp).isEqualTo(1); // the user finally ran
        assertThat(TryWithResourcesProbe.finallyStampSeenByClose)
                .isZero(); // close ran BEFORE the user finally
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    private static Object run(String suffix, KekropType returnType, KekropStatement... body)
            throws Exception {
        return method(suffix, returnType, body).invoke(null);
    }

    private static Method method(String suffix, KekropType returnType, KekropStatement... body)
            throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Twr_" + suffix;
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder("run", returnType(returnType))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC);
        for (KekropStatement statement : body) {
            builder.withStatement(statement);
        }
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(builder.build())
                        .build();

        byte[] bytes = new BytecodeMapper().write(model);
        BytecodeAssertions.assertValid(bytes);
        return new BytesClassLoader().define(binaryName, bytes).getDeclaredMethod("run");
    }

    /**
     * Same as {@link #method}, for a {@code static} method taking a single {@code Recorder} parameter — the
     * fixture for the method-parameter resource form ({@code static void run(Recorder p) { try (p) {…} }}).
     * The return type is a parameter so a scenario can also {@code return} out of the resource body and have
     * the value observed by the caller.
     */
    private static Method methodWithParameter(
            String suffix,
            KekropType returnType,
            KekropMethodParameter parameter,
            KekropStatement... body)
            throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Twr_" + suffix;
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder("run", returnType(returnType))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withParameter(parameter);
        for (KekropStatement statement : body) {
            builder.withStatement(statement);
        }
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(builder.build())
                        .build();

        byte[] bytes = new BytecodeMapper().write(model);
        BytecodeAssertions.assertValid(bytes);
        return new BytesClassLoader()
                .define(binaryName, bytes)
                .getDeclaredMethod("run", TryWithResourcesProbe.Recorder.class);
    }

    private static KekropStatement resourceDef(
            String name, String typeQName, KekropExpression initializer) {
        KekropLocalVariable resource =
                new KekropLocalVariableBuilder(name, complex(typeQName)).build();
        return new VariableDefinitionStatementBuilder()
                .withLocalVariable(resource)
                .withInitializer(initializer)
                .build();
    }

    private static KekropExpression newResource(String typeQName, String tag) {
        return new NewExpressionBuilder()
                .withType(complex(typeQName))
                .withArgument(stringLiteral(tag))
                .build();
    }

    private static KekropExpression nullValue() {
        return new NullExpressionBuilder().build();
    }

    private static KekropStatement forLoop(KekropLocalVariable i, KekropStatement body) {
        // for (int i = 0; i < 3; i++) { <body> }
        return new ForStatementBuilder()
                .withInitialization(define(i, intLiteral(0)))
                .withCondition(compare(ref(i), BinaryOperator.LESS, intLiteral(3)))
                .withUpdate(assignExpr(i, add(ref(i), intLiteral(1))))
                .withBody(blockOf(body))
                .build();
    }

    private static KekropExpression assignExpr(KekropLocalVariable local, KekropExpression value) {
        return new AssignmentExpressionBuilder()
                .withLeftHandSide(ref(local))
                .withExpression(value)
                .build();
    }

    private static KekropExpression add(KekropExpression left, KekropExpression right) {
        return new BinaryOperationExpressionBuilder()
                .withLeft(left)
                .withOperator(BinaryOperator.PLUS)
                .withRight(right)
                .build();
    }

    private static KekropExpression compare(
            KekropExpression left, BinaryOperator operator, KekropExpression right) {
        return new BinaryOperationExpressionBuilder()
                .withLeft(left)
                .withOperator(operator)
                .withRight(right)
                .build();
    }

    /** A harmless non-empty try body (an empty protected region would be a degenerate exception-table range). */
    private static KekropStatement markerBody() {
        KekropLocalVariable marker = new KekropLocalVariableBuilder("marker", intType()).build();
        return blockOf(define(marker, intLiteral(0)));
    }

    private static KekropClassField staticIntField(String name) {
        return new KekropClassFieldBuilder(name, intType())
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC)
                .build();
    }

    private static KekropStatement assignProbeStatic(
            KekropClassField field, KekropExpression value) {
        KekropExpression target =
                new FieldAccessorExpressionBuilder()
                        .withTarget(
                                new StaticClassReferenceBuilder().withType(complex(PROBE)).build())
                        .withField(field)
                        .build();
        return new VariableAssignmentStatementBuilder().withTarget(target).withValue(value).build();
    }

    private static KekropStatement blockOf(KekropStatement... statements) {
        BlockStatementBuilder builder = new BlockStatementBuilder();
        for (KekropStatement statement : statements) {
            builder.withStatement(statement);
        }
        return builder.build();
    }

    private static KekropStatement throwNew(String exceptionQName) {
        KekropExpression newException =
                new NewExpressionBuilder().withType(complex(exceptionQName)).build();
        return new ThrowStatementBuilder().withExpression(newException).build();
    }

    private static KekropStatement define(KekropLocalVariable local, KekropExpression initializer) {
        return new VariableDefinitionStatementBuilder()
                .withLocalVariable(local)
                .withInitializer(initializer)
                .build();
    }

    private static KekropStatement assign(KekropLocalVariable local, KekropExpression value) {
        return new VariableAssignmentStatementBuilder()
                .withTarget(ref(local))
                .withValue(value)
                .build();
    }

    private static KekropStatement returnOf(KekropExpression value) {
        return new ReturnStatementBuilder().withExpression(value).build();
    }

    private static KekropExpression ref(KekropLocalVariable local) {
        return new LocalVariableReferenceExpressionBuilder().withLocalVariable(local).build();
    }

    private static KekropLocalVariable local(String name) {
        return new KekropLocalVariableBuilder(name, intType()).build();
    }

    /** A local of a reference type — the holder of an existing-variable resource ({@code try (r) {…}}). */
    private static KekropLocalVariable localOf(String name, String typeQName) {
        return new KekropLocalVariableBuilder(name, complex(typeQName)).build();
    }

    private static KekropMethodParameter param(String name, KekropType type) {
        return new KekropMethodParameterBuilder(name, type).build();
    }

    private static KekropExpression paramRef(KekropMethodParameter parameter) {
        return new MethodParameterReferenceExpressionBuilder()
                .withMethodParameter(parameter)
                .build();
    }

    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropExpression stringLiteral(String value) {
        return new StringLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropClass<?> owner(String qName) {
        return new KekropPlainClassBuilder().withQName(qName).build();
    }

    private static KekropComplexType complex(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropType intType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
    }

    private static KekropType voidType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.VOID).build();
    }

    private static KekropReturnType returnType(KekropType type) {
        return new KekropReturnTypeBuilder(type).build();
    }

    /**
     * A class loader whose parent is the test's own loader, so a generated body can resolve the
     * {@link TryWithResourcesProbe} resource types (they live in the test classpath, not the bootstrap one).
     */
    private static final class BytesClassLoader extends ClassLoader {
        BytesClassLoader() {
            super(GeneratedBodyTryWithResourcesTest.class.getClassLoader());
        }

        Class<?> define(String binaryName, byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }
}
