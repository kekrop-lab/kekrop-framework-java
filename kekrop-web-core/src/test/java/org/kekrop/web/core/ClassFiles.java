package org.kekrop.web.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.MethodModel;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.kekrop.web.core.server.KekropWeb;

/**
 * Test helper: reads this module's own compiled classes straight from their class files, for the
 * structure and contract checks that reflection cannot make (the {@code RetentionPolicy.CLASS}
 * annotations are invisible to it by design, and "which types does this class name" is a property of
 * the bytes, not of any loaded class).
 */
public final class ClassFiles {

    /**
     * One declared method (or constructor) as the class file records it.
     *
     * @param owner      the internal name of the declaring class
     * @param name       the method name
     * @param access     the {@code ACC_*} flags
     * @param descriptor the erased JVM descriptor
     * @param signature  the generic signature, or {@code null} when the method declares none
     */
    public record MethodSignature(
            @NotNull String owner,
            @NotNull String name,
            int access,
            @NotNull String descriptor,
            String signature) {

        /** Every type the descriptor and the generic signature name, as internal names. */
        public @NotNull Set<String> namedTypes() {
            Set<String> types = new TreeSet<>();
            MethodTypeDesc methodType = MethodTypeDesc.ofDescriptor(descriptor);
            for (ClassDesc argument : methodType.parameterList()) {
                addInternalName(types, argument);
            }
            addInternalName(types, methodType.returnType());
            if (signature != null) {
                for (String part : signature.split("[<>;()]")) {
                    int start = part.indexOf('L');
                    String candidate = start >= 0 ? part.substring(start + 1) : part;
                    if (candidate.contains("/")) {
                        types.add(candidate.replaceFirst("^[+*\\-]?L", ""));
                    }
                }
            }
            return types;
        }

        private static void addInternalName(Set<String> sink, ClassDesc type) {
            ClassDesc element = type;
            while (element.isArray()) {
                element = element.componentType();
            }
            if (!element.isPrimitive()) {
                String descriptor = element.descriptorString();
                sink.add(descriptor.substring(1, descriptor.length() - 1));
            }
        }

        public boolean isPrivate() {
            return (access & ClassFile.ACC_PRIVATE) != 0;
        }

        public boolean isSynthetic() {
            return (access & ClassFile.ACC_SYNTHETIC) != 0;
        }
    }

    /**
     * One applied annotation: the type descriptor and the members written explicitly.
     *
     * @param descriptor the annotation type descriptor, for example {@code Lorg/kekrop/web/ErrorCode;}
     * @param values     member name to the constant value written in the class file (strings and primitives;
     *                   enum, class and array members are not listed)
     */
    public record Applied(@NotNull String descriptor, @NotNull Map<String, Object> values) {}

    private ClassFiles() {}

    /** The directory holding this module's own compiled main classes. */
    public static @NotNull Path mainClassesDirectory() {
        try {
            return Path.of(
                    KekropWeb.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException("Cannot locate the main classes directory.", e);
        }
    }

    /** Every {@code .class} file of this module's own compiled main classes. */
    public static @NotNull List<Path> allMainClassFiles() {
        Path root = mainClassesDirectory();
        try (Stream<Path> files = Files.walk(root)) {
            return files.filter(path -> path.toString().endsWith(".class")).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot walk " + root, e);
        }
    }

    /** The class file of a class on the test class path. */
    public static byte @NotNull [] bytesOf(@NotNull Class<?> type) {
        String resource = type.getName().replace('.', '/') + ".class";
        try (InputStream in = type.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException(
                        "Could not locate class-file resource: " + resource);
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read " + resource, e);
        }
    }

    /** The internal class name declared by a class file. */
    public static @NotNull String internalNameOf(@NotNull Path classFile) {
        return ClassFile.of().parse(read(classFile)).thisClass().asInternalName();
    }

    /**
     * Every type the class file names: each {@code CONSTANT_Class} name and each type found in a field,
     * method or signature descriptor, as internal names. Read from the constant pool itself, so a type
     * used only in a signature (never in a method body) is found too.
     */
    public static @NotNull Set<String> referencedTypes(@NotNull Path classFile) {
        return referencedTypes(read(classFile));
    }

    /** See {@link #referencedTypes(Path)}. */
    public static @NotNull Set<String> referencedTypes(byte @NotNull [] classBytes) {
        Set<String> types = new TreeSet<>();
        for (String utf8 : constantPoolStrings(classBytes)) {
            if (utf8.matches("\\[*[A-Za-z0-9_$]+(/[A-Za-z0-9_$]+)+")) {
                types.add(utf8.replaceFirst("^\\[+", ""));
                continue;
            }
            java.util.regex.Matcher matcher = DESCRIPTOR_TYPE.matcher(utf8);
            while (matcher.find()) {
                types.add(matcher.group(1));
            }
        }
        return types;
    }

    private static final java.util.regex.Pattern DESCRIPTOR_TYPE =
            java.util.regex.Pattern.compile("L([A-Za-z0-9_$]+(?:/[A-Za-z0-9_$]+)+)[;<]");

    /** Every {@code CONSTANT_Utf8} string of the class file's constant pool. */
    public static @NotNull List<String> constantPoolStrings(byte @NotNull [] classBytes) {
        List<String> strings = new ArrayList<>();
        try (java.io.DataInputStream in =
                new java.io.DataInputStream(new java.io.ByteArrayInputStream(classBytes))) {
            in.readInt();
            in.readUnsignedShort();
            in.readUnsignedShort();
            int count = in.readUnsignedShort();
            for (int index = 1; index < count; index++) {
                int tag = in.readUnsignedByte();
                switch (tag) {
                    case 1 -> strings.add(in.readUTF());
                    case 3, 4, 9, 10, 11, 12, 17, 18 -> in.skipBytes(4);
                    case 5, 6 -> {
                        in.skipBytes(8);
                        index++;
                    }
                    case 7, 8, 16, 19, 20 -> in.skipBytes(2);
                    case 15 -> in.skipBytes(3);
                    default -> throw new IllegalStateException("Unknown constant pool tag " + tag);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the constant pool", e);
        }
        return strings;
    }

    /** Every method and constructor declared by a class file. */
    public static @NotNull List<MethodSignature> methodsOf(@NotNull Path classFile) {
        List<MethodSignature> methods = new ArrayList<>();
        ClassModel model = ClassFile.of().parse(read(classFile));
        String owner = model.thisClass().asInternalName();
        for (MethodModel method : model.methods()) {
            String signature =
                    method.findAttribute(Attributes.signature())
                            .map(attribute -> attribute.signature().stringValue())
                            .orElse(null);
            methods.add(
                    new MethodSignature(
                            owner,
                            method.methodName().stringValue(),
                            method.flags().flagsMask(),
                            method.methodType().stringValue(),
                            signature));
        }
        return methods;
    }

    /** The annotations applied to the class declaration itself. */
    public static @NotNull List<Applied> annotationsOnType(@NotNull Class<?> type) {
        List<Applied> found = new ArrayList<>();
        ClassModel model = ClassFile.of().parse(bytesOf(type));
        model.findAttribute(Attributes.runtimeVisibleAnnotations())
                .ifPresent(attribute ->
                        attribute
                                .annotations()
                                .forEach(annotation -> found.add(applied(annotation))));
        model.findAttribute(Attributes.runtimeInvisibleAnnotations())
                .ifPresent(attribute ->
                        attribute
                                .annotations()
                                .forEach(annotation -> found.add(applied(annotation))));
        return found;
    }

    /** The applied annotation of the given type among {@code applied}, or {@code null} when absent. */
    public static Applied find(@NotNull List<Applied> applied, @NotNull Class<?> annotationType) {
        String descriptor = annotationType.descriptorString();
        return applied.stream()
                .filter(a -> a.descriptor().equals(descriptor))
                .findFirst()
                .orElse(null);
    }

    private static Applied applied(Annotation annotation) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (AnnotationElement element : annotation.elements()) {
            if (element.value() instanceof AnnotationValue.OfConstant constant) {
                values.put(element.name().stringValue(), constant.resolvedValue());
            }
        }
        return new Applied(annotation.className().stringValue(), values);
    }

    private static byte[] read(Path classFile) {
        try {
            return Files.readAllBytes(classFile);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + classFile, e);
        }
    }
}
