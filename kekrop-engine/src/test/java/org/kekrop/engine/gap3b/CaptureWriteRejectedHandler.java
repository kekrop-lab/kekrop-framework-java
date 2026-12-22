package org.kekrop.engine.gap3b;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;

/**
 * The fixture handler for the <b>write-to-a-captured-variable</b> (rejected) branch: it
 * fires on the handled trigger ({@link FeatureA}) and creates a brand-new outer class ({@link #OUTER_QNAME})
 * whose generated {@code public static IntProducer make() { int x = 4242; return new IntProducer(){ int
 * produce(){ x = 4242; return x; } }; }} places an anonymous body that <b>assigns</b> to the captured
 * enclosing local {@code x}.
 * <p>
 * A captured value is effectively final — the capture desugar carries it in a {@code private final val$x} field set only
 * in the synthetic constructor — so a write to it would lower to a {@code putfield} on a final field outside
 * {@code <init>}: a class that fails to load ({@code VerifyError} / {@code IllegalAccessError}), which
 * {@code ClassFile.verify} does not catch. The desugar must therefore reject the write fast
 * with a located {@code EngineException} naming {@code x}, never emit the non-loadable class.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class CaptureWriteRejectedHandler implements Handler {

    /** The brand-new outer class this handler creates. */
    @NotNull public static final String OUTER_QNAME = "org.kekrop.engine.gap3b.CaptureWriteOuter";

    /** The anonymous class's declared supertype {@code T} — the {@code gap3a} interface, resolved via the Class-File API. */
    @NotNull public static final String SUPERTYPE_QNAME = "org.kekrop.engine.gap3a.IntProducer";

    /** The value assigned to the captured local {@code x}; the write to {@code x} is what makes it illegal. */
    public static final int CAPTURED_VALUE = 4242;

    public CaptureWriteRejectedHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureA.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        KekropPlainClassBuilder outer = ctx.createClass(OUTER_QNAME);
        outer.withMethod(
                Gap3bCaptureBodies.capturingBodyWritingToEnclosingLocal(
                        outer.build(), SUPERTYPE_QNAME, CAPTURED_VALUE));
    }
}
