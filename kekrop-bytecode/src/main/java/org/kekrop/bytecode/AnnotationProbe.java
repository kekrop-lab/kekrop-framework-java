package org.kekrop.bytecode;

import java.lang.classfile.Annotation;
import java.lang.classfile.AttributedElement;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.RecordAttribute;
import java.lang.classfile.attribute.RuntimeInvisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeInvisibleParameterAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleParameterAnnotationsAttribute;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * Cheap, model-free peek at the annotation names present in a class file. The engine uses it to
 * decide whether a class carries any handled annotation and must be taken into the model; matching
 * is by name and never classloads user code.
 * <p>
 * Stateless and per-class, like {@link BytecodeMapper}.
 */
public final class AnnotationProbe {

    /**
     * Returns the fully qualified names of every annotation found anywhere in the class — at class,
     * field, method, parameter, and record-component level — without building the full model. Only
     * names are reported, never annotation locations (BYTECODE-PROBES-4).
     *
     * @param classBytes the raw bytes of one {@code .class} file
     * @return the set of fully qualified annotation type names, empty if none are present
     * @throws BytecodeException if the input is malformed
     */
    @NotNull
    public Set<String> annotationNames(byte @NotNull [] classBytes) {
        try {
            // Cheap, model-free pass: parse lazily and harvest only the descriptors of declaration
            // annotations. Parsing a ClassModel is lazy and no instruction stream is ever decoded,
            // which keeps
            // the probe as light as its "decide whether to take the class" purpose demands. The
            // attribute
            // lookup does, however, build every attribute of a method including its Code (framing
            // only), so
            // a structurally corrupt method body fails the scan with a BytecodeException
            // (BYTECODE-PROBES-1).
            ClassModel model = ClassFile.of().parse(classBytes);
            Set<String> names = new LinkedHashSet<>();
            collectDeclarationAnnotations(model, names);
            model.findAttribute(Attributes.record())
                    .map(RecordAttribute::components)
                    .orElse(List.of())
                    .forEach(component -> collectDeclarationAnnotations(component, names));
            for (FieldModel field : model.fields()) {
                collectDeclarationAnnotations(field, names);
            }
            for (MethodModel method : model.methods()) {
                collectDeclarationAnnotations(method, names);
                collectParameterAnnotations(method, names);
            }
            return names;
        } catch (RuntimeException e) {
            // The Class-File API rejects malformed/unsupported input with unchecked JDK exceptions;
            // the
            // facade owes a single failure type, so re-wrap. Only the wrap pattern is shared with
            // BytecodeMapper.read(byte[]); its BytecodeException passthrough guard is intentionally
            // absent here, as nothing in this try throws BytecodeException.
            throw new BytecodeException(
                    "Cannot probe class bytes for annotations: " + e.getMessage(), e);
        }
    }

    /**
     * Resolves an annotation type descriptor (e.g. {@code Lcom/example/Anno;}) to its dotted fully
     * qualified name without building any model — the model boundary is irrelevant here because the
     * probe only ever reports names.
     */
    @NotNull
    private static String qualifiedName(@NotNull Annotation annotation) {
        String descriptor = annotation.className().stringValue();
        return descriptor.substring(1, descriptor.length() - 1).replace('/', '.');
    }

    /**
     * Collects the declaration-annotation names of a class, field, method or record component, for both
     * {@code RuntimeVisible} and {@code RuntimeInvisible}. The type-annotation attributes
     * ({@code RuntimeVisibleTypeAnnotations}/{@code RuntimeInvisibleTypeAnnotations}) are deliberately NOT
     * looked up anywhere, so JSR-308 type-use annotations are excluded; a record component, being a
     * declaration site, is collected as the deliberate sibling of that exclusion.
     */
    private static void collectDeclarationAnnotations(
            @NotNull AttributedElement element, @NotNull Set<String> names) {
        element.findAttribute(Attributes.runtimeVisibleAnnotations())
                .map(RuntimeVisibleAnnotationsAttribute::annotations)
                .ifPresent(annotations -> annotations.forEach(a -> names.add(qualifiedName(a))));
        element.findAttribute(Attributes.runtimeInvisibleAnnotations())
                .map(RuntimeInvisibleAnnotationsAttribute::annotations)
                .ifPresent(annotations -> annotations.forEach(a -> names.add(qualifiedName(a))));
    }

    /** Collects the names of the annotations on a method's parameters, visible and invisible. */
    private static void collectParameterAnnotations(
            @NotNull MethodModel method, @NotNull Set<String> names) {
        method.findAttribute(Attributes.runtimeVisibleParameterAnnotations())
                .map(RuntimeVisibleParameterAnnotationsAttribute::parameterAnnotations)
                .ifPresent(perParameter ->
                        perParameter.forEach(annotations ->
                                annotations.forEach(a -> names.add(qualifiedName(a)))));
        method.findAttribute(Attributes.runtimeInvisibleParameterAnnotations())
                .map(RuntimeInvisibleParameterAnnotationsAttribute::parameterAnnotations)
                .ifPresent(perParameter ->
                        perParameter.forEach(annotations ->
                                annotations.forEach(a -> names.add(qualifiedName(a)))));
    }
}
