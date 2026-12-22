package org.kekrop.bytecode.write;

import java.lang.classfile.CodeBuilder;
import java.lang.classfile.Label;
import java.lang.classfile.Opcode;
import java.lang.classfile.TypeKind;
import java.lang.classfile.instruction.OperatorInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.bytecode.type.TypeMapper;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.arrayaccess.ArrayAccessExpression;
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpression;
import org.kekrop.model.ast.expression.cast.CastExpression;
import org.kekrop.model.ast.expression.conditional.ConditionalExpression;
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpression;
import org.kekrop.model.ast.expression.list.ReadOnlyKekropExpressionList;
import org.kekrop.model.ast.expression.literal.boolean_.BooleanLiteralExpression;
import org.kekrop.model.ast.expression.literal.char_.CharLiteralExpression;
import org.kekrop.model.ast.expression.literal.class_.ClassLiteralExpression;
import org.kekrop.model.ast.expression.literal.double_.DoubleLiteralExpression;
import org.kekrop.model.ast.expression.literal.enum_.EnumLiteralExpression;
import org.kekrop.model.ast.expression.literal.float_.FloatLiteralExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpression;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpression;
import org.kekrop.model.ast.expression.literal.null_.NullExpression;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpression;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpression;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpression;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpression;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpression;
import org.kekrop.model.ast.expression.new_.NewExpression;
import org.kekrop.model.ast.expression.newarr.NewArrayExpression;
import org.kekrop.model.ast.expression.operator.BinaryOperator;
import org.kekrop.model.ast.expression.operator.UnaryOperator;
import org.kekrop.model.ast.expression.super_.SuperExpression;
import org.kekrop.model.ast.expression.this_.ThisExpression;
import org.kekrop.model.ast.expression.unaryoperation.UnaryOperationExpression;
import org.kekrop.model.ast.field.KekropField;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.method.KekropMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;

/**
 * Write-side lowering of a single {@link KekropExpression} into JVM instructions on a
 * {@link CodeBuilder}. Standalone — parallel to the annotation pair and the
 * signature pair — and driven by {@link StatementEmitter} / {@link MethodBodyEmitter}.
 * <p>
 * Each {@link #emit} leaves the expression's value on the operand stack. It tracks no stack height: the
 * {@code CodeBuilder} computes {@code max_stack}, {@code max_locals} and the stack-map frames of the body
 * (BYTECODE-LOWERING-2). Operands are typed through {@link TypeKind}, {@link ClassDesc} and
 * {@link MethodTypeDesc}; constants go through {@code loadConstant}, which picks the shortest push
 * (BYTECODE-LOWERING-5).
 * <p>
 * <strong>Scope so far:</strong> the literal kinds — {@link IntLiteralExpression},
 * {@link BooleanLiteralExpression}, {@link StringLiteralExpression}, {@link NullExpression},
 * {@link ClassLiteralExpression} and {@link EnumLiteralExpression}, and
 * {@link LongLiteralExpression}, {@link FloatLiteralExpression}, {@link DoubleLiteralExpression} and
 * {@link CharLiteralExpression}; a {@link LocalVariableReferenceExpression} (a load) and
 * a {@link MethodParameterReferenceExpression} (a load from the parameter's seeded positional slot); {@link ThisExpression} ({@code ALOAD 0}); a {@link MethodInvocationExpression} — static
 * ({@code invokestatic}) or instance ({@code invokevirtual}/{@code invokespecial}); and a
 * {@link FieldAccessorExpression} read ({@code getstatic}/{@code getfield}); and a
 * {@link BinaryOperationExpression} arithmetic op ({@code IADD}/{@code LSUB}/…); and a branch-free
 * {@link UnaryOperationExpression} ({@code -}/{@code +}/{@code ~}/{@code !}); and a
 * {@link CastExpression} — a numeric conversion or a reference {@code checkcast}; a {@link NewExpression} object creation (no anonymous body); and a {@link NewArrayExpression} array creation — sized ({@code NEWARRAY}/{@code ANEWARRAY}/{@code MULTIANEWARRAY}) or an initializer ({@code new T[]{…}}); and an {@link ArrayAccessExpression} element read; and a boolean-valued
 * {@link BinaryOperationExpression} (a comparison or {@code &&}/{@code ||}) and a {@link ConditionalExpression}
 * ternary, each materialised as a value through a branch. This class also
 * lowers a boolean expression as a <em>conditional jump</em> ({@link #emitConditionalJump}) for the structured
 * statements; and a {@code ++}/{@code --} on a numeric lvalue — a local ({@code iinc} for an int,
 * else load-op-store), a field or an array element (read-modify-write with {@code dup_x*}) — prefix/postfix via {@code isPrefix}; and an {@link ExternalMethodInvocationExpression} — a call to a
 * foreign method whose invoke opcode ({@code invokestatic}/{@code invokevirtual}/{@code invokeinterface}) is
 * supplied by the {@link ExternalCallResolver} threaded through the context. The remaining compound
 * expressions arrive with the later slices. Every unsupported kind is rejected fail-fast.
 * <p>
 * <strong>Value materialisation:</strong> a boolean/ternary value is materialised through a branch whose merge
 * the {@code CodeBuilder} describes together with whatever else is on the operand stack at that point, so no
 * frame in this class depends on the stack being empty there (BYTECODE-FLOW-4).
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the write pipeline.
 */
final class ExpressionEmitter {

    /**
     * Lowers {@code expression} onto {@code cob}, leaving its value on the operand stack.
     *
     * @param cob        the code builder receiving the instructions
     * @param expression the expression to lower
     * @param context    the body's lowering context (owning class + local slot table)
     */
    void emit(
            @NotNull CodeBuilder cob,
            @NotNull KekropExpression expression,
            @NotNull LoweringContext context) {
        switch (expression) {
            case IntLiteralExpression intLiteral -> cob.loadConstant(intLiteral.getValue());
            // A boolean is an int on the operand stack: 1 for true, 0 for false.
            case BooleanLiteralExpression booleanLiteral ->
                    cob.loadConstant(booleanLiteral.getValue() ? 1 : 0);
            case StringLiteralExpression stringLiteral ->
                    cob.loadConstant(stringLiteral.getValue());
            case NullExpression ignored -> cob.aconst_null();
            case ClassLiteralExpression classLiteral ->
                    pushClassLiteral(cob, classLiteral.getType());
            case EnumLiteralExpression enumLiteral -> pushEnumConstant(cob, enumLiteral);
            case LongLiteralExpression longLiteral -> cob.loadConstant(longLiteral.getValue());
            case FloatLiteralExpression floatLiteral -> cob.loadConstant(floatLiteral.getValue());
            case DoubleLiteralExpression doubleLiteral ->
                    cob.loadConstant(doubleLiteral.getValue());
            // A char is an unsigned 16-bit int on the operand stack; push it like any other int
            // constant.
            case CharLiteralExpression charLiteral -> cob.loadConstant(charLiteral.getValue());
            case ThisExpression ignored -> {
                // Slot 0 is `this` only in an instance member; the shared guard rejects the static
                // case.
                context.requireInstanceContext("this");
                cob.aload(cob.receiverSlot());
            }
            case SuperExpression ignored -> {
                context.requireInstanceContext("super");
                // `super` is the same `this` reference (slot 0) viewed as the supertype; the
                // supertype semantics
                // live in the invokespecial/getfield owner, not in a distinct receiver value.
                cob.aload(cob.receiverSlot());
            }
            case MethodInvocationExpression invocation -> emitInvocation(cob, invocation, context);
            case ExternalMethodInvocationExpression externalInvocation ->
                    emitExternalInvocation(cob, externalInvocation, context);
            case LocalVariableReferenceExpression reference -> {
                KekropLocalVariable local = reference.getLocalVariable();
                cob.loadLocal(kindOf(local.getType()), context.slotOf(local));
            }
            case MethodParameterReferenceExpression parameterReference -> {
                // A parameter read is a load from its positional slot, seeded into the context
                // before lowering —
                // parallel to a local-variable read, keyed by the parameter's name.
                KekropMethodParameter parameter = parameterReference.getMethodParameter();
                cob.loadLocal(kindOf(parameter.getType()), context.slotOf(parameter));
            }
            case FieldAccessorExpression fieldAccess -> emitFieldRead(cob, fieldAccess, context);
            case BinaryOperationExpression binary -> {
                // A comparison or short-circuit && / || used as a value materialises 0/1 via a
                // branch;
                // arithmetic is the branch-free path.
                if (isBooleanOperator(binary.getOperator())) {
                    materializeBoolean(cob, binary, context);
                } else {
                    emitBinaryOperation(cob, binary, context);
                }
            }
            case ConditionalExpression ternary -> materializeTernary(cob, ternary, context);
            case UnaryOperationExpression unary -> emitUnaryOperation(cob, unary, context);
            case CastExpression cast -> emitCast(cob, cast, context);
            case NewExpression newExpression -> emitNew(cob, newExpression, context);
            case NewArrayExpression newArray -> emitNewArray(cob, newArray, context);
            case ArrayAccessExpression arrayAccess -> emitArrayLoad(cob, arrayAccess, context);
            // Remaining expression kinds arrive with the later 8.x slices. Reject the rest
            // fail-fast rather than
            // emitting silently-wrong bytecode.
            default ->
                    throw new UnsupportedOperationException(
                            "expression lowering is not supported for "
                                    + expression.getClass().getName());
        }
    }

    /**
     * Lowers {@code expression} as an operand that is evaluated while an earlier operand of the same construct already
     * sits on the operand stack, so a value merge inside it is rejected ({@link LoweringContext#requireNoOperandsBelow}).
     */
    void emitAbove(
            @NotNull CodeBuilder cob,
            @NotNull KekropExpression expression,
            @NotNull LoweringContext context) {
        context.enterOperandAbove();
        try {
            emit(cob, expression, context);
        } finally {
            context.leaveOperandAbove();
        }
    }

    /**
     * Lowers call arguments left to right. The first argument has an operand beneath it only when a receiver was
     * pushed first; every later argument always has one.
     */
    private void emitArguments(
            @NotNull CodeBuilder cob,
            @NotNull ReadOnlyKekropExpressionList arguments,
            boolean receiverPushed,
            @NotNull LoweringContext context) {
        boolean first = true;
        for (KekropExpression argument : arguments) {
            if (receiverPushed || !first) {
                emitAbove(cob, argument, context);
            } else {
                emit(cob, argument, context);
            }
            first = false;
        }
    }

    /**
     * Lowers a cast. A reference→reference cast is a {@code checkcast}; a primitive→primitive cast is a JVM
     * numeric conversion ({@link #emitNumericConversion}); a primitive→reference cast is a <em>boxing</em>
     * ({@code Wrapper.valueOf}); a reference→primitive cast is an <em>unboxing</em>
     * ({@code Wrapper.<type>Value}).
     */
    private void emitCast(
            @NotNull CodeBuilder cob,
            @NotNull CastExpression cast,
            @NotNull LoweringContext context) {
        emit(cob, cast.getExpression(), context);
        String sourceDescriptor = ExpressionTypes.descriptorOf(cast.getExpression());
        String targetDescriptor = DescriptorErasure.erasedDescriptor(cast.getType());
        boolean sourceReference = isReference(sourceDescriptor.charAt(0));
        boolean targetReference = isReference(targetDescriptor.charAt(0));

        if (targetReference) {
            if (!sourceReference) {
                // Boxing: a primitive value to its wrapper via Wrapper.valueOf. The wrapper result
                // is
                // assignable to any wider reference target (e.g. Object/Number/Comparable), so no
                // checkcast
                // is needed.
                emitBoxing(cob, sourceDescriptor.charAt(0));
                return;
            }
            // CHECKCAST accepts an object type or an array type descriptor.
            cob.checkcast(Jvm.classDesc(targetDescriptor));
            return;
        }
        if (sourceReference) {
            // Unboxing: a wrapper reference to a primitive via Wrapper.<type>Value (the target is
            // primitive
            // here). The source must already be the matching wrapper type — an (Integer) cast
            // precedes the
            // (int) cast — exactly as javac requires.
            emitUnboxing(cob, targetDescriptor.charAt(0));
            return;
        }
        emitNumericConversion(cob, sourceDescriptor, targetDescriptor);
    }

    /**
     * Emits a boxing conversion {@code Wrapper.valueOf(primitive)} for the primitive descriptor {@code prim}: e.g. {@code int} → {@code invokestatic java/lang/Integer.valueOf(I)Ljava/lang/Integer;}.
     */
    private static void emitBoxing(@NotNull CodeBuilder cob, char prim) {
        String wrapper = wrapperInternalNameForPrimitive(prim);
        cob.invokestatic(
                Jvm.ofInternalName(wrapper),
                "valueOf",
                Jvm.methodType("(" + prim + ")L" + wrapper + ";"));
    }

    /**
     * Emits an unboxing conversion {@code Wrapper.<type>Value()} producing the primitive descriptor
     * {@code prim}: e.g. {@code int} ← {@code invokevirtual java/lang/Integer.intValue()I}. The
     * receiver on the stack must be the matching wrapper reference.
     */
    private static void emitUnboxing(@NotNull CodeBuilder cob, char prim) {
        String wrapper = wrapperInternalNameForPrimitive(prim);
        cob.invokevirtual(
                Jvm.ofInternalName(wrapper),
                primitiveValueMethod(prim),
                Jvm.methodType("()" + prim));
    }

    /** The wrapper internal name for a primitive descriptor: {@code I} → {@code java/lang/Integer}, … */
    @NotNull
    private static String wrapperInternalNameForPrimitive(char prim) {
        return switch (prim) {
            case 'Z' -> "java/lang/Boolean";
            case 'B' -> "java/lang/Byte";
            case 'C' -> "java/lang/Character";
            case 'S' -> "java/lang/Short";
            case 'I' -> "java/lang/Integer";
            case 'J' -> "java/lang/Long";
            case 'F' -> "java/lang/Float";
            case 'D' -> "java/lang/Double";
            default ->
                    throw new UnsupportedOperationException(
                            "'" + prim + "' is not a boxable primitive descriptor");
        };
    }

    /** The wrapper's primitive-accessor method name: {@code I} → {@code intValue}, {@code Z} → {@code booleanValue}, … */
    @NotNull
    private static String primitiveValueMethod(char prim) {
        return switch (prim) {
            case 'Z' -> "booleanValue";
            case 'B' -> "byteValue";
            case 'C' -> "charValue";
            case 'S' -> "shortValue";
            case 'I' -> "intValue";
            case 'J' -> "longValue";
            case 'F' -> "floatValue";
            case 'D' -> "doubleValue";
            default ->
                    throw new UnsupportedOperationException(
                            "'" + prim + "' is not an unboxable primitive descriptor");
        };
    }

    /**
     * Lowers an object creation {@code new T(args)}: {@code NEW T; DUP}, the constructor arguments
     * left-to-right, then {@code invokespecial T.<init>(argDescriptors)V}. The owner is the modeled type; the
     * constructor descriptor is synthesised from the <em>argument expression types</em> (the node carries no
     * callee model), so — mirroring the writer's no-implicit-promotion discipline — each argument's value
     * type must match the target constructor's formal parameter exactly (no widening/boxing); a mismatch
     * resolves to no constructor at link time. An anonymous-class body ({@code new T(){…}}) is a later sub-slice
     * and fails fast.
     * <p>
     * <strong>The synthesised descriptor is checked before anything is emitted (BYTECODE-CREATION-5).</strong> {@link LoweringContext#constructorResolver()} answers
     * whether the target type actually declares a constructor matching it; a caller supplying no resolver
     * gets {@link ConstructorResolver#PERMISSIVE} (every descriptor accepted), so this check is additive and
     * opt-in — see {@link ConstructorResolver}'s own class javadoc for why, unlike
     * {@link ExternalCallResolver}, a {@code new} expression does not force every caller through a mandatory
     * seam. The descriptor is built and checked <em>before</em> any instruction is emitted, so a rejected
     * {@code new} expression leaves the code builder untouched — the same "no partial output on failure"
     * discipline every other fail-fast path in this class already follows.
     */
    private void emitNew(
            @NotNull CodeBuilder cob,
            @NotNull NewExpression newExpression,
            @NotNull LoweringContext context) {
        if (newExpression.getBody() != null) {
            throw new UnsupportedOperationException(
                    "an anonymous-class body (new T(){...}) is a later sub-slice");
        }
        String internalName = TypeMapper.toInternalName(newExpression.getType());
        String descriptor = constructorDescriptorOf(newExpression);
        if (!context.constructorResolver().exists(newExpression, internalName, descriptor)) {
            throw new BytecodeException(
                    "cannot lower `new "
                            + internalName
                            + "(...)` in '"
                            + TypeMapper.toInternalName(context.owner().getType())
                            + "': no constructor '<init>"
                            + descriptor
                            + "' exists on '"
                            + internalName
                            + "' — the descriptor was synthesised from "
                            + "the new expression's own argument types (BYTECODE-CREATION-5), and no matching "
                            + "constructor was found");
        }
        ClassDesc owner = Jvm.ofInternalName(internalName);
        cob.new_(owner);
        cob.dup();
        for (KekropExpression argument : newExpression.getArguments()) {
            emitAbove(cob, argument, context);
        }
        cob.invokespecial(owner, ConstantDescs.INIT_NAME, Jvm.methodType(descriptor));
    }

    /**
     * Synthesises the {@code (argDescriptors)V} constructor descriptor from {@code newExpression}'s own
     * argument expressions, so it can be computed, and checked, <em>before</em> any instruction is
     * emitted. Pure: it reads only each argument's static expression type
     * ({@link ExpressionTypes#descriptorOf}), never the code builder.
     */
    @NotNull
    private static String constructorDescriptorOf(@NotNull NewExpression newExpression) {
        StringBuilder descriptor = new StringBuilder("(");
        for (KekropExpression argument : newExpression.getArguments()) {
            descriptor.append(ExpressionTypes.descriptorOf(argument));
        }
        return descriptor.append(")V").toString();
    }

    /**
     * Lowers an array creation by size {@code new T[n]} (or {@code new T[a][b]…}): a single dimension becomes
     * {@code NEWARRAY} (primitive element) or {@code ANEWARRAY} (reference element); two or more dimensions
     * become {@code MULTIANEWARRAY}. The element/leaf type is the modeled {@link NewArrayExpression#getType()}
     * and the dimension count is the size of the dimension list. The initializer form {@code new T[]{…}}
     * (non-empty initializer list) is handled by {@link #emitArrayInitializer}.
     */
    private void emitNewArray(
            @NotNull CodeBuilder cob,
            @NotNull NewArrayExpression newArray,
            @NotNull LoweringContext context) {
        if (!newArray.getInitializers().isEmpty()) {
            emitArrayInitializer(cob, newArray, context);
            return;
        }
        ReadOnlyKekropExpressionList dimensions = newArray.getDimensions();
        if (dimensions.isEmpty()) {
            throw new UnsupportedOperationException(
                    "An array creation needs at least one dimension size (or an initializer)");
        }
        KekropType elementType = newArray.getType();
        if (dimensions.size() == 1) {
            pushArrayDimension(cob, dimensions.getFirst(), context);
            emitArrayAllocation(cob, elementType);
            return;
        }
        emitMultiDimensionArray(cob, elementType, dimensions, context);
    }

    /**
     * Lowers the array initializer form {@code new T[]{e0, e1, …}}: the element count, the single-dimension
     * allocation, then for each element {@code DUP; <index>; <element>; ?ASTORE} (the typed array store keyed
     * by the element type). The node carries no explicit dimensions in this form (the length is the initializer
     * count); a node mixing dimensions and an initializer is ambiguous and fails fast.
     */
    private void emitArrayInitializer(
            @NotNull CodeBuilder cob,
            @NotNull NewArrayExpression newArray,
            @NotNull LoweringContext context) {
        if (!newArray.getDimensions().isEmpty()) {
            throw new UnsupportedOperationException(
                    "An array creation has either explicit dimensions or an initializer, not both");
        }
        KekropType elementType = newArray.getType();
        ReadOnlyKekropExpressionList initializers = newArray.getInitializers();
        cob.loadConstant(initializers.size());
        emitArrayAllocation(cob, elementType);
        TypeKind elementKind = kindOf(elementType);
        int index = 0;
        for (KekropExpression element : initializers) {
            cob.dup();
            cob.loadConstant(index);
            emitAbove(cob, element, context);
            cob.arrayStore(elementKind);
            index++;
        }
    }

    /**
     * Emits the single-dimension array allocation for {@code elementType}: {@code NEWARRAY <atype>} for a
     * primitive element, {@code ANEWARRAY <class>} for a reference element. Consumes the size already
     * on the stack and pushes the array reference.
     */
    private static void emitArrayAllocation(
            @NotNull CodeBuilder cob, @NotNull KekropType elementType) {
        String elementDescriptor = DescriptorErasure.erasedDescriptor(elementType);
        if (elementDescriptor.length() == 1) {
            // A single-character descriptor is a primitive; NEWARRAY takes the primitive's kind.
            TypeKind kind = Jvm.kind(elementDescriptor);
            if (kind == TypeKind.VOID) {
                throw new UnsupportedOperationException(
                        "cannot create an array of element descriptor '"
                                + elementDescriptor.charAt(0)
                                + "'");
            }
            cob.newarray(kind);
        } else {
            // ANEWARRAY takes the element class: an object type or an array type.
            cob.anewarray(Jvm.classDesc(elementDescriptor));
        }
    }

    /**
     * Lowers an array element read {@code array[index]}: the array reference, the index, then the typed
     * array load keyed by the element type. The element type is derived from the
     * target's array descriptor (its leading {@code [} stripped).
     */
    private void emitArrayLoad(
            @NotNull CodeBuilder cob,
            @NotNull ArrayAccessExpression arrayAccess,
            @NotNull LoweringContext context) {
        emit(cob, arrayAccess.getTarget(), context);
        emitAbove(cob, arrayAccess.getIndex(), context);
        ArrayAccess.requireIntIndex(ExpressionTypes.descriptorOf(arrayAccess.getIndex()));
        cob.arrayLoad(Jvm.kind(ExpressionTypes.descriptorOf(arrayAccess)));
    }

    /**
     * Lowers a multi-dimensional sized array: each dimension size left-to-right, then
     * {@code MULTIANEWARRAY <arrayDescriptor> <dimensionCount>}.
     */
    private void emitMultiDimensionArray(
            @NotNull CodeBuilder cob,
            @NotNull KekropType elementType,
            @NotNull ReadOnlyKekropExpressionList dimensions,
            @NotNull LoweringContext context) {
        boolean first = true;
        for (KekropExpression dimension : dimensions) {
            // Every dimension after the first is lowered with the earlier sizes already on the
            // stack.
            if (!first) {
                context.enterOperandAbove();
            }
            pushArrayDimension(cob, dimension, context);
            if (!first) {
                context.leaveOperandAbove();
            }
            first = false;
        }
        String arrayDescriptor =
                "[".repeat(dimensions.size()) + DescriptorErasure.erasedDescriptor(elementType);
        cob.multianewarray(Jvm.classDesc(arrayDescriptor), dimensions.size());
    }

    /**
     * Lowers an array-dimension size expression and guards that its value is an {@code int} (JVMS: array
     * dimensions are int); a non-int dimension fails fast rather than emitting invalid bytecode.
     */
    private void pushArrayDimension(
            @NotNull CodeBuilder cob,
            @NotNull KekropExpression dimension,
            @NotNull LoweringContext context) {
        emit(cob, dimension, context);
        String descriptor = ExpressionTypes.descriptorOf(dimension);
        switch (descriptor.charAt(0)) {
            case 'I', 'B', 'C', 'S' -> {}
            default ->
                    throw new UnsupportedOperationException(
                            "an array dimension must be an int, got '" + descriptor + "'");
        }
    }

    /**
     * Emits the JVM conversion of a value of {@code sourceDescriptor} to {@code targetDescriptor}
     * (both primitive) through the builder's typed {@code conversion}. A same-computational-type conversion (e.g.
     * {@code int} → {@code int}) is a no-op; narrowing a {@code long}/{@code float}/{@code double} to
     * {@code byte}/{@code char}/{@code short} is the two-step conversion the builder performs. A
     * numeric ↔ {@code boolean} cast is invalid in Java and is rejected fail-fast.
     */
    private static void emitNumericConversion(
            @NotNull CodeBuilder cob,
            @NotNull String sourceDescriptor,
            @NotNull String targetDescriptor) {
        // The computational type of byte/char/short is int, so they collapse to 'I' as a conversion
        // source.
        char source = computationalType(sourceDescriptor.charAt(0));
        char target = targetDescriptor.charAt(0);
        switch (target) {
            case 'I', 'J', 'F', 'D', 'B', 'C', 'S' -> {}
            default ->
                    throw new UnsupportedOperationException(
                            "cast to '" + targetDescriptor + "' is not supported");
        }
        switch (source) {
            case 'I', 'J', 'F', 'D' -> {}
            default ->
                    throw new UnsupportedOperationException(
                            "cannot convert source category '" + source + "' to '" + target + "'");
        }
        cob.conversion(Jvm.kind(sourceDescriptor), Jvm.kind(targetDescriptor));
    }

    /** The computational type character (JVMS §2.11.1): byte/char/short/boolean compute as {@code int}. */
    private static char computationalType(char descriptor) {
        return switch (descriptor) {
            case 'B', 'C', 'S', 'Z' -> 'I';
            default -> descriptor;
        };
    }

    /** Whether a descriptor's leading character denotes a reference type (object or array). */
    private static boolean isReference(char descriptor) {
        return descriptor == 'L' || descriptor == '[';
    }

    /**
     * Lowers a branch-free unary operation: {@code +} is a numeric no-op; {@code -} negates
     * ({@code INEG}/{@code LNEG}/{@code FNEG}/{@code DNEG}); {@code ~} is {@code x ^ -1} (integral only);
     * {@code !} is {@code b ^ 1} (boolean as int 0/1). The lvalue-mutating {@code ++}/{@code --} (with
     * prefix/postfix semantics) are a later sub-slice and fail fast.
     */
    private void emitUnaryOperation(
            @NotNull CodeBuilder cob,
            @NotNull UnaryOperationExpression unary,
            @NotNull LoweringContext context) {
        KekropExpression operand = unary.getExpression();
        switch (unary.getOperator()) {
            case PLUS ->
                    // Unary plus on a numeric value is a no-op: just lower the operand.
                    emit(cob, operand, context);
            case MINUS -> {
                emit(cob, operand, context);
                TypeKind kind = arithmeticKind(ExpressionTypes.descriptorOf(operand));
                operator(
                        cob,
                        switch (kind) {
                            case LONG -> Opcode.LNEG;
                            case FLOAT -> Opcode.FNEG;
                            case DOUBLE -> Opcode.DNEG;
                            default -> Opcode.INEG;
                        });
            }
            case BITWISE_COMPLEMENT -> emitComplement(cob, operand, context);
            // ++/-- mutate an lvalue and yield a value (prefix: new, postfix: old). The mutation is
            // shared
            // with the expression-statement form (StatementEmitter), which discards the value.
            case INCREMENT, DECREMENT -> emitIncrementDecrement(cob, unary, context, true);
            case NOT -> {
                // Logical not of a boolean (int 0/1): b ^ 1 flips it without a branch. IXOR is
                // int-only, so a
                // category-2 (long/double) or float operand would make the byte-code structurally
                // invalid;
                // guard fail-fast mirroring emitComplement rather than emit silently-wrong
                // byte-code.
                emit(cob, operand, context);
                String descriptor = ExpressionTypes.descriptorOf(operand);
                switch (descriptor.charAt(0)) {
                    case 'Z', 'I', 'B', 'C', 'S' -> {
                        cob.iconst_1();
                        cob.ixor();
                    }
                    default ->
                            throw new UnsupportedOperationException(
                                    "logical not requires a boolean operand, got '"
                                            + descriptor
                                            + "'");
                }
            }
            default ->
                    throw new UnsupportedOperationException(
                            "unary '" + unary.getOperator().getSymbol() + "' is a later sub-slice");
        }
    }

    /**
     * Lowers a bitwise complement {@code ~x} as {@code x ^ -1} on an integral operand: {@code int}-category
     * via {@code -1; IXOR}, {@code long} via {@code -1L; LXOR}. A non-integral operand fails fast.
     */
    private void emitComplement(
            @NotNull CodeBuilder cob,
            @NotNull KekropExpression operand,
            @NotNull LoweringContext context) {
        emit(cob, operand, context);
        String descriptor = ExpressionTypes.descriptorOf(operand);
        switch (descriptor.charAt(0)) {
            case 'I', 'B', 'C', 'S' -> {
                cob.loadConstant(-1);
                cob.ixor();
            }
            case 'J' -> {
                cob.loadConstant(-1L);
                cob.lxor();
            }
            default ->
                    throw new UnsupportedOperationException(
                            "bitwise complement requires an integral operand, got '"
                                    + descriptor
                                    + "'");
        }
    }

    /**
     * Lowers a {@code ++}/{@code --} on a numeric lvalue, optionally leaving the expression's
     * value on the stack ({@code produceValue}). The lvalue is a local variable, a field or an array
     * element:
     * <ul>
     * <li>an {@code int} <strong>local</strong> uses {@code iinc} (no operand-stack traffic); any other
     * numeric local uses load-op-store ({@link #emitWideningIncrement});</li>
     * <li>a <strong>field</strong> ({@link #emitFieldIncrement}) or <strong>array element</strong>
     * ({@link #emitArrayIncrement}) uses read-modify-write, duplicating the result value past the
     * receiver / array+index with the right {@code dup_x*} ({@link #emitReadModifyWrite}).</li>
     * </ul>
     * The step is the typed {@code 1} then the typed add/sub, narrowed back ({@code i2b}/{@code i2c}/{@code i2s})
     * for a {@code byte}/{@code char}/{@code short}. Prefix yields the new value, postfix the old (only when a
     * value is produced). A non-lvalue or non-numeric operand fails fast. Shared by the expression form
     * ({@link #emitUnaryOperation}) and the expression-statement form ({@link StatementEmitter}).
     */
    void emitIncrementDecrement(
            @NotNull CodeBuilder cob,
            @NotNull UnaryOperationExpression unary,
            @NotNull LoweringContext context,
            boolean produceValue) {
        KekropExpression target = unary.getExpression();
        boolean increment = unary.getOperator() == UnaryOperator.INCREMENT;
        boolean prefix = unary.isPrefix();

        switch (target) {
            case LocalVariableReferenceExpression localReference -> {
                KekropLocalVariable local = localReference.getLocalVariable();
                KekropType type = local.getType();
                String descriptor = DescriptorErasure.erasedDescriptor(type);
                int slot = context.slotOf(local);
                // An int local is the iinc fast path; every other numeric local goes through
                // load-op-store.
                if (descriptor.equals("I")) {
                    emitIntIncrement(cob, slot, increment ? 1 : -1, prefix, produceValue);
                    return;
                }
                requireNumericLvalue(descriptor);
                emitWideningIncrement(cob, slot, descriptor, increment, prefix, produceValue);
            }
            case FieldAccessorExpression fieldAccess ->
                    emitFieldIncrement(cob, fieldAccess, increment, prefix, produceValue, context);
            case ArrayAccessExpression arrayAccess ->
                    emitArrayIncrement(cob, arrayAccess, increment, prefix, produceValue, context);
            default ->
                    throw new UnsupportedOperationException(
                            "'"
                                    + unary.getOperator().getSymbol()
                                    + "' requires a local, field or array-element "
                                    + "lvalue, got "
                                    + target.getClass().getName());
        }
    }

    /**
     * Lowers a {@code ++}/{@code --} on a field lvalue by read-modify-write. A static field has no
     * address on the stack ({@code getstatic}/{@code putstatic}); an instance field pushes its receiver first,
     * which {@link #emitReadModifyWrite} duplicates so the same object serves the {@code getfield} and the
     * {@code putfield}.
     */
    private void emitFieldIncrement(
            @NotNull CodeBuilder cob,
            @NotNull FieldAccessorExpression fieldAccess,
            boolean increment,
            boolean prefix,
            boolean produceValue,
            @NotNull LoweringContext context) {
        KekropField field = fieldAccess.getField();
        String descriptor = DescriptorErasure.accessDescriptor(fieldAccess);
        requireNumericLvalue(descriptor);
        ClassDesc owner = Jvm.ofInternalName(FieldAccess.ownerInternalName(fieldAccess, context));
        String name = field.getName();
        ClassDesc fieldType = Jvm.classDesc(descriptor);
        if (field.isStatic()) {
            emitReadModifyWrite(
                    cob,
                    descriptor,
                    0,
                    increment,
                    prefix,
                    produceValue,
                    () -> cob.getstatic(owner, name, fieldType),
                    () -> cob.putstatic(owner, name, fieldType));
            return;
        }
        emit(cob, receiverOf(fieldAccess), context);
        emitReadModifyWrite(
                cob,
                descriptor,
                1,
                increment,
                prefix,
                produceValue,
                () -> cob.getfield(owner, name, fieldType),
                () -> cob.putfield(owner, name, fieldType));
    }

    /**
     * Lowers a {@code ++}/{@code --} on an array-element lvalue by read-modify-write: the array
     * reference and index are pushed (and guarded int), then {@link #emitReadModifyWrite} duplicates that
     * two-slot address so the same {@code arrayref}/{@code index} serves the array load and the
     * array store.
     */
    private void emitArrayIncrement(
            @NotNull CodeBuilder cob,
            @NotNull ArrayAccessExpression arrayAccess,
            boolean increment,
            boolean prefix,
            boolean produceValue,
            @NotNull LoweringContext context) {
        emit(cob, arrayAccess.getTarget(), context);
        emitAbove(cob, arrayAccess.getIndex(), context);
        ArrayAccess.requireIntIndex(ExpressionTypes.descriptorOf(arrayAccess.getIndex()));
        String elementDescriptor = ExpressionTypes.descriptorOf(arrayAccess);
        requireNumericLvalue(elementDescriptor);
        TypeKind elementKind = Jvm.kind(elementDescriptor);
        emitReadModifyWrite(
                cob,
                elementDescriptor,
                2,
                increment,
                prefix,
                produceValue,
                () -> cob.arrayLoad(elementKind),
                () -> cob.arrayStore(elementKind));
    }

    /**
     * The read-modify-write core shared by the field and array {@code ++}/{@code --}. With the
     * lvalue's address ({@code base} slots: 0 for a static field, 1 for an instance field's receiver, 2 for an
     * array's {@code arrayref}+{@code index}) already on the stack, it duplicates the address (so one copy
     * feeds the read and one the write), runs {@code emitRead}, applies the typed step, and runs
     * {@code emitWrite}. When a value is produced it is woven below the address with the matching
     * {@code dup_x*}: postfix duplicates the old value right after the read, prefix the new value right before
     * the write.
     */
    private void emitReadModifyWrite(
            @NotNull CodeBuilder cob,
            @NotNull String valueDescriptor,
            int base,
            boolean increment,
            boolean prefix,
            boolean produceValue,
            @NotNull Runnable emitRead,
            @NotNull Runnable emitWrite) {
        TypeKind kind = Jvm.kind(valueDescriptor);
        boolean category2 = kind.slotSize() == 2;

        dupAddress(cob, base);
        emitRead.run();
        if (produceValue && !prefix) {
            // Postfix: keep the old value below the address so it survives the write.
            dupValueUnder(cob, base, category2);
        }
        pushNumericOne(cob, kind);
        operator(
                cob,
                arithmeticOpcode(
                        increment ? BinaryOperator.PLUS : BinaryOperator.MINUS,
                        arithmeticKind(valueDescriptor)));
        narrowToSubInt(cob, kind);
        if (produceValue && prefix) {
            // Prefix: keep the new value below the address so it survives the write.
            dupValueUnder(cob, base, category2);
        }
        emitWrite.run();
    }

    /** Duplicates an lvalue address of {@code base} slots (0: nothing, 1: {@code dup}, 2: {@code dup2}). */
    private static void dupAddress(@NotNull CodeBuilder cob, int base) {
        switch (base) {
            case 0:
                break;
            case 1:
                cob.dup();
                break;
            case 2:
                cob.dup2();
                break;
            default:
                throw new BytecodeException("Unsupported lvalue address width " + base);
        }
    }

    /**
     * Weaves a copy of the result value (one or two slots) below an lvalue address of {@code base} slots with
     * the matching {@code dup}/{@code dup2}/{@code dup_x1}/{@code dup_x2}/{@code dup2_x1}/{@code dup2_x2}, so
     * it survives the store that consumes the address (JVMS §6.5).
     */
    private static void dupValueUnder(@NotNull CodeBuilder cob, int base, boolean category2) {
        switch (base) {
            case 0 -> {
                if (category2) {
                    cob.dup2();
                } else {
                    cob.dup();
                }
            }
            case 1 -> {
                if (category2) {
                    cob.dup2_x1();
                } else {
                    cob.dup_x1();
                }
            }
            case 2 -> {
                if (category2) {
                    cob.dup2_x2();
                } else {
                    cob.dup_x2();
                }
            }
            default -> throw new BytecodeException("Unsupported lvalue address width " + base);
        }
    }

    /** Guards that a {@code ++}/{@code --} lvalue is numeric; a reference (or {@code void}) operand fails fast. */
    private static void requireNumericLvalue(@NotNull String descriptor) {
        switch (descriptor.charAt(0)) {
            case 'I':
            case 'J':
            case 'F':
            case 'D':
            case 'B':
            case 'C':
            case 'S':
                return;
            default:
                throw new UnsupportedOperationException(
                        "++/-- requires a numeric lvalue, got '" + descriptor + "'");
        }
    }

    /**
     * Lowers an {@code int}-local {@code ++}/{@code --} via {@code iinc}: the pure mutation is
     * {@code iinc slot, delta} with no operand-stack traffic; a value-producing prefix is {@code iinc} then
     * {@code iload} (the new value), a postfix is {@code iload} then {@code iinc} (the old value).
     */
    private static void emitIntIncrement(
            @NotNull CodeBuilder cob, int slot, int delta, boolean prefix, boolean produceValue) {
        if (!produceValue) {
            cob.iinc(slot, delta);
            return;
        }
        if (prefix) {
            cob.iinc(slot, delta);
            cob.iload(slot);
        } else {
            cob.iload(slot);
            cob.iinc(slot, delta);
        }
    }

    /**
     * Lowers a non-{@code int} numeric local {@code ++}/{@code --} by load-op-store: load the
     * current value, push the typed {@code 1}, apply the typed add/sub, narrow back for a
     * {@code byte}/{@code char}/{@code short}, then store. When a value is produced it is duplicated on the
     * correct side of the store — postfix keeps the old value (duplicated before the update), prefix the new
     * (duplicated after).
     */
    private void emitWideningIncrement(
            @NotNull CodeBuilder cob,
            int slot,
            @NotNull String descriptor,
            boolean increment,
            boolean prefix,
            boolean produceValue) {
        TypeKind kind = Jvm.kind(descriptor);
        boolean category2 = kind.slotSize() == 2;

        cob.loadLocal(kind, slot);
        if (produceValue && !prefix) {
            // Postfix: the result is the old value — duplicate it past the update that follows.
            dupValueUnder(cob, 0, category2);
        }
        pushNumericOne(cob, kind);
        operator(
                cob,
                arithmeticOpcode(
                        increment ? BinaryOperator.PLUS : BinaryOperator.MINUS,
                        arithmeticKind(descriptor)));
        narrowToSubInt(cob, kind);
        if (produceValue && prefix) {
            // Prefix: the result is the new value — duplicate it before the store consumes it.
            dupValueUnder(cob, 0, category2);
        }
        cob.storeLocal(kind, slot);
    }

    /** Pushes the typed constant {@code 1} for a {@code ++}/{@code --} step, keyed by the operand's category. */
    private static void pushNumericOne(@NotNull CodeBuilder cob, @NotNull TypeKind kind) {
        switch (kind) {
            case LONG -> cob.loadConstant(1L);
            case FLOAT -> cob.loadConstant(1.0f);
            case DOUBLE -> cob.loadConstant(1.0d);
            default -> cob.loadConstant(1); // int-category: byte/char/short
        }
    }

    /**
     * Narrows an int-category result back to {@code byte}/{@code char}/{@code short} after a {@code ++}/{@code --}
     * step ({@code i2b}/{@code i2c}/{@code i2s}); {@code int}/{@code long}/{@code float}/{@code double} need none.
     */
    private static void narrowToSubInt(@NotNull CodeBuilder cob, @NotNull TypeKind kind) {
        switch (kind) {
            case BYTE, CHAR, SHORT -> cob.conversion(TypeKind.INT, kind);
            default -> {}
        }
    }

    /**
     * Lowers a binary <strong>arithmetic</strong> operation: the left operand, then the right, then the
     * type-keyed instruction ({@code IADD}/{@code LADD}/{@code FADD}/{@code DADD} and the {@code SUB}/{@code MUL}/
     * {@code DIV}/{@code REM} families). Both operands must share a numeric
     * category — the writer performs no implicit promotion (a model author inserts an explicit cast) — so a
     * mismatch fails fast, as do the comparison/logical operators (which branch and arrive with a later slice).
     */
    private void emitBinaryOperation(
            @NotNull CodeBuilder cob,
            @NotNull BinaryOperationExpression binary,
            @NotNull LoweringContext context) {
        requireArithmeticOperator(binary.getOperator());
        TypeKind leftKind = arithmeticKind(ExpressionTypes.descriptorOf(binary.getLeft()));
        TypeKind rightKind = arithmeticKind(ExpressionTypes.descriptorOf(binary.getRight()));
        if (leftKind != rightKind) {
            throw new UnsupportedOperationException(
                    "both operands of '"
                            + binary.getOperator().getSymbol()
                            + "' must share a "
                            + "numeric type; the writer performs no implicit promotion (insert a cast)");
        }

        emit(cob, binary.getLeft(), context);
        emitAbove(cob, binary.getRight(), context);
        operator(cob, arithmeticOpcode(binary.getOperator(), leftKind));
    }

    /**
     * Materialises a boolean expression (a comparison or {@code &&}/{@code ||}) as the {@code int} value
     * {@code 0}/{@code 1} on the operand stack: branch on the condition, push {@code 1} on the
     * true path and {@code 0} on the false path, joining at the end label (the {@code CodeBuilder} describes the
     * merge in the stack-map frame). This is one of the places that need labels: the jump code of
     * {@code &&}/{@code ||} targets them.
     */
    private void materializeBoolean(
            @NotNull CodeBuilder cob,
            @NotNull BinaryOperationExpression binary,
            @NotNull LoweringContext context) {
        context.requireFrameAllowed();
        context.requireNoOperandsBelow("comparison or &&/|| used as a value");
        Label falseLabel = cob.newLabel();
        Label endLabel = cob.newLabel();
        emitConditionalJump(cob, binary, falseLabel, false, context);
        cob.iconst_1();
        cob.goto_(endLabel);
        context.bind(cob, falseLabel);
        cob.iconst_0();
        context.bind(cob, endLabel);
    }

    /**
     * Materialises a ternary {@code condition ? a : b}: branch on the condition, evaluate the
     * chosen arm, and join at the end label. The result type is taken from the AST
     * (the true arm); both arms must share a JVM category, and two references must be the same type (no
     * least-upper-bound computation in the emitter).
     */
    private void materializeTernary(
            @NotNull CodeBuilder cob,
            @NotNull ConditionalExpression ternary,
            @NotNull LoweringContext context) {
        KekropExpression trueExpression = ternary.getTrueExpression();
        KekropExpression falseExpression = ternary.getFalseExpression();
        String trueDescriptor = ExpressionTypes.descriptorOf(trueExpression);
        String falseDescriptor = ExpressionTypes.descriptorOf(falseExpression);
        if (comparisonCategory(trueDescriptor) != comparisonCategory(falseDescriptor)) {
            throw new UnsupportedOperationException(
                    "both arms of a ternary must share a JVM category, got '"
                            + trueDescriptor
                            + "' and '"
                            + falseDescriptor
                            + "'");
        }
        boolean reference = trueDescriptor.charAt(0) == 'L' || trueDescriptor.charAt(0) == '[';
        if (reference && !trueDescriptor.equals(falseDescriptor)) {
            throw new UnsupportedOperationException(
                    "a ternary with two different reference types needs a common-supertype merge, "
                            + "a later sub-slice (got '"
                            + trueDescriptor
                            + "' and '"
                            + falseDescriptor
                            + "')");
        }

        context.requireFrameAllowed();
        context.requireNoOperandsBelow("ternary ?:");
        Label falseLabel = cob.newLabel();
        Label endLabel = cob.newLabel();
        emitConditionalJump(cob, ternary.getCondition(), falseLabel, false, context);
        emit(cob, trueExpression, context);
        cob.goto_(endLabel);
        context.bind(cob, falseLabel);
        emit(cob, falseExpression, context);
        context.bind(cob, endLabel);
    }

    /**
     * Lowers a boolean condition as a conditional jump to {@code target} — taken when the condition evaluates
     * to {@code jumpWhenTrue}. Drives the structured statements (an {@code if} jumps to its false target,
     * a {@code do-while} jumps back to the body on true) and the boolean/ternary value
     * materialisation above. A comparison goes straight to the matching branch ({@link #emitComparisonJump});
     * {@code &&}/{@code ||} short-circuit ({@link #emitAndJump}/{@link #emitOrJump}); {@code !} flips the
     * direction; any other boolean value (a local/field/call/literal/ternary) is lowered and tested with
     * {@code IFNE}/{@code IFEQ}.
     */
    void emitConditionalJump(
            @NotNull CodeBuilder cob,
            @NotNull KekropExpression condition,
            @NotNull Label target,
            boolean jumpWhenTrue,
            @NotNull LoweringContext context) {
        if (condition instanceof BinaryOperationExpression binary) {
            BinaryOperator operator = binary.getOperator();
            if (isComparison(operator)) {
                emitComparisonJump(cob, binary, target, jumpWhenTrue, context);
                return;
            }
            if (operator == BinaryOperator.AND) {
                emitAndJump(cob, binary, target, jumpWhenTrue, context);
                return;
            }
            if (operator == BinaryOperator.OR) {
                emitOrJump(cob, binary, target, jumpWhenTrue, context);
                return;
            }
        }
        if (condition instanceof UnaryOperationExpression unary
                && unary.getOperator() == UnaryOperator.NOT) {
            // !x branches with the opposite truth — no value materialised.
            emitConditionalJump(cob, unary.getExpression(), target, !jumpWhenTrue, context);
            return;
        }
        // Any other boolean value (incl. a ternary): lower it to an int 0/1, then branch on
        // non-zero/zero.
        String descriptor = ExpressionTypes.descriptorOf(condition);
        switch (descriptor.charAt(0)) {
            case 'Z':
            case 'I':
            case 'B':
            case 'C':
            case 'S':
                {
                    emit(cob, condition, context);
                    cob.branch(jumpWhenTrue ? Opcode.IFNE : Opcode.IFEQ, target);
                    return;
                }
            default:
                throw new UnsupportedOperationException(
                        "a condition must be a boolean, got descriptor '" + descriptor + "'");
        }
    }

    /**
     * Short-circuits {@code a && b} as a jump to {@code target} when the conjunction equals {@code jumpWhenTrue}.
     * Jump-on-false needs no extra label ({@code if !a goto target; if !b goto target}); jump-on-true uses a
     * skip label ({@code if !a goto skip; if b goto target; skip:}) so {@code a} short-circuits the test of
     * {@code b}.
     */
    private void emitAndJump(
            @NotNull CodeBuilder cob,
            @NotNull BinaryOperationExpression binary,
            @NotNull Label target,
            boolean jumpWhenTrue,
            @NotNull LoweringContext context) {
        KekropExpression left = binary.getLeft();
        KekropExpression right = binary.getRight();
        if (jumpWhenTrue) {
            Label skip = cob.newLabel();
            emitConditionalJump(cob, left, skip, false, context);
            emitConditionalJump(cob, right, target, true, context);
            context.bindBranchTarget(cob, skip);
            return;
        }
        emitConditionalJump(cob, left, target, false, context);
        emitConditionalJump(cob, right, target, false, context);
    }

    /**
     * Short-circuits {@code a || b} as a jump to {@code target} when the disjunction equals {@code jumpWhenTrue}.
     * Jump-on-true needs no extra label ({@code if a goto target; if b goto target}); jump-on-false uses a skip
     * label ({@code if a goto skip; if !b goto target; skip:}) so {@code a} short-circuits the test of {@code b}.
     */
    private void emitOrJump(
            @NotNull CodeBuilder cob,
            @NotNull BinaryOperationExpression binary,
            @NotNull Label target,
            boolean jumpWhenTrue,
            @NotNull LoweringContext context) {
        KekropExpression left = binary.getLeft();
        KekropExpression right = binary.getRight();
        if (jumpWhenTrue) {
            emitConditionalJump(cob, left, target, true, context);
            emitConditionalJump(cob, right, target, true, context);
            return;
        }
        Label skip = cob.newLabel();
        emitConditionalJump(cob, left, skip, true, context);
        emitConditionalJump(cob, right, target, false, context);
        context.bindBranchTarget(cob, skip);
    }

    /**
     * Lowers a comparison as a jump to {@code target} taken when the comparison result equals
     * {@code jumpWhenTrue}: a reference {@code ==}/{@code !=} against {@code null} →
     * {@code IFNULL}/{@code IFNONNULL}; an int comparison → the matching {@code IF_ICMP*}; a reference
     * {@code ==}/{@code !=} between two references → {@code IF_ACMPEQ}/{@code IF_ACMPNE}; a
     * {@code long}/{@code float}/{@code double} comparison → a {@code cmp} instruction reducing both operands
     * to an int −1/0/1 ({@link #emitWideComparison}) followed by a branch-against-zero
     * ({@link #zeroComparisonOpcode}). Operands of different categories, or an ordering operator on
     * references, fail fast.
     */
    private void emitComparisonJump(
            @NotNull CodeBuilder cob,
            @NotNull BinaryOperationExpression binary,
            @NotNull Label target,
            boolean jumpWhenTrue,
            @NotNull LoweringContext context) {
        KekropExpression left = binary.getLeft();
        KekropExpression right = binary.getRight();
        BinaryOperator operator = binary.getOperator();

        // A null comparison tests one operand against the null literal: only ==/!= are valid; lower
        // the
        // non-null operand and branch on the null-ness that makes the comparison equal
        // jumpWhenTrue.
        boolean leftNull = left instanceof NullExpression;
        boolean rightNull = right instanceof NullExpression;
        if (leftNull || rightNull) {
            requireEqualityOperator(operator, "a null comparison");
            KekropExpression operand = leftNull ? right : left;
            emit(cob, operand, context);
            // `x == null` is true when x is null (IFNULL); `x != null` inverts; jumpWhenTrue==false
            // inverts again.
            boolean branchOnNull = (operator == BinaryOperator.EQUAL) == jumpWhenTrue;
            cob.branch(branchOnNull ? Opcode.IFNULL : Opcode.IFNONNULL, target);
            return;
        }

        char leftCategory = comparisonCategory(ExpressionTypes.descriptorOf(left));
        char rightCategory = comparisonCategory(ExpressionTypes.descriptorOf(right));
        if (leftCategory != rightCategory) {
            throw new UnsupportedOperationException(
                    "both operands of '"
                            + operator.getSymbol()
                            + "' must share a category, got '"
                            + leftCategory
                            + "' and '"
                            + rightCategory
                            + "'");
        }

        emit(cob, left, context);
        emitAbove(cob, right, context);
        switch (leftCategory) {
            case 'I':
                cob.branch(intComparisonOpcode(operator, jumpWhenTrue), target);
                return;
            case 'L':
                {
                    requireEqualityOperator(operator, "a reference comparison");
                    boolean branchOnEqual = (operator == BinaryOperator.EQUAL) == jumpWhenTrue;
                    cob.branch(branchOnEqual ? Opcode.IF_ACMPEQ : Opcode.IF_ACMPNE, target);
                    return;
                }
            case 'J':
            case 'F':
            case 'D':
                // No single JVM branch compares two wide operands: a cmp instruction reduces them
                // to an int
                // -1/0/1, then a branch-against-zero matches the operator (the cmp variant fixes
                // NaN semantics).
                emitWideComparison(cob, leftCategory, operator);
                cob.branch(zeroComparisonOpcode(operator, jumpWhenTrue), target);
                return;
            default:
                throw new UnsupportedOperationException(
                        "unsupported comparison operand category '" + leftCategory + "'");
        }
    }

    /** Whether {@code operator} yields a boolean by branching (a comparison or short-circuit {@code &&}/{@code ||}). */
    private static boolean isBooleanOperator(@NotNull BinaryOperator operator) {
        return isComparison(operator)
                || operator == BinaryOperator.AND
                || operator == BinaryOperator.OR;
    }

    /** Whether {@code operator} is a relational/equality comparison (yields a boolean by branching). */
    private static boolean isComparison(@NotNull BinaryOperator operator) {
        return switch (operator) {
            case EQUAL, NOT_EQUAL, LESS, LESS_EQUAL, GREATER, GREATER_EQUAL -> true;
            default -> false;
        };
    }

    /**
     * The comparison category of an operand's erased descriptor: {@code 'I'} for an int-category type
     * (int/boolean/byte/char/short), {@code 'L'} for a reference (object/array), or the raw descriptor
     * character ({@code 'J'}/{@code 'F'}/{@code 'D'}) for the wide primitives.
     */
    private static char comparisonCategory(@NotNull String descriptor) {
        return switch (descriptor.charAt(0)) {
            case 'I', 'Z', 'B', 'C', 'S' -> 'I';
            case 'L', '[' -> 'L';
            default -> descriptor.charAt(0);
        };
    }

    /**
     * The {@code IF_ICMP*} opcode that branches when an int comparison's result equals {@code jumpWhenTrue}:
     * the direct relation when {@code true} ({@code <}→{@code LT}, …), the negated relation when {@code false}
     * ({@code <}→{@code GE}, …).
     */
    private static Opcode intComparisonOpcode(
            @NotNull BinaryOperator operator, boolean jumpWhenTrue) {
        return switch (negateUnless(operator, jumpWhenTrue)) {
            case EQUAL -> Opcode.IF_ICMPEQ;
            case NOT_EQUAL -> Opcode.IF_ICMPNE;
            case LESS -> Opcode.IF_ICMPLT;
            case LESS_EQUAL -> Opcode.IF_ICMPLE;
            case GREATER -> Opcode.IF_ICMPGT;
            case GREATER_EQUAL -> Opcode.IF_ICMPGE;
            default ->
                    throw new UnsupportedOperationException(
                            "'" + operator.getSymbol() + "' is not an int comparison");
        };
    }

    /**
     * The single-operand {@code IF<cond>} opcode that branches when an int (the result of a {@code cmp}
     * instruction, {@link #emitWideComparison}) relates to zero as the comparison demands — the direct
     * relation when {@code jumpWhenTrue} ({@code <}→{@code IFLT}, …), the negated relation otherwise
     * ({@code <}→{@code IFGE}, …).
     */
    private static Opcode zeroComparisonOpcode(
            @NotNull BinaryOperator operator, boolean jumpWhenTrue) {
        return switch (negateUnless(operator, jumpWhenTrue)) {
            case EQUAL -> Opcode.IFEQ;
            case NOT_EQUAL -> Opcode.IFNE;
            case LESS -> Opcode.IFLT;
            case LESS_EQUAL -> Opcode.IFLE;
            case GREATER -> Opcode.IFGT;
            case GREATER_EQUAL -> Opcode.IFGE;
            default ->
                    throw new UnsupportedOperationException(
                            "'" + operator.getSymbol() + "' is not a comparison");
        };
    }

    /**
     * The relation to branch on: {@code operator} itself when the jump is taken on {@code true}, its negation
     * ({@code <}→{@code >=}, {@code ==}→{@code !=}, …) when taken on {@code false}. A non-comparison operator is
     * returned unchanged, for the caller to reject.
     */
    @NotNull
    private static BinaryOperator negateUnless(
            @NotNull BinaryOperator operator, boolean jumpWhenTrue) {
        if (jumpWhenTrue) {
            return operator;
        }
        return switch (operator) {
            case EQUAL -> BinaryOperator.NOT_EQUAL;
            case NOT_EQUAL -> BinaryOperator.EQUAL;
            case LESS -> BinaryOperator.GREATER_EQUAL;
            case LESS_EQUAL -> BinaryOperator.GREATER;
            case GREATER -> BinaryOperator.LESS_EQUAL;
            case GREATER_EQUAL -> BinaryOperator.LESS;
            default -> operator;
        };
    }

    /**
     * Emits the {@code LCMP}/{@code FCMP*}/{@code DCMP*} instruction that reduces two wide operands of the given
     * category to an int −1/0/1 ahead of a branch-against-zero. {@code long} is totally ordered ({@code LCMP}).
     * For {@code float}/{@code double} the {@code CMPL} vs {@code CMPG} variant is chosen so a {@code NaN}
     * operand yields the value that makes the comparison <em>false</em> (JLS §15.20.1): {@code <}/{@code <=}
     * use {@code *CMPG} (NaN → +1, never {@code < 0}/{@code <= 0}); {@code >}/{@code >=} use {@code *CMPL}
     * (NaN → −1, never {@code > 0}/{@code >= 0}); {@code ==}/{@code !=} are NaN-correct with either, so
     * {@code *CMPL} is used. The variant depends on the source operator only, never on the branch direction.
     */
    private static void emitWideComparison(
            @NotNull CodeBuilder cob, char category, @NotNull BinaryOperator operator) {
        boolean useG = operator == BinaryOperator.LESS || operator == BinaryOperator.LESS_EQUAL;
        switch (category) {
            case 'J' -> cob.lcmp();
            case 'F' -> {
                if (useG) {
                    cob.fcmpg();
                } else {
                    cob.fcmpl();
                }
            }
            case 'D' -> {
                if (useG) {
                    cob.dcmpg();
                } else {
                    cob.dcmpl();
                }
            }
            default ->
                    throw new UnsupportedOperationException(
                            "'" + category + "' is not a wide numeric category");
        }
    }

    /** Guards that {@code operator} is {@code ==} or {@code !=}; an ordering operator on references fails fast. */
    private static void requireEqualityOperator(
            @NotNull BinaryOperator operator, @NotNull String context) {
        if (operator != BinaryOperator.EQUAL && operator != BinaryOperator.NOT_EQUAL) {
            throw new UnsupportedOperationException(
                    context + " supports only == and !=, not '" + operator.getSymbol() + "'");
        }
    }

    /** Guards that {@code operator} is an arithmetic operator; any other fails fast. */
    private static void requireArithmeticOperator(@NotNull BinaryOperator operator) {
        switch (operator) {
            case PLUS, MINUS, MULTIPLY, DIVIDE, MODULO -> {}
            default ->
                    throw new UnsupportedOperationException(
                            "operator '"
                                    + operator.getSymbol()
                                    + "' is not yet supported "
                                    + "(comparison/logical operators need branching)");
        }
    }

    /**
     * The typed arithmetic instruction for an arithmetic operator on a value of {@code kind} (int, long, float or
     * double — {@link #arithmeticKind}).
     */
    @NotNull
    private static Opcode arithmeticOpcode(
            @NotNull BinaryOperator operator, @NotNull TypeKind kind) {
        requireArithmeticOperator(operator);
        return switch (operator) {
            case PLUS -> byKind(kind, Opcode.IADD, Opcode.LADD, Opcode.FADD, Opcode.DADD);
            case MINUS -> byKind(kind, Opcode.ISUB, Opcode.LSUB, Opcode.FSUB, Opcode.DSUB);
            case MULTIPLY -> byKind(kind, Opcode.IMUL, Opcode.LMUL, Opcode.FMUL, Opcode.DMUL);
            case DIVIDE -> byKind(kind, Opcode.IDIV, Opcode.LDIV, Opcode.FDIV, Opcode.DDIV);
            default -> byKind(kind, Opcode.IREM, Opcode.LREM, Opcode.FREM, Opcode.DREM);
        };
    }

    /** Picks the instruction of the matching computational type: int, long, float or double. */
    @NotNull
    private static Opcode byKind(
            @NotNull TypeKind kind,
            @NotNull Opcode forInt,
            @NotNull Opcode forLong,
            @NotNull Opcode forFloat,
            @NotNull Opcode forDouble) {
        return switch (kind) {
            case LONG -> forLong;
            case FLOAT -> forFloat;
            case DOUBLE -> forDouble;
            default -> forInt;
        };
    }

    /** Emits an operator instruction (arithmetic, negation) given by its opcode. */
    private static void operator(@NotNull CodeBuilder cob, @NotNull Opcode opcode) {
        cob.with(OperatorInstruction.of(opcode));
    }

    /**
     * The computational kind of a numeric operand: int for int/byte/char/short, else long, float or double.
     * A non-numeric operand fails fast.
     */
    @NotNull
    private static TypeKind arithmeticKind(@NotNull String descriptor) {
        return switch (descriptor.charAt(0)) {
            case 'I', 'B', 'C', 'S' -> TypeKind.INT;
            case 'J' -> TypeKind.LONG;
            case 'F' -> TypeKind.FLOAT;
            case 'D' -> TypeKind.DOUBLE;
            default ->
                    throw new UnsupportedOperationException(
                            "arithmetic requires a numeric operand, got descriptor '"
                                    + descriptor
                                    + "'");
        };
    }

    /**
     * Lowers a field read: a static field is {@code getstatic} (pushes the field value); an instance field is
     * the receiver followed by {@code getfield}. The owner and descriptor are derived from the modeled field
     * plus the context ({@link FieldAccess}).
     */
    private void emitFieldRead(
            @NotNull CodeBuilder cob,
            @NotNull FieldAccessorExpression fieldAccess,
            @NotNull LoweringContext context) {
        KekropField field = fieldAccess.getField();
        ClassDesc owner = Jvm.ofInternalName(FieldAccess.ownerInternalName(fieldAccess, context));
        ClassDesc fieldType = Jvm.classDesc(DescriptorErasure.accessDescriptor(fieldAccess));
        if (field.isStatic()) {
            cob.getstatic(owner, field.getName(), fieldType);
            return;
        }
        emit(cob, receiverOf(fieldAccess), context);
        cob.getfield(owner, field.getName(), fieldType);
    }

    /**
     * The receiver of an <em>instance</em> field access. {@code getTarget()} is {@code @Nullable} because a
     * static field access carries no receiver; both call sites reach this only after the {@code isStatic()}
     * branch has been taken, so the check states that invariant instead of assuming it.
     */
    @NotNull
    private static KekropExpression receiverOf(@NotNull FieldAccessorExpression fieldAccess) {
        return Objects.requireNonNull(
                fieldAccess.getTarget(),
                "a non-static field access carries a receiver target (a static one is lowered before here)");
    }

    /**
     * Lowers an internal method invocation — {@code invokestatic} for a static callee, or, for an
     * instance callee, the receiver followed by the derived instance opcode. The receiver (if any) and
     * the arguments are lowered left-to-right; the invoke opcode, owner, name and descriptor are all derived
     * from the modeled callee, so no undocumented contract is involved.
     * <p>
     * <strong>Instance-opcode derivation:</strong> a {@code super} receiver → {@code invokespecial} on the
     * modeled superclass; otherwise a {@code private} callee of the generated class itself → {@code invokespecial},
     * an interface owner → {@code invokeinterface}, else {@code invokevirtual} ({@link #emitInstanceInvoke}).
     * An external callee ({@link ExternalMethodInvocationExpression}) is lowered separately by
     * {@link #emitExternalInvocation}, whose opcode comes from the {@link ExternalCallResolver}.
     */
    private void emitInvocation(
            @NotNull CodeBuilder cob,
            @NotNull MethodInvocationExpression invocation,
            @NotNull LoweringContext context) {
        KekropMethod method = invocation.getMethod();
        if (!(method instanceof KekropPlainMethod plainMethod)) {
            throw new UnsupportedOperationException(
                    "only a plain-method invocation is supported, not "
                            + method.getClass().getName());
        }
        KekropExpression receiver = invocation.getTarget();
        boolean isStatic = plainMethod.getModifierList().contains(KekropModifier.STATIC);
        boolean superCall = receiver instanceof SuperExpression;

        // An instance call pushes the receiver first; it sits beneath the arguments.
        if (!isStatic) {
            if (receiver == null) {
                throw new UnsupportedOperationException(
                        "An instance method invocation requires a receiver (e.g. this)");
            }
            emit(cob, receiver, context);
        } else if (receiver != null) {
            throw new UnsupportedOperationException(
                    "A static method invocation must have no receiver");
        }

        // Lower the arguments left-to-right.
        emitArguments(cob, invocation.getArguments(), !isStatic, context);

        ClassDesc owner =
                Jvm.ofInternalName(TypeMapper.toInternalName(plainMethod.getOwnClass().getType()));
        String name = plainMethod.getName();
        MethodTypeDesc type = Jvm.methodType(DescriptorErasure.invocationDescriptor(plainMethod));
        if (isStatic) {
            // A method of an interface needs the interface flag on every opcode (JVMS §4.4.2),
            // invokestatic included.
            cob.invokestatic(
                    owner, name, type, plainMethod.getOwnClass() instanceof KekropInterface);
        } else if (superCall) {
            // super.m(): non-virtual dispatch on the modeled superclass declaring the method (the
            // callee's
            // own class). The interface flag is set when that owner is an interface (a super-call
            // to a default
            // method, e.g. InterfaceName.super.m()).
            boolean ownerIsInterface = plainMethod.getOwnClass() instanceof KekropInterface;
            cob.invokespecial(owner, name, type, ownerIsInterface);
        } else {
            ClassDesc current =
                    Jvm.ofInternalName(TypeMapper.toInternalName(context.owner().getType()));
            emitInstanceInvoke(cob, plainMethod, owner, name, type, owner.equals(current));
        }
    }

    /**
     * Lowers an <strong>external</strong> method invocation (BYTECODE-CALLS-1):
     * a call to a foreign method for which there is no model. The node carries no {@code static}/interface
     * mark — the model "cannot lie" about a method it does not own — so the invoke opcode is supplied by the
     * {@link ExternalCallResolver} threaded through the context. For the instance kinds the receiver is lowered
     * first; then the arguments left-to-right; then the resolved opcode — {@code STATIC} →
     * {@code invokestatic}, {@code VIRTUAL} → {@code invokevirtual}, {@code INTERFACE} → {@code invokeinterface}
     * (the constant-pool reference flagged as an interface member exactly for {@code INTERFACE}). The owner
     * internal name and the method descriptor are built from the node ({@link TypeMapper} /
     * {@link DescriptorErasure}).
     * <p>
     * <strong>{@code super.m()} on an external owner:</strong> super-ness is carried by the
     * <em>receiver</em>, exactly as on the modeled path ({@link #emitInvocation}) — a {@link SuperExpression}
     * target lowers to {@code invokespecial} on the node's declared owner instead of the kind-derived opcode,
     * so an override can call {@code super.toString()} on an external superclass. The interface flag still
     * comes from the resolver ({@code INTERFACE} → the {@code Iface.super.m()} case, where {@code invokespecial}
     * must flag the constant-pool reference as an interface member). A {@code STATIC} resolution combined with
     * a {@code super} receiver is a contract violation and is rejected fail-fast.
     * <p>
     * <strong>Out of scope (fail-fast):</strong> an external {@code <init>}/{@code <clinit>} invocation — a
     * constructor is created via {@link NewExpression}, not a plain invoke; it is rejected by name
     * regardless of the resolved kind.
     */
    private void emitExternalInvocation(
            @NotNull CodeBuilder cob,
            @NotNull ExternalMethodInvocationExpression invocation,
            @NotNull LoweringContext context) {
        String name = invocation.getMethodName();
        if (name.equals("<init>") || name.equals("<clinit>")) {
            // A constructor/initializer is not a plain dispatch target: object creation is
            // NewExpression
            // and a class initializer is never explicitly invoked. Reject by name before consulting
            // the resolver, so no opcode is invented for it (out of scope for external
            // invocations).
            throw new BytecodeException(
                    "an external '"
                            + name
                            + "' invocation is out of scope (use a NewExpression "
                            + "for object creation); it is not lowered as a plain invoke");
        }
        ExternalCallResolver.ExternalCallKind kind = context.externalResolver().resolve(invocation);
        boolean isStatic = kind == ExternalCallResolver.ExternalCallKind.STATIC;
        KekropExpression receiver = invocation.getTarget();
        // Super-ness is carried by the receiver, not by a flag on the node (the model cannot mark a
        // method it
        // does not own): a SuperExpression target means non-virtual dispatch on the node's declared
        // owner.
        boolean superCall = receiver instanceof SuperExpression;
        if (superCall && isStatic) {
            // A super call is by definition an instance call, so a STATIC resolution contradicts
            // the receiver.
            // Fail fast rather than silently dropping either the receiver or the super semantics.
            throw new BytecodeException(
                    "An external super."
                            + name
                            + "() invocation is an instance call, but the resolver "
                            + "reported kind STATIC for owner '"
                            + TypeMapper.toInternalName(invocation.getOwnerType())
                            + "'");
        }

        // An instance call pushes the receiver first; it sits beneath the arguments.
        if (!isStatic) {
            if (receiver == null) {
                throw new BytecodeException(
                        "An instance external method invocation requires a receiver (resolved kind "
                                + kind
                                + ")");
            }
            emit(cob, receiver, context);
        } else if (receiver != null) {
            throw new BytecodeException(
                    "A static external method invocation must have no receiver");
        }

        // Lower the arguments left-to-right (as emitInvocation does).
        emitArguments(cob, invocation.getArguments(), !isStatic, context);

        ClassDesc owner = Jvm.ofInternalName(TypeMapper.toInternalName(invocation.getOwnerType()));
        MethodTypeDesc type = Jvm.methodType(DescriptorErasure.externalDescriptor(invocation));
        // The constant-pool reference is flagged as an interface member exactly when the resolver
        // says the
        // owner is an interface — that stays true for a super call (the Iface.super.m() case),
        // where the
        // owner is named explicitly by the node and invokespecial must carry the interface flag.
        boolean isInterface = kind == ExternalCallResolver.ExternalCallKind.INTERFACE;
        Opcode opcode = superCall ? Opcode.INVOKESPECIAL : externalInvokeOpcode(kind);
        cob.invoke(opcode, owner, name, type, isInterface);
    }

    /** The invoke opcode for an external call's resolved {@link ExternalCallResolver.ExternalCallKind}. */
    private static Opcode externalInvokeOpcode(
            @NotNull ExternalCallResolver.ExternalCallKind kind) {
        return switch (kind) {
            case STATIC -> Opcode.INVOKESTATIC;
            case VIRTUAL -> Opcode.INVOKEVIRTUAL;
            case INTERFACE -> Opcode.INVOKEINTERFACE;
        };
    }

    /**
     * Emits the instance invoke for a non-static {@code plainMethod}, deriving the opcode from the modeled
     * callee: a {@code private} method of the generated class itself is non-virtual ({@code invokespecial});
     * any other interface method dispatches via {@code invokeinterface}, any other class method via
     * {@code invokevirtual}. That includes a {@code private} method of a nestmate, which the verifier rejects
     * as an {@code invokespecial} target (JEP 181).
     * The constant-pool reference is flagged as an interface member exactly when the owner is an interface.
     */
    private static void emitInstanceInvoke(
            @NotNull CodeBuilder cob,
            @NotNull KekropPlainMethod plainMethod,
            @NotNull ClassDesc owner,
            @NotNull String name,
            @NotNull MethodTypeDesc type,
            boolean ownMethod) {
        boolean ownerIsInterface = plainMethod.getOwnClass() instanceof KekropInterface;
        boolean isPrivate = plainMethod.getModifierList().getAccessLevel() == AccessLevel.PRIVATE;
        Opcode opcode;
        if (isPrivate && ownMethod) {
            opcode = Opcode.INVOKESPECIAL;
        } else {
            opcode = ownerIsInterface ? Opcode.INVOKEINTERFACE : Opcode.INVOKEVIRTUAL;
        }
        cob.invoke(opcode, owner, name, type, ownerIsInterface);
    }

    /** The {@link TypeKind} of a value of {@code type}, from its erased descriptor. */
    @NotNull
    private static TypeKind kindOf(@NotNull KekropType type) {
        return Jvm.kind(DescriptorErasure.erasedDescriptor(type));
    }

    /**
     * Pushes a class literal ({@code T.class}) as a {@code Class} constant. A reference or array type is an
     * {@code LDC} of the type's {@code Class} (e.g. {@code String.class}, {@code int[].class}); a primitive
     * or {@code void} literal is <em>not</em> {@code LDC}-able — it is the wrapper's static {@code TYPE}
     * field (e.g. {@code int.class} ≡ {@code getstatic java/lang/Integer.TYPE}, JLS §15.8.2).
     */
    private static void pushClassLiteral(@NotNull CodeBuilder cob, @NotNull KekropType type) {
        if (type instanceof KekropSimpleType simpleType) {
            cob.getstatic(
                    Jvm.ofInternalName(wrapperInternalName(simpleType)),
                    "TYPE",
                    ConstantDescs.CD_Class);
            return;
        }
        // Reference and array class literals load a Class constant directly.
        cob.loadConstant(Jvm.classDesc(TypeMapper.toDescriptor(type)));
    }

    /**
     * Pushes a reference to an enum constant as {@code getstatic <enum>.<constant> : L<enum>;} — the same
     * form javac emits for an enum-typed field reference (the constant is a {@code public static final}
     * field of the enum class whose type is the enum itself).
     */
    private static void pushEnumConstant(
            @NotNull CodeBuilder cob, @NotNull EnumLiteralExpression enumLiteral) {
        ClassDesc enumType =
                Jvm.ofInternalName(TypeMapper.toInternalName(enumLiteral.getEnumType()));
        cob.getstatic(enumType, enumLiteral.getEnumConstantName(), enumType);
    }

    /** The internal name of the boxed wrapper whose {@code TYPE} field is a primitive/{@code void} class literal. */
    @NotNull
    private static String wrapperInternalName(@NotNull KekropSimpleType type) {
        for (SimpleTypeEnum kind : SimpleTypeEnum.values()) {
            if (type.is(kind)) {
                switch (kind) {
                    case BOOLEAN:
                        return "java/lang/Boolean";
                    case BYTE:
                        return "java/lang/Byte";
                    case CHAR:
                        return "java/lang/Character";
                    case DOUBLE:
                        return "java/lang/Double";
                    case FLOAT:
                        return "java/lang/Float";
                    case INT:
                        return "java/lang/Integer";
                    case LONG:
                        return "java/lang/Long";
                    case SHORT:
                        return "java/lang/Short";
                    case VOID:
                        return "java/lang/Void";
                    default:
                        break;
                }
            }
        }
        // Unreachable: the loop is exhaustive over SimpleTypeEnum. Fail-fast guard for a new
        // primitive kind.
        throw new BytecodeException(
                "Unmapped primitive kind for class literal of type '" + type.getName() + "'");
    }
}
