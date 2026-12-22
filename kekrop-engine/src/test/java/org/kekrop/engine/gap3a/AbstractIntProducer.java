package org.kekrop.engine.gap3a;

/**
 * The <b>class</b> supertype {@code T} for the non-capturing anonymous-class desugar oracle
 * ({@code new AbstractIntProducer(){ int produce(){ ... } }}). Where {@link IntProducer} exercises the
 * interface branch, this fixture exercises the class branch: the engine must resolve — <b>via the Class-File API on the
 * build classpath, never classloading</b> — that {@code T} is a <i>class</i>, and synthesize the satellite
 * nested class as {@code extends AbstractIntProducer} whose synthetic constructor calls its
 * {@code super()} (the implicit no-arg super-constructor).
 * <p>
 * The single abstract {@code int}-returning method keeps the execution oracle boxing-free, mirroring
 * {@link IntProducer}.
 */
public abstract class AbstractIntProducer {

    /** Produces the constant the hoisted anonymous body was modeled to return. */
    public abstract int produce();
}
