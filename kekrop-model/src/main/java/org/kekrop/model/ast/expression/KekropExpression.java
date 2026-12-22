package org.kekrop.model.ast.expression;

import org.kekrop.model.ast.expression.arrayaccess.ArrayAccessExpression;
import org.kekrop.model.ast.expression.assignment.AssignmentExpression;
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpression;
import org.kekrop.model.ast.expression.cast.CastExpression;
import org.kekrop.model.ast.expression.conditional.ConditionalExpression;
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpression;
import org.kekrop.model.ast.expression.instanceof_.InstanceOfExpression;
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
import org.kekrop.model.ast.expression.methodref.MethodReferenceExpression;
import org.kekrop.model.ast.expression.new_.NewExpression;
import org.kekrop.model.ast.expression.newarr.NewArrayExpression;
import org.kekrop.model.ast.expression.staticclassref.StaticClassReference;
import org.kekrop.model.ast.expression.super_.SuperExpression;
import org.kekrop.model.ast.expression.switch_.SwitchExpression;
import org.kekrop.model.ast.expression.this_.ThisExpression;
import org.kekrop.model.ast.expression.unaryoperation.UnaryOperationExpression;
import org.kekrop.model.ast.statement.KekropStatement;

/**
 * Sealed root of the Kekrop expression hierarchy.
 * An expression is a statement that can be evaluated to a value, hence it
 * extends {@link KekropStatement}.
 * <p>
 * The hierarchy is sealed: the permitted set is exactly the concrete
 * expression nodes of this module. Because {@code kekrop-model} is a named JPMS
 * module, the permitted subtypes may live in their own per-node packages across
 * the module rather than being confined to this package. Sealing makes the node
 * set compiler-verified: an AST type-dispatcher that omits a {@code case} fails
 * to compile, and a new implementor outside this {@code permits} clause is a
 * compile error.
 */
public sealed interface KekropExpression extends KekropStatement
        permits ArrayAccessExpression,
                AssignmentExpression,
                BinaryOperationExpression,
                BooleanLiteralExpression,
                CastExpression,
                CharLiteralExpression,
                ClassLiteralExpression,
                ConditionalExpression,
                DoubleLiteralExpression,
                EnumLiteralExpression,
                ExternalMethodInvocationExpression,
                FieldAccessorExpression,
                FloatLiteralExpression,
                InstanceOfExpression,
                IntLiteralExpression,
                LocalVariableReferenceExpression,
                LongLiteralExpression,
                MethodInvocationExpression,
                MethodParameterReferenceExpression,
                MethodReferenceExpression,
                NewArrayExpression,
                NewExpression,
                NullExpression,
                StaticClassReference,
                StringLiteralExpression,
                SuperExpression,
                SwitchExpression,
                ThisExpression,
                UnaryOperationExpression {}
