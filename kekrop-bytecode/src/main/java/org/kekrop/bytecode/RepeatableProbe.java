package org.kekrop.bytecode;

import java.lang.annotation.Repeatable;
import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Cheap, model-free peek at the container a class names in its {@code @Repeatable}. It loads no class
 * and does not judge visibility, so it also answers for annotation types the model refuses.
 * <p>
 * Stateless and per-class, like {@link BytecodeMapper}.
 */
public final class RepeatableProbe {

    private static final String REPEATABLE_DESCRIPTOR = Repeatable.class.descriptorString();

    /**
     * Returns the binary name of the class named by {@code @java.lang.annotation.Repeatable} on the
     * class itself (BYTECODE-PROBES-10).
     *
     * @param classBytes the raw bytes of one {@code .class} file
     * @return the dotted fully qualified name of the container, or {@code null} if the class does not
     *     carry {@code @Repeatable}
     * @throws BytecodeException if the input is malformed
     */
    @Nullable
    public String containerName(byte @NotNull [] classBytes) {
        try {
            // Only the class-level attribute is looked up, so no member is ever parsed.
            ClassModel model = ClassFile.of().parse(classBytes);
            // Repeatable is RUNTIME-retained, hence only the visible attribute can carry it.
            List<Annotation> annotations =
                    model.findAttribute(Attributes.runtimeVisibleAnnotations())
                            .map(RuntimeVisibleAnnotationsAttribute::annotations)
                            .orElse(List.of());
            for (Annotation annotation : annotations) {
                if (annotation.className().equalsString(REPEATABLE_DESCRIPTOR)) {
                    return containerOf(annotation);
                }
            }
            return null;
        } catch (RuntimeException e) {
            // The Class-File API rejects malformed input with unchecked JDK exceptions; the facade
            // owes a single failure type.
            throw new BytecodeException(
                    "Cannot probe class bytes for @Repeatable: " + e.getMessage(), e);
        }
    }

    /**
     * Reads the class named by the {@code value} element of a {@code @Repeatable}. An annotation
     * without a class-valued {@code value} is malformed input and surfaces as an unchecked exception.
     */
    @NotNull
    private static String containerOf(@NotNull Annotation repeatable) {
        AnnotationValue value =
                repeatable.elements().stream()
                        .filter(element -> element.name().equalsString("value"))
                        .map(AnnotationElement::value)
                        .findFirst()
                        .orElseThrow(() ->
                                new IllegalArgumentException(
                                        "@Repeatable must declare a value element"));
        String descriptor = ((AnnotationValue.OfClass) value).className().stringValue();
        return descriptor.substring(1, descriptor.length() - 1).replace('/', '.');
    }
}
