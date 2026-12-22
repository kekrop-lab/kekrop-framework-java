package org.kekrop.bytecode;

import java.lang.classfile.ClassFile;
import java.lang.classfile.MethodModel;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Cheap, model-free peek at a class's declared methods: name, raw descriptor, and access flags,
 * exactly as the {@code MethodModel}s of the parsed class carry them.
 * <p>
 * This exists because {@link BytecodeMapper#read(byte[])} cannot answer the same question faithfully:
 * the model it builds has its method types <em>overwritten</em> by the decoded generic
 * {@code Signature} attribute where one is present (a type variable such as {@code E} replacing the
 * classfile's own erased descriptor), and the engine may not import the bytecode library directly to read
 * around that — the boundary is recorded in {@code kekrop-engine/pom.xml}, fact {@code FRAMEWORK-MODULES-1}
 * and fact {@code ENGINE-STRUCTURE-10}. A consumer that must match a call site against the
 * <em>compiler's own</em> descriptor — the erased one the JVM actually dispatches on — needs a
 * model-free path back to it; this probe is that path, on the shape {@link AnnotationProbe} already
 * established for the same kind of need.
 * <p>
 * Stateless and per-class, like {@link BytecodeMapper} and {@link AnnotationProbe}.
 */
public final class DeclaredMethodProbe {

    /**
     * Returns every method this class declares directly — <strong>excluding</strong>
     * {@code <init>} and {@code <clinit>} — in classfile declaration order, without building the full
     * model.
     * <p>
     * <strong>Design choice:</strong> {@code <init>}/{@code <clinit>} are left out rather than
     * silently included under their JVM-internal names. The motivating consumer resolves an
     * <em>external call</em> by matching a candidate method's own declared name — a constructor or a
     * static initializer is never itself a call-site match target under an ordinary method name, so
     * including them would only be noise for that use, and for any other model-free-descriptor
     * consumer a constructor call is a distinct JVM instruction shape (an explicit {@code <init>}
     * invocation on a freshly allocated object) that needs its own contract, not a fact silently folded
     * into this one. This is a stated exclusion, not a silent drop: this probe returns exactly the
     * declared, callable-by-name methods, and nothing else.
     *
     * @param classBytes the raw bytes of one {@code .class} file
     * @return the declared methods, in classfile order, excluding {@code <init>}/{@code <clinit>};
     * empty if the class declares none
     * @throws BytecodeException if the input is malformed
     */
    @NotNull
    public List<DeclaredMethod> declaredMethods(byte @NotNull [] classBytes) {
        try {
            // Cheap, model-free pass, mirroring AnnotationProbe: the ClassModel is parsed lazily,
            // and
            // name/descriptor/access come straight off each MethodModel's header, so method bodies
            // and
            // debug info are never decoded.
            List<DeclaredMethod> methods = new ArrayList<>();
            for (MethodModel method : ClassFile.of().parse(classBytes).methods()) {
                String name = method.methodName().stringValue();
                if (!"<init>".equals(name) && !"<clinit>".equals(name)) {
                    // The Signature attribute is read by nobody here, precisely because decoding it
                    // is the
                    // defect this probe exists to avoid.
                    methods.add(
                            new DeclaredMethod(
                                    name,
                                    method.methodType().stringValue(),
                                    method.flags().flagsMask()));
                }
            }
            return methods;
        } catch (RuntimeException e) {
            // Same wrap pattern as AnnotationProbe/BytecodeMapper: the facade owes a single failure
            // type, never a raw JDK exception.
            throw new BytecodeException(
                    "Cannot probe class bytes for declared methods: " + e.getMessage(), e);
        }
    }
}
