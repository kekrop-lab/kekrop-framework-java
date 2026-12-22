package org.kekrop.bytecode.write;

import java.lang.classfile.CodeBuilder;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.Instruction;
import java.lang.classfile.Label;
import java.lang.classfile.TypeKind;
import java.lang.constant.ClassDesc;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.bytecode.type.TypeMapper;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;

/**
 * Per-method-body lowering context threaded through {@link StatementEmitter} and {@link ExpressionEmitter}.
 * It bundles the things a body's instructions need beyond the {@code CodeBuilder}:
 * <ul>
 * <li>the <strong>owner</strong> class of the body — the target source for {@code super()}/{@code this()}
 * constructor invocations and the field owner for a {@code this.field} access;</li>
 * <li>the body's <strong>local-variable names</strong> — a name to slot table; the slots themselves are handed
 * out by the builder's {@code allocateLocal} and released when the enclosing block ends;</li>
 * <li>the <strong>enclosing member</strong> ({@link EnclosingMember}: its description and its
 * staticness) — the input to {@link #requireInstanceContext}, the single guard rejecting a
 * {@code this}/{@code super} construct where local slot 0 is not {@code this};</li>
 * <li>the <strong>frame guard</strong> — the reason, while set, why a construct that needs a stack-map frame is
 * rejected ({@link #requireFrameAllowed}); it keeps the pre-{@code super()} limits of
 * BYTECODE-CONSTRUCTORS-5 and BYTECODE-CONSTRUCTORS-7;</li>
 * <li>the body's <strong>breakable-context stack</strong> — the {@code break} target of every enclosing
 * loop <em>and</em> {@code switch}, plus the {@code continue} target of every enclosing loop, innermost on
 * top. A {@code break} targets the nearest context; a {@code continue} targets the
 * nearest <em>loop</em> (a {@code switch} carries no continue target, so {@code continue} jumps past it to
 * the enclosing loop, per JLS §14.16);</li>
 * <li>the body's <strong>{@code finally}-scope stack</strong> — one {@link FinallyScope} per enclosing
 * {@code try} with a {@code finally}, innermost on top. An abrupt exit ({@code return}/{@code break}/
 * {@code continue}) that crosses a {@code finally} runs it first; each scope records the
 * exception-table "gaps" carved out by the {@code finally} copies inlined at those exit sites;</li>
 * <li>the body's <strong>instruction counter</strong> — how many instructions were emitted when each label was
 * bound, so a protected range that covers no instruction is recognised and not registered
 * ({@link #registerHandler}).</li>
 * </ul>
 * One instance per method body.
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the write pipeline.
 */
final class LoweringContext {

    private final KekropClass<?> owner;
    private final ExternalCallResolver externalResolver;
    private final ConstructorResolver constructorResolver;
    private final EnclosingMember enclosingMember;
    private final Map<String, Integer> slotByName = new HashMap<>();
    private final Deque<BreakableContext> breakables = new ArrayDeque<>();
    private final Deque<FinallyScope> finallies = new ArrayDeque<>();

    /** The instructions emitted so far, counted by {@link #instructionCounter()}. */
    private int emittedInstructions;

    /** The instruction count at the moment each of our labels was bound (identity: a label has no value equality). */
    private final Map<Label, Integer> boundAt = new IdentityHashMap<>();

    @Nullable private String framesBlockedReason;

    /** How many enclosing constructs currently hold an operand on the stack beneath the expression being lowered. */
    private int operandsBelow;

    LoweringContext(
            @NotNull KekropClass<?> owner,
            @NotNull ExternalCallResolver externalResolver,
            @NotNull ConstructorResolver constructorResolver,
            @NotNull EnclosingMember enclosingMember) {
        this.owner = owner;
        this.externalResolver = externalResolver;
        this.constructorResolver = constructorResolver;
        this.enclosingMember = enclosingMember;
    }

    /** The class that owns the body being lowered. */
    @NotNull
    KekropClass<?> owner() {
        return owner;
    }

    /** The resolver supplying the invoke opcode for an external method invocation (BYTECODE-CALLS-1). */
    @NotNull
    ExternalCallResolver externalResolver() {
        return externalResolver;
    }

    /**
     * The resolver answering whether a {@code new} expression's synthesised constructor descriptor names
     * a constructor that actually exists on the target type (BYTECODE-CREATION-5). Defaults to {@link
     * ConstructorResolver#PERMISSIVE} when the caller supplies none.
     */
    @NotNull
    ConstructorResolver constructorResolver() {
        return constructorResolver;
    }

    /**
     * Rejects a {@code this}/{@code super} construct lowered inside a <strong>static</strong> enclosing member. In a static member local slot 0 holds the <em>first parameter</em> (a {@code <clinit>}
     * has no receiver at all), not {@code this}, so there is nothing for an {@code ALOAD 0} to load.
     * <p>
     * The check lives here, on the context, rather than in one emitter, because slot 0 is reached from two
     * places: the {@code this}/{@code super} <em>receiver</em> branches of {@link ExpressionEmitter} (shared by
     * the modeled call path, the external call path and the field-access path) and the explicit
     * {@code this()}/{@code super()} constructor invocation in {@link StatementEmitter}. One method called from
     * both keeps a single wording and a single decision point.
     * <p>
     * Fail-fast rather than "let the verifier catch it": the unguarded {@code ALOAD 0} silently loads the
     * <em>wrong object</em> whenever the first parameter happens to be reference-compatible with the owning
     * class, and in the loud case yields only a bare {@code VerifyError} naming neither the handler nor the
     * member.
     *
     * @param receiverKeyword the construct being lowered ({@code this}, {@code super}, {@code this()} or
     *                        {@code super()}), quoted into the message
     */
    void requireInstanceContext(@NotNull String receiverKeyword) {
        if (enclosingMember.isStatic()) {
            throw new BytecodeException(
                    "A '"
                            + receiverKeyword
                            + "' receiver is not available in "
                            + enclosingMember.description()
                            + " of class '"
                            + TypeMapper.toInternalName(owner.getType())
                            + "': the enclosing member is static, so local slot 0 holds the first parameter, "
                            + "not 'this'");
        }
    }

    // --- locals: names over the builder's slots
    // ---------------------------------------------------------------

    /** Records the slot a method parameter occupies on entry, so a parameter reference resolves to it. */
    void seedParameter(@NotNull KekropMethodParameter parameter, int slot) {
        slotByName.put(parameter.getName(), slot);
    }

    /**
     * Allocates the slot of a newly declared local through the builder and records it under the local's name.
     * The slot is released when the block {@code builder} belongs to ends, so the caller must pass the innermost
     * builder of the scope the local lives in.
     */
    int declare(@NotNull CodeBuilder builder, @NotNull KekropLocalVariable local) {
        int slot =
                builder.allocateLocal(
                        Jvm.kind(DescriptorErasure.erasedDescriptor(local.getType())));
        slotByName.put(local.getName(), slot);
        return slot;
    }

    /**
     * Allocates a single-slot reference local recorded under {@code name}. Used for a {@code catch} clause's
     * exception parameter, which the model carries only as a name (no {@link KekropLocalVariable}); the body
     * references it by the same name.
     */
    int declareReference(@NotNull CodeBuilder builder, @NotNull String name) {
        int slot = builder.allocateLocal(TypeKind.REFERENCE);
        slotByName.put(name, slot);
        return slot;
    }

    /** The slot previously assigned to {@code local}; fails fast if it was never declared. */
    int slotOf(@NotNull KekropLocalVariable local) {
        Integer slot = slotByName.get(local.getName());
        if (slot == null) {
            throw new BytecodeException(
                    "Reference to an undeclared local variable '" + local.getName() + "'");
        }
        return slot;
    }

    /**
     * The positional slot of {@code parameter}, seeded before lowering; fails fast if the parameter was never
     * seeded (a reference to a parameter of another method).
     */
    int slotOf(@NotNull KekropMethodParameter parameter) {
        Integer slot = slotByName.get(parameter.getName());
        if (slot == null) {
            throw new BytecodeException(
                    "Reference to an unseeded method parameter '" + parameter.getName() + "'");
        }
        return slot;
    }

    // --- frame guard (BYTECODE-CONSTRUCTORS-5, BYTECODE-CONSTRUCTORS-7)
    // ---------------------------------------

    /**
     * Starts a region where a construct that needs a stack-map frame is rejected with {@code reason}.
     * The Class-File API could describe a frame over an uninitialized {@code this}, but the writer keeps the
     * documented limit instead of widening the supported surface.
     *
     * @return the previous reason (usually {@code null}), to hand back to {@link #restoreFrameBlock(String)} so
     * a nested region restores rather than clears the outer block
     */
    @Nullable
    String blockFrames(@NotNull String reason) {
        String previous = framesBlockedReason;
        framesBlockedReason = reason;
        return previous;
    }

    /** Restores the frame-block state captured by {@link #blockFrames(String)}. */
    void restoreFrameBlock(@Nullable String previousReason) {
        framesBlockedReason = previousReason;
    }

    /**
     * The guard every construct that branches calls before it emits its first branch target: while a frame
     * block is active the construct is rejected with the reason of the block.
     */
    void requireFrameAllowed() {
        if (framesBlockedReason != null) {
            throw new BytecodeException(framesBlockedReason);
        }
    }

    // --- value merges (BYTECODE-FLOW-4)
    // ------------------------------------------------------------------------

    /**
     * Marks the start of an operand that is lowered while an earlier operand of the same construct (a receiver, a
     * left operand, a preceding argument, an array reference) already sits on the operand stack. Paired with
     * {@link #leaveOperandAbove()}.
     */
    void enterOperandAbove() {
        operandsBelow++;
    }

    /** Ends the region opened by {@link #enterOperandAbove()}. */
    void leaveOperandAbove() {
        operandsBelow--;
    }

    /**
     * Rejects a value merge (a comparison or {@code &&}/{@code ||} used as a value, or a ternary) lowered while another
     * operand sits on the operand stack. The lowering supports a value merge only at a position where nothing else is
     * on the stack: a return, an assignment or definition initializer, the first operand of a construct. A merge
     * nested under other operands is rejected rather than lowered; lifting that limit is later work
     * (BYTECODE-FLOW-4).
     *
     * @param construct the merge being lowered, quoted into the message
     */
    void requireNoOperandsBelow(@NotNull String construct) {
        if (operandsBelow > 0) {
            throw new BytecodeException(
                    "A "
                            + construct
                            + " nested under other operands on the operand stack is not "
                            + "supported in "
                            + enclosingMember.description()
                            + " of class '"
                            + TypeMapper.toInternalName(owner.getType())
                            + "': a value merge is lowered only where nothing "
                            + "else is on the stack (a return, an assignment or definition initializer, the first operand "
                            + "of a construct); materialise it into a local first (BYTECODE-FLOW-4)");
        }
    }

    // --- labels and exception ranges
    // -------------------------------------------------------------------------

    /**
     * The code transform that counts the instructions passing through the body's builder. The body is built
     * inside {@code transforming(instructionCounter(), ...)}, so every instruction emitted anywhere in the body,
     * in nested blocks included, is counted.
     */
    @NotNull
    CodeTransform instructionCounter() {
        return (builder, element) -> {
            if (element instanceof Instruction) {
                emittedInstructions++;
            }
            builder.with(element);
        };
    }

    /** Binds {@code label} at the current position and remembers how many instructions precede it. */
    void bind(@NotNull CodeBuilder builder, @NotNull Label label) {
        builder.labelBinding(label);
        boundAt.put(label, emittedInstructions);
    }

    /** Binds {@code label} as a branch target: the guard of {@link #requireFrameAllowed()} applies first. */
    void bindBranchTarget(@NotNull CodeBuilder builder, @NotNull Label label) {
        requireFrameAllowed();
        bind(builder, label);
    }

    /**
     * Registers an exception handler for the protected range {@code [start, end)}, or nothing when the range covers
     * no instruction. Splitting a handler range around the gaps an abrupt-exit {@code finally} carves out can leave
     * an empty sub-range (e.g. a {@code return;}/{@code break;}/{@code continue;} that is the first or last thing in
     * the protected region), and {@code start_pc < end_pc} is a JVMS §4.7.3 requirement — an empty range protects
     * nothing, so leaving it out is behaviour-preserving and keeps the class valid.
     * <p>
     * The handlers are registered after the bodies they protect, so a nested {@code try} (emitted inside the
     * protected body) registers before the {@code try} that encloses it: the written exception table lists an
     * inner handler before its enclosers (BYTECODE-FINALLY-3).
     *
     * @param catchType the caught type, or {@code null} for a catch-any handler ({@code finally})
     */
    void registerHandler(
            @NotNull CodeBuilder builder,
            @NotNull Label start,
            @NotNull Label end,
            @NotNull Label handler,
            @Nullable ClassDesc catchType) {
        Integer startPosition = boundAt.get(start);
        Integer endPosition = boundAt.get(end);
        if (startPosition != null && startPosition.equals(endPosition)) {
            return;
        }
        if (catchType == null) {
            builder.exceptionCatchAll(start, end, handler);
        } else {
            builder.exceptionCatch(start, end, handler, catchType);
        }
    }

    // --- loops, switches, finally
    // -----------------------------------------------------------------------------

    /** Enters a loop, registering its {@code continue} and {@code break} target labels. */
    void pushLoop(@NotNull Label continueLabel, @NotNull Label breakLabel) {
        breakables.push(new BreakableContext(continueLabel, breakLabel, finallies.size()));
    }

    /**
     * Enters a {@code switch}, registering only its {@code break} target — it is not a continue target.
     * Returns the context so the caller can later check whether the {@code break} target was actually used
     * ({@link BreakableContext#isBreakUsed()}) and decide whether its exit label is reachable.
     */
    @NotNull
    BreakableContext pushSwitch(@NotNull Label breakLabel) {
        BreakableContext context = new BreakableContext(null, breakLabel, finallies.size());
        breakables.push(context);
        return context;
    }

    /**
     * Enters a {@code finally}-protected region, pushing {@code scope} so an abrupt exit
     * ({@code return}/{@code break}/{@code continue}) crossing it knows to run the {@code finally} first and can
     * record the exception-table gap its inlined copy carves out. Takes an existing {@link FinallyScope} (rather
     * than building one) so {@code emitAbruptExitThroughFinally} can pop a scope to emit a copy and re-push the
     * same object, preserving its accumulated gaps.
     */
    void pushFinally(@NotNull FinallyScope scope) {
        finallies.push(scope);
    }

    /** Leaves the innermost {@code finally}-protected region, returning its (gap-bearing) scope. */
    @NotNull
    FinallyScope popFinally() {
        return finallies.pop();
    }

    /** The number of {@code finally}-protected regions currently open (the innermost exit's crossing depth). */
    int finallyDepth() {
        return finallies.size();
    }

    /** Whether a {@code finally}-protected region is currently open — a {@code return} inside it crosses it. */
    boolean inFinallyProtectedRegion() {
        return !finallies.isEmpty();
    }

    /** Leaves the innermost breakable context (loop or switch). */
    void popBreakable() {
        breakables.pop();
    }

    /**
     * The {@code break} target context — the nearest enclosing loop or {@code switch}; a {@code break} outside
     * any of them is a malformed body and fails fast. Records that the target was used (so a {@code switch} can
     * tell whether its exit label is reachable). The caller compares {@link BreakableContext#finallyDepth()}
     * with {@link #finallyDepth()} to decide whether the jump crosses a {@code finally}.
     */
    @NotNull
    BreakableContext breakContext() {
        BreakableContext context = breakables.peek();
        if (context == null) {
            throw new BytecodeException("A break statement appears outside any loop or switch");
        }
        context.markBreakUsed();
        return context;
    }

    /**
     * The {@code continue} target context — the nearest enclosing <em>loop</em>, skipping any {@code switch}
     * in between (a switch is not a continue target, JLS §14.16); a {@code continue} outside any loop fails
     * fast.
     */
    @NotNull
    BreakableContext continueContext() {
        for (BreakableContext context : breakables) {
            if (context.continueLabel() != null) {
                return context;
            }
        }
        throw new BytecodeException("A continue statement appears outside any loop");
    }

    /**
     * One enclosing {@code try}'s {@code finally}: the {@code finally} block to inline at an abrupt
     * exit that crosses it, plus the exception-table <strong>gaps</strong> those inlined copies carve out of the
     * protected ranges. A gap is the span from the inlined copy's start to just past the exit's terminal — code
     * that runs <em>after</em> this {@code finally} has begun and so must not be re-protected by it (else an
     * exception in the {@code finally} would re-enter the {@code finally}). Gaps accumulate in emission order and
     * are disjoint.
     */
    static final class FinallyScope {

        @NotNull private final FinallyBody finallyBlock;
        private final List<Gap> gaps = new ArrayList<>();

        FinallyScope(@NotNull FinallyBody finallyBlock) {
            this.finallyBlock = finallyBlock;
        }

        @NotNull
        FinallyBody finallyBlock() {
            return finallyBlock;
        }

        /** The gaps carved out so far, in emission order (disjoint). */
        @NotNull
        List<Gap> gaps() {
            return gaps;
        }

        /** Records a gap {@code [start, end]} carved out by a {@code finally} copy inlined at an abrupt exit. */
        void addGap(@NotNull Label start, @NotNull Label end) {
            gaps.add(new Gap(start, end));
        }
    }

    /** A carved-out span of the exception table: {@code [start, end)} excluded from a handler range. */
    record Gap(@NotNull Label start, @NotNull Label end) {}

    /**
     * A breakable construct: its {@code break} target (always) and its {@code continue} target ({@code null}
     * for a {@code switch}, which {@code continue} jumps past). Tracks whether the {@code break} target was
     * used, so a {@code switch} can skip an unreachable exit label.
     */
    static final class BreakableContext {

        @Nullable private final Label continueLabel;
        @NotNull private final Label breakLabel;
        private final int finallyDepth;
        private boolean breakUsed;

        BreakableContext(
                @Nullable Label continueLabel, @NotNull Label breakLabel, int finallyDepth) {
            this.continueLabel = continueLabel;
            this.breakLabel = breakLabel;
            this.finallyDepth = finallyDepth;
        }

        @Nullable
        Label continueLabel() {
            return continueLabel;
        }

        @NotNull
        Label breakLabel() {
            return breakLabel;
        }

        /** The {@code finally}-nesting depth when this construct was entered. */
        int finallyDepth() {
            return finallyDepth;
        }

        void markBreakUsed() {
            breakUsed = true;
        }

        boolean isBreakUsed() {
            return breakUsed;
        }
    }
}
