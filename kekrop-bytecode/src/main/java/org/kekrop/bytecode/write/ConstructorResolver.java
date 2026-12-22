package org.kekrop.bytecode.write;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpression;
import org.kekrop.model.ast.expression.new_.NewExpression;

/**
 * Write-side SPI seam (BYTECODE-CREATION-5) supplying
 * the answer to one question {@link ExpressionEmitter#emit} cannot answer alone when it lowers a
 * {@link NewExpression}: <strong>does the target type actually declare a constructor matching the
 * synthesised descriptor?</strong>
 * <p>
 * {@code NewExpression} carries the type being constructed and the argument expressions, but no
 * reference to the constructor it invokes — the write side synthesises the {@code invokespecial}
 * descriptor from each argument expression's own <em>declared</em> type ({@code ExpressionEmitter#emitNew}).
 * When an argument's declared type is more specific than the real constructor's formal parameter (a local
 * declared {@code java.util.HashMap} handed to a constructor declaring {@code java.util.Map}),
 * the synthesised descriptor names a constructor that does not exist: the class still emits, passes
 * {@code ClassFile.verify} (the bytecode is structurally valid — it just references an absent member),
 * and fails only at load/execute time with {@code NoSuchMethodError}.
 * <p>
 * <strong>Why this mirrors {@link ExternalCallResolver} but is not threaded the same way.</strong> The
 * truth about a target type's own declared constructors lives outside the one model {@code kekrop-bytecode}'s
 * write side ever sees (the class currently being emitted) — exactly the situation
 * {@link ExternalCallResolver} exists for, and for the identical reason: a freshly generated sibling
 * class (not yet on disk), a neighbour already compiled under this build's own output, and a JDK/dependency
 * type are all reachable only through the run's classpath, which only the engine layer owns. Unlike an
 * {@link ExternalMethodInvocationExpression}, though, a {@code NewExpression} lowers to a complete,
 * self-consistent instruction sequence with <strong>no resolver at all</strong> — the opcode is always
 * {@code invokespecial} and the owner is always the modeled type, so nothing is left for a resolver to
 * decide when the check is skipped. Forcing every {@code write(...)} call site that ever emits a
 * {@code new} expression to supply a resolver (mirroring {@link ExternalCallResolver#FAIL_FAST}) would
 * therefore add a mandatory seam to a construct that does not structurally need one, breaking every
 * existing caller for a check most of them cannot even fail. The default is {@link #PERMISSIVE} instead
 * (this class's own deliberate deviation from {@code ExternalCallResolver}'s fail-fast default, recorded
 * here rather than left implicit) — the check is additive and opt-in: a caller with classpath access (the
 * engine layer) supplies a real resolver and gets the build-time gate; every other caller (every existing
 * unit test, a hand-built model exercised with no classpath at all) keeps emitting exactly as before.
 * <p>
 * <strong>The real, classpath-backed resolver lives in {@code kekrop-engine}.</strong> This module holds only the
 * SPI and the emit-time check; {@code org.kekrop.engine.ClasspathConstructorResolver} implements it by reading
 * the target type's declared constructors from the run's classpath, and the engine supplies it on every write.
 * See BYTECODE-CREATION-5, BYTECODE-CREATION-6 and BYTECODE-CREATION-10 for the full record.
 * <p>
 * <strong>Not part of the published API</strong> — an input to
 * {@link org.kekrop.bytecode.BytecodeMapper#write(org.kekrop.model.ast.class_.KekropClass, org.kekrop.bytecode.WriteOptions)}
 * and its sibling overloads.
 */
@FunctionalInterface
public interface ConstructorResolver {

    /**
     * The permissive default: every constructor is treated as existing, so the emit-time check never
     * fires. Threaded by every {@code write(...)}/{@code emit(...)} overload that accepts no explicit
     * {@link ConstructorResolver} — the deliberate opposite of {@link ExternalCallResolver#FAIL_FAST}; see
     * this interface's own class javadoc for why a {@code NewExpression} does not need a mandatory seam
     * the way an external call does.
     */
    ConstructorResolver PERMISSIVE = (newExpression, ownerInternalName, descriptor) -> true;

    /**
     * Whether {@code ownerInternalName} declares a constructor matching {@code descriptor} — the
     * {@code (paramDescriptors)V} {@link ExpressionEmitter} already synthesised from
     * {@code newExpression}'s own argument expressions, handed over verbatim so an implementation never
     * re-derives it. {@code newExpression} is the node being lowered, so an implementation may inspect it
     * for context (e.g. to report a located failure) beyond the two derived facts.
     *
     * @param newExpression     the object-creation expression being lowered
     * @param ownerInternalName the JVM internal name of the type being constructed
     * @param descriptor        the synthesised constructor descriptor, e.g. {@code "(Ljava/util/Map;)V"}
     * @return {@code true} iff a constructor with exactly this descriptor exists on the target type
     */
    boolean exists(
            @NotNull NewExpression newExpression,
            @NotNull String ownerInternalName,
            @NotNull String descriptor);
}
