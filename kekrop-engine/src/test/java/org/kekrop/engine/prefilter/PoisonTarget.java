package org.kekrop.engine.prefilter;

/**
 * The base, well-formed fixture for the cheap-path "poison class" oracle. It carries <b>no</b>
 * handled annotation, so the engine's pre-filter skips it; and it declares a <b>regular concrete
 * method</b> ({@link #poison()}) — not merely the implicit constructor — which is the load-bearing
 * detail of the poison construction.
 * <p>
 * <b>Why a regular method matters.</b> The read side ({@code ClassModelVisitor}) captures a constructor
 * / static-initializer body from the method header alone, so its {@code Code} attribute is never parsed on read. A regular
 * method, by contrast, has its {@code Code} attribute decoded, so {@code BytecodeMapper.read}
 * walks that method's {@code Code} attribute.
 * Corrupting <b>this</b> method's code is therefore invisible to {@code AnnotationProbe} (it parses lazily
 * and never decodes any {@code Code} attribute) yet fatal to {@code read} — exactly the
 * asymmetry the cheap-path oracle pins. The test corrupts the bytes of this compiled class at runtime;
 * the source here is only the well-formed starting point.
 *
 * @see "org.kekrop.engine.KekropEnginePrefilterTest"
 */
public class PoisonTarget {

    /**
     * A regular instance method with a real body, so the compiled class carries a {@code Code} attribute
     * that {@code BytecodeMapper.read} parses (and the test corrupts). The return value is irrelevant —
     * the class is never instantiated; only its bytes are read.
     *
     * @return a constant, never used
     */
    public int poison() {
        return 7;
    }
}
