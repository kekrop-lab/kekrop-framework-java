package org.kekrop.bytecode.write;

import org.jetbrains.annotations.NotNull;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.bytecode.type.TypeMapper;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.arrayaccess.ArrayAccessExpression;
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpression;
import org.kekrop.model.ast.expression.cast.CastExpression;
import org.kekrop.model.ast.expression.conditional.ConditionalExpression;
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpression;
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
import org.kekrop.model.ast.method.plain.KekropPlainMethod;

/**
 * Shared write-side helper computing the <strong>erased JVM descriptor of an expression's value</strong> —
 * the type-of-expression a back-end needs to pick a type-keyed opcode (the return opcode, an arithmetic
 * opcode's category, a value's stack-slot count). Pure and stateless.
 * <p>
 * Covers the expression kinds the body back-end can currently lower. A value reference type
 * that is not precisely known here ({@link ThisExpression}, {@link NullExpression}) is reported as
 * {@code java/lang/Object}: that is exact enough for the only questions asked of it — JVM category (reference
 * → {@code ARETURN}) and slot count (one) — and these never feed an arithmetic operand. An unsupported kind
 * fails fast.
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the write pipeline.
 */
final class ExpressionTypes {

    private static final String OBJECT_DESCRIPTOR = "Ljava/lang/Object;";

    private ExpressionTypes() {
        // Pure utility: no instances.
    }

    /**
     * The erased JVM descriptor of the value {@code expression} evaluates to (e.g. {@code "I"}, {@code "J"},
     * {@code "Ljava/lang/String;"}).
     *
     * @param expression the expression whose value type is computed
     * @return the erased JVM descriptor
     */
    @NotNull
    static String descriptorOf(@NotNull KekropExpression expression) {
        return switch (expression) {
            case IntLiteralExpression ignored -> "I";
            case BooleanLiteralExpression ignored -> "Z";
            case CharLiteralExpression ignored -> "C";
            case LongLiteralExpression ignored -> "J";
            case FloatLiteralExpression ignored -> "F";
            case DoubleLiteralExpression ignored -> "D";
            case StringLiteralExpression ignored -> "Ljava/lang/String;";
            case ClassLiteralExpression ignored -> "Ljava/lang/Class;";
            case EnumLiteralExpression enumLiteral ->
                    "L" + TypeMapper.toInternalName(enumLiteral.getEnumType()) + ";";
            // An object creation evaluates to (a reference to) the created type.
            case NewExpression newExpression ->
                    "L" + TypeMapper.toInternalName(newExpression.getType()) + ";";
            case NewArrayExpression newArray -> {
                // An array creation evaluates to an array of the element type; the dimension count
                // is the size
                // of the dimension list, or one for the (single-dimension) initializer form whose
                // list is empty.
                int dimensionCount = Math.max(1, newArray.getDimensions().size());
                yield "[".repeat(dimensionCount)
                        + DescriptorErasure.erasedDescriptor(newArray.getType());
            }
            case ArrayAccessExpression arrayAccess -> {
                // array[index] evaluates to the array's element type: the target's array descriptor
                // with one
                // leading '[' stripped.
                String arrayDescriptor = descriptorOf(arrayAccess.getTarget());
                if (arrayDescriptor.charAt(0) != '[') {
                    throw new BytecodeException(
                            "Array access target is not an array (descriptor '"
                                    + arrayDescriptor
                                    + "')");
                }
                yield arrayDescriptor.substring(1);
            }
            // A reference whose precise type is not tracked here; Object suffices for category +
            // slot count.
            case NullExpression ignored -> OBJECT_DESCRIPTOR;
            case ThisExpression ignored -> OBJECT_DESCRIPTOR;
            case SuperExpression ignored -> OBJECT_DESCRIPTOR;
            case LocalVariableReferenceExpression reference ->
                    DescriptorErasure.erasedDescriptor(reference.getLocalVariable().getType());
            case MethodParameterReferenceExpression parameterReference ->
                    DescriptorErasure.erasedDescriptor(
                            parameterReference.getMethodParameter().getType());
            case FieldAccessorExpression fieldAccess ->
                    DescriptorErasure.accessDescriptor(fieldAccess);
            case CastExpression cast -> DescriptorErasure.erasedDescriptor(cast.getType());
            case MethodInvocationExpression invocation
                    when invocation.getMethod() instanceof KekropPlainMethod plainMethod ->
                    DescriptorErasure.returnDescriptor(plainMethod);
            // An external call's value is its declared return type (erased); this drives the
            // *RETURN opcode
            // for `return <externalCall>` (BYTECODE-CALLS-1).
            case ExternalMethodInvocationExpression external ->
                    DescriptorErasure.externalReturnDescriptor(external);
            // A comparison or short-circuit && / || yields a boolean; an arithmetic operation's
            // result
            // type is its operand type.
            case BinaryOperationExpression binary ->
                    yieldsBoolean(binary.getOperator()) ? "Z" : descriptorOf(binary.getLeft());
            // A ternary's value type is its arms' type (both share a JVM category); take the true
            // arm.
            case ConditionalExpression ternary -> descriptorOf(ternary.getTrueExpression());
            // Logical NOT yields boolean; -, +, ~ keep the operand's type.
            case UnaryOperationExpression unary ->
                    unary.getOperator() == UnaryOperator.NOT
                            ? "Z"
                            : descriptorOf(unary.getExpression());
            default ->
                    throw new BytecodeException(
                            "Cannot determine the value type of expression "
                                    + expression.getClass().getName());
        };
    }

    /** Whether a binary operator yields a boolean: a comparison or a short-circuit {@code &&}/{@code ||}. */
    private static boolean yieldsBoolean(@NotNull BinaryOperator operator) {
        return switch (operator) {
            case EQUAL, NOT_EQUAL, LESS, LESS_EQUAL, GREATER, GREATER_EQUAL, AND, OR -> true;
            default -> false;
        };
    }
}
