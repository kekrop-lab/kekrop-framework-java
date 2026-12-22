package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.StringWriter;
import java.lang.classfile.ClassFile;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
import org.jetbrains.annotations.NotNull;

/** Compiles fixtures of package {@code com.example} with the real {@code javac} and calls into them. */
final class JavacFixtures {

    private JavacFixtures() {}

    /** Compiles {@code sources}, keyed by the simple name of each top-level class, into {@code dir}. */
    static void compile(@NotNull Path dir, @NotNull Map<String, String> sources)
            throws IOException {
        compile(dir, sources, List.of());
    }

    /** As {@link #compile(Path, Map)}, with {@code extraOptions} passed to {@code javac} as well. */
    static void compile(
            @NotNull Path dir,
            @NotNull Map<String, String> sources,
            @NotNull List<String> extraOptions)
            throws IOException {
        Files.createDirectories(dir);
        List<String> options = new ArrayList<>(List.of("--release", "21"));
        options.addAll(extraOptions);
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        try (StandardJavaFileManager files =
                compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            files.setLocation(StandardLocation.CLASS_OUTPUT, List.of(dir.toFile()));
            List<JavaFileObject> units = new ArrayList<>();
            sources.forEach(
                    (name, source) -> units.add(unit(name, "package com.example; " + source)));
            StringWriter diagnostics = new StringWriter();
            boolean compiled =
                    compiler.getTask(diagnostics, files, null, options, null, units).call();
            assertThat(compiled).as("javac%n%s", diagnostics).isTrue();
        }
    }

    @NotNull
    static Path classFile(@NotNull Path dir, @NotNull String binaryName) {
        return dir.resolve(binaryName.replace('.', '/') + ".class");
    }

    /** Loads every class of {@code dir} afresh and invokes {@code com.example.Caller.call()}. */
    @NotNull
    static String call(@NotNull Path dir) throws Exception {
        try (URLClassLoader loader = new URLClassLoader(new URL[] {dir.toUri().toURL()})) {
            var method = loader.loadClass("com.example.Caller").getMethod("call");
            return String.valueOf(method.invoke(null));
        }
    }

    /** Name and descriptor of every method, field and record component, sorted. */
    @NotNull
    static List<String> members(byte @NotNull [] bytes) {
        var model = ClassFile.of().parse(bytes);
        List<String> members = new ArrayList<>();
        model.methods()
                .forEach(m ->
                        members.add(
                                "method "
                                        + m.methodName().stringValue()
                                        + m.methodType().stringValue()));
        model.fields()
                .forEach(f ->
                        members.add(
                                "field "
                                        + f.fieldName().stringValue()
                                        + " "
                                        + f.fieldType().stringValue()));
        model.findAttribute(java.lang.classfile.Attributes.record())
                .ifPresent(record ->
                        record.components()
                                .forEach(c ->
                                        members.add(
                                                "component "
                                                        + c.name().stringValue()
                                                        + " "
                                                        + c.descriptor().stringValue())));
        members.sort(null);
        return members;
    }

    @NotNull
    private static JavaFileObject unit(@NotNull String name, @NotNull String code) {
        return new SimpleJavaFileObject(
                URI.create("string:///com/example/" + name + ".java"), JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return code;
            }
        };
    }
}
