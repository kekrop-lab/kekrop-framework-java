package org.kekrop.engine.ctor;

/**
 * The handled target for the "mismatch" half of the write-back oracle: it carries
 * {@link ConstructorCheckFeature}, so {@link ConstructorCheckMismatchHandler} fires on it and generates a
 * method whose body constructs a {@link MapConsumer} from a local declared as the narrower
 * {@code java.util.HashMap} — the original defect shape — which must fail the build.
 */
@ConstructorCheckFeature
public class ConstructorCheckMismatchTarget {}
