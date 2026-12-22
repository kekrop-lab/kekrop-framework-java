package org.kekrop.engine.ctor;

/**
 * The handled target for the "exact match" half of the write-back oracle: it carries
 * {@link ConstructorCheckFeature}, so {@link ConstructorCheckExactHandler} fires on it and generates a
 * method whose body constructs a {@link MapConsumer} from a local declared as the exact
 * {@code java.util.Map} type its constructor declares — a legitimate construction that must still build
 * and execute.
 */
@ConstructorCheckFeature
public class ConstructorCheckExactTarget {}
