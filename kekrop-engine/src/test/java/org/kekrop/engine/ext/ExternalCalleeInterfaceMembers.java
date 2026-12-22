package org.kekrop.engine.ext;

/**
 * An interface carrying both a {@code static} method and a {@code default} method, for the
 * resolver oracle: {@code DeclaredMethodProbe}-based matching (unlike the earlier model-based lookup,
 * which dropped every concrete interface member) can now find either. The two are not symmetric:
 * <ul>
 *   <li>{@link #staticInterfaceOp} must fail fast &mdash; {@code kekrop-bytecode}'s {@code ExpressionEmitter}
 *   always emits a {@code STATIC}-kind call as {@code invokestatic} with {@code itf=false}, which is
 *   invalid (JVMS §4.4.2 / §6.5) once the constant-pool owner is an interface.</li>
 *   <li>{@link #defaultOp} resolves normally to {@code INTERFACE} &mdash; a default method dispatches via
 *   {@code invokeinterface} exactly like an abstract one, so no such trap applies.</li>
 * </ul>
 */
public interface ExternalCalleeInterfaceMembers {

    static int staticInterfaceOp(int value) {
        return value;
    }

    default int defaultOp(int value) {
        return value;
    }
}
