package org.kekrop.engine.chain;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A test feature annotation for the ordered-multi-match oracle, owned by {@link AppendBHandler},
 * whose handler declares {@code after(}{@link OrderZ}{@code )} so it runs second. Its name is the low
 * letter {@code B} on purpose: its FQN sorts <b>before</b> {@link OrderZ}'s, so the chain order (which
 * runs {@code OrderZ}'s handler first) diverges from the FQN tie-break — see {@link OrderZ}.
 * <p>
 * Retention is {@code RUNTIME} so it is unambiguously present in the compiled bytecode; the engine
 * matches it <b>by name</b> through the Class-File API and never classloads it.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface OrderB {}
