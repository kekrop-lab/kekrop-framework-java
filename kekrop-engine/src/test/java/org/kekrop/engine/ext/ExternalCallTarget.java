package org.kekrop.engine.ext;

/**
 * The handled target for the external-call write-back end-to-end oracle. It carries
 * {@link ExternalCallFeature}, so {@link ExternalCallHandler} fires on it and generates a method whose
 * body invokes all three external-call kinds and returns their sum.
 * <p>
 * It {@code extends ExternalCallee} (inheriting the {@code static} {@code staticOp} and the instance
 * {@code virtualOp}) and {@code implements ExternalCalleeInterface} (providing {@code interfaceOp}), so a
 * {@code this} receiver is assignable to the owner of the {@code invokevirtual} and {@code invokeinterface}
 * calls the generated body emits — no foreign object has to be constructed (an external {@code <init>} is
 * out of scope). The {@code invokestatic} call needs no receiver.
 * <p>
 * It is a top-level public class with a public no-arg constructor (the implicit default), so its compiled
 * {@code .class} carries a real opaque constructor body (forcing the {@code write(model, originalBytes)}
 * opaque-copy path) and the reload oracle can instantiate it reflectively.
 */
@ExternalCallFeature
public class ExternalCallTarget extends ExternalCallee implements ExternalCalleeInterface {

    @Override
    public int interfaceOp(int value) {
        return value;
    }
}
