package org.kekrop.model.ast.statement;

import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.statement.assert_.AssertStatement;
import org.kekrop.model.ast.statement.block.BlockStatement;
import org.kekrop.model.ast.statement.break_.BreakStatement;
import org.kekrop.model.ast.statement.continue_.ContinueStatement;
import org.kekrop.model.ast.statement.do_.DoWhileStatement;
import org.kekrop.model.ast.statement.empty.EmptyStatement;
import org.kekrop.model.ast.statement.enhancedfor.EnhancedForStatement;
import org.kekrop.model.ast.statement.for_.ForStatement;
import org.kekrop.model.ast.statement.if_.IfStatement;
import org.kekrop.model.ast.statement.labeled.LabeledStatement;
import org.kekrop.model.ast.statement.return_.ReturnStatement;
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocation;
import org.kekrop.model.ast.statement.switch_.SwitchStatement;
import org.kekrop.model.ast.statement.synchronized_.SynchronizedStatement;
import org.kekrop.model.ast.statement.thisconstructorinvocation.ThisConstructorInvocation;
import org.kekrop.model.ast.statement.throw_.ThrowStatement;
import org.kekrop.model.ast.statement.try_.TryStatement;
import org.kekrop.model.ast.statement.unparsed.UnparsedStatement;
import org.kekrop.model.ast.statement.variable.assignment.VariableAssignmentStatement;
import org.kekrop.model.ast.statement.variable.declaration.VariableDeclarationStatement;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatement;
import org.kekrop.model.ast.statement.while_.WhileStatement;
import org.kekrop.model.ast.statement.yield_.YieldStatement;

/**
 * Sealed root of the Kekrop statement hierarchy.
 * <p>
 * Implementations describe individual elements of a method or initializer body
 * (such as returns, field writes, or expression statements) and may later be
 * translated into bytecode or another executable representation by the
 * surrounding infrastructure.
 * <p>
 * The hierarchy is sealed: the permitted set is exactly the concrete
 * statement nodes of this module plus {@link KekropExpression} (an expression is
 * a statement that yields a value). Because {@code kekrop-model} is a named JPMS
 * module, the permitted subtypes may live in their own per-node packages across
 * the module rather than being confined to this package. Sealing makes the node
 * set compiler-verified: an AST type-dispatcher that omits a {@code case} fails
 * to compile, and a new implementor outside this {@code permits} clause is a
 * compile error.
 */
public sealed interface KekropStatement
        permits KekropExpression,
                AssertStatement,
                BlockStatement,
                BreakStatement,
                ContinueStatement,
                DoWhileStatement,
                EmptyStatement,
                EnhancedForStatement,
                ForStatement,
                IfStatement,
                LabeledStatement,
                ReturnStatement,
                SuperConstructorInvocation,
                SwitchStatement,
                SynchronizedStatement,
                ThisConstructorInvocation,
                ThrowStatement,
                TryStatement,
                UnparsedStatement,
                VariableAssignmentStatement,
                VariableDeclarationStatement,
                VariableDefinitionStatement,
                WhileStatement,
                YieldStatement {}
