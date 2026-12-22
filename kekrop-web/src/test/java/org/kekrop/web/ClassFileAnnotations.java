package org.kekrop.web;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.AttributedElement;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.MethodModel;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * Test helper: reads the {@code RetentionPolicy.CLASS} annotations of a compiled class straight from its
 * class file. Reflection cannot see them by design (the runtime never reads these annotations; the
 * build-time handler does), so a contract test that must pin an applied annotation, or the absence of
 * one, goes through the bytes with the JDK Class-File API ({@code ClassModel}).
 */
final class ClassFileAnnotations {

    /**
     * One applied annotation: its JVM type descriptor and its explicitly written members.
     *
     * @param descriptor the annotation type descriptor, for example {@code Lorg/kekrop/web/Query;}
     * @param values     member name to the constant value written in the class file (strings and primitives;
     *                   enum, class and array members are not listed)
     */
    record Applied(@NotNull String descriptor, @NotNull Map<String, Object> values) {}

    private ClassFileAnnotations() {}

    /** The annotations applied to the class declaration itself. */
    static @NotNull List<Applied> onType(@NotNull Class<?> type) {
        return annotationsOf(read(type));
    }

    /** The annotations applied to the methods with the given name. */
    static @NotNull List<Applied> onMethod(@NotNull Class<?> type, @NotNull String methodName) {
        List<Applied> found = new ArrayList<>();
        for (MethodModel method : read(type).methods()) {
            if (method.methodName().stringValue().equals(methodName)) {
                found.addAll(annotationsOf(method));
            }
        }
        return found;
    }

    /** The applied annotation of the given type among {@code applied}, or {@code null} when absent. */
    static Applied find(@NotNull List<Applied> applied, @NotNull Class<?> annotationType) {
        String descriptor = "L" + annotationType.getName().replace('.', '/') + ";";
        return applied.stream()
                .filter(a -> a.descriptor().equals(descriptor))
                .findFirst()
                .orElse(null);
    }

    private static @NotNull List<Applied> annotationsOf(@NotNull AttributedElement element) {
        List<Applied> found = new ArrayList<>();
        element.findAttribute(Attributes.runtimeVisibleAnnotations())
                .ifPresent(attribute ->
                        attribute
                                .annotations()
                                .forEach(annotation -> found.add(applied(annotation))));
        element.findAttribute(Attributes.runtimeInvisibleAnnotations())
                .ifPresent(attribute ->
                        attribute
                                .annotations()
                                .forEach(annotation -> found.add(applied(annotation))));
        return found;
    }

    private static @NotNull Applied applied(@NotNull Annotation annotation) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (AnnotationElement element : annotation.elements()) {
            if (element.value() instanceof AnnotationValue.OfConstant constant) {
                values.put(element.name().stringValue(), constant.resolvedValue());
            }
        }
        return new Applied(annotation.className().stringValue(), values);
    }

    private static @NotNull ClassModel read(@NotNull Class<?> type) {
        String binaryName = type.getName();
        String resourceName = binaryName.substring(binaryName.lastIndexOf('.') + 1) + ".class";
        try (InputStream in = type.getResourceAsStream(resourceName)) {
            if (in == null) {
                throw new IllegalStateException(
                        "Could not locate class-file resource: " + resourceName);
            }
            return ClassFile.of().parse(in.readAllBytes());
        } catch (IOException e) {
            throw new UncheckedIOException(
                    "Failed to read class-file resource: " + resourceName, e);
        }
    }
}
