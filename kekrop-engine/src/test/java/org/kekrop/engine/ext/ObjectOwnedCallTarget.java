package org.kekrop.engine.ext;

/**
 * The handled target for the {@code java.lang.Object}-owned external-call end-to-end oracle. It
 * carries {@link ObjectOwnedCallFeature}, so {@link ObjectOwnedCallHandler} fires on it and generates a
 * {@code toString()} override whose body is {@code super.toString()}.
 * <p>
 * It deliberately declares <b>no</b> superclass, so its direct superclass is {@code java.lang.Object} and the
 * generated {@code invokespecial java/lang/Object.toString()} reaches {@code Object}'s own implementation. It
 * also declares no {@code toString()} of its own — the override is entirely handler-generated.
 * <p>
 * It is a top-level public class with a public no-arg constructor (the implicit default), so its compiled
 * {@code .class} carries a real opaque constructor body (forcing the {@code write(model, originalBytes)}
 * opaque-copy path) and the reload oracle can instantiate it reflectively.
 */
@ObjectOwnedCallFeature
public class ObjectOwnedCallTarget {}
