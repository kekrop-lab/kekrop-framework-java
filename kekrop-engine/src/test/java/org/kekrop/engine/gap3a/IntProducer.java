package org.kekrop.engine.gap3a;

/**
 * The <b>interface</b> supertype {@code T} for the non-capturing anonymous-class desugar oracle
 * ({@code new IntProducer(){ int produce(){ ... } }}). The engine must resolve — <b>via the Class-File API on the build
 * classpath, never classloading</b> — that {@code T} is an <i>interface</i>, and synthesize the satellite
 * nested class as {@code extends Object implements IntProducer} with a {@code super()} constructor.
 * <p>
 * A single {@code int}-returning abstract method keeps the execution oracle boxing-free: the hoisted body
 * returns an {@code int} literal directly, and the reload path invokes {@link #produce()} reflectively and
 * asserts the modeled constant.
 */
public interface IntProducer {

    /** Produces the constant the hoisted anonymous body was modeled to return. */
    int produce();
}
