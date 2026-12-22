package org.kekrop.engine.chain;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A test feature annotation for the ordered-multi-match oracle, owned by {@link AppendAHandler},
 * which runs <b>first</b> (it declares no {@code after()}; {@link AppendBHandler} is {@code after} it).
 * <p>
 * Its name is deliberately the high letter {@code Z} so that its fully-qualified name sorts <b>after</b>
 * {@link OrderB}'s. This makes the {@code after()}-driven chain order (this annotation's handler first)
 * <b>diverge</b> from the FQN tie-break order (which would put {@code OrderB} first), so the headline
 * oracle {@code multiMatchAppliesBothHandlersInChainOrder} actually proves the engine follows the
 * chain — not a coincidentally matching lexicographic order.
 * <p>
 * Retention is {@code RUNTIME} so it is unambiguously present in the compiled bytecode; the engine
 * matches it <b>by name</b> through the Class-File API and never classloads it.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface OrderZ {}
