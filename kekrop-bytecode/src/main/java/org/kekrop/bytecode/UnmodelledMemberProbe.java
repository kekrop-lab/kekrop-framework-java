package org.kekrop.bytecode;

import java.lang.classfile.Annotation;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.RuntimeInvisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * Cheap, model-free peek at the members the model reader deliberately skips: the concrete methods and
 * constructors of an interface, an enum or an annotation type (BYTECODE-OPACITY-4). It reports each such member
 * with the annotations on the member itself (BYTECODE-PROBES-9), so the engine can refuse a trigger annotation
 * that would otherwise be silently dropped. It sits beside {@link DeclaredMethodProbe} because the engine
 * may not import the bytecode library directly (fact {@code ENGINE-STRUCTURE-10}).
 * <p>
 * Stateless and per-class, like {@link AnnotationProbe}.
 */
public final class UnmodelledMemberProbe {

    /**
     * Returns every concrete method and constructor (no {@code ACC_ABSTRACT}; {@code <clinit>} and
     * compiler-generated bridge methods excluded) of an interface, an enum or an annotation type, in
     * classfile order, with the annotations on the member itself. A bridge is left out because javac copies
     * the real method's annotations onto it, so it would be reported under the bridge's name instead of the
     * user's member (BYTECODE-BRIDGES-1). Parameter and type-use annotations are not collected. For any other
     * class kind the result is empty.
     *
     * @param classBytes the raw bytes of one {@code .class} file
     * @return the unmodelled members, empty if the type has none or is of another kind
     * @throws BytecodeException if the input is malformed
     */
    @NotNull
    public List<UnmodelledMember> unmodelledMembers(byte @NotNull [] classBytes) {
        try {
            List<UnmodelledMember> members = new ArrayList<>();
            // Lazy parse, as in the sibling probes: no instruction stream is decoded. The attribute
            // lookup of
            // each method does build its Code attribute (framing only), so a structurally corrupt
            // body fails here.
            ClassModel model = ClassFile.of().parse(classBytes);
            // The same three flags the reader tests before skipping a concrete member
            // (BYTECODE-OPACITY-4).
            boolean unmodelledKind =
                    (model.flags().flagsMask()
                                    & (ClassFile.ACC_ANNOTATION
                                            | ClassFile.ACC_INTERFACE
                                            | ClassFile.ACC_ENUM))
                            != 0;
            if (!unmodelledKind) {
                return members;
            }
            for (MethodModel method : model.methods()) {
                String name = method.methodName().stringValue();
                // <clinit> is not a member a user can write an annotation on. A bridge is
                // compiler-made and the
                // reader skips it (BYTECODE-BRIDGES-1); javac copies the real method's annotations
                // onto it, so
                // reporting it would name the bridge instead of the user's member.
                if ((method.flags().flagsMask() & (ClassFile.ACC_ABSTRACT | ClassFile.ACC_BRIDGE))
                                != 0
                        || "<clinit>".equals(name)) {
                    continue;
                }
                // Methods are walked one after another, so appending here keeps classfile order.
                members.add(new UnmodelledMember(name, List.copyOf(memberAnnotations(method))));
            }
            return members;
        } catch (RuntimeException e) {
            throw new BytecodeException(
                    "Cannot probe class bytes for unmodelled members: " + e.getMessage(), e);
        }
    }

    /** The fully qualified names of the annotations on the member itself, visible first, without duplicates. */
    @NotNull
    private static Set<String> memberAnnotations(@NotNull MethodModel method) {
        Set<String> annotations = new LinkedHashSet<>();
        method.findAttribute(Attributes.runtimeVisibleAnnotations())
                .map(RuntimeVisibleAnnotationsAttribute::annotations)
                .ifPresent(list -> list.forEach(a -> annotations.add(qualifiedName(a))));
        method.findAttribute(Attributes.runtimeInvisibleAnnotations())
                .map(RuntimeInvisibleAnnotationsAttribute::annotations)
                .ifPresent(list -> list.forEach(a -> annotations.add(qualifiedName(a))));
        return annotations;
    }

    @NotNull
    private static String qualifiedName(@NotNull Annotation annotation) {
        String descriptor = annotation.className().stringValue();
        return descriptor.substring(1, descriptor.length() - 1).replace('/', '.');
    }
}
