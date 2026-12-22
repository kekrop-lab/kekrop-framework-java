package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.StringWriter;
import java.lang.classfile.ClassFile;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.DeprecatedAttribute;
import java.lang.classfile.attribute.MethodParametersAttribute;
import java.lang.classfile.constantpool.Utf8Entry;
import java.lang.reflect.Method;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.engine.relocate.RelocateFeature;
import org.kekrop.engine.relocate.RelocateVarargsHandler;

/**
 * A real engine run over a {@code javac -parameters} class whose handler wraps a varargs, deprecated method:
 * the wrapper keeps the marks of the original (BYTECODE-GAPS-2), a method the handler adds or gives another
 * descriptor gets none. The engine relocates plain methods only, so no constructor can be wrapped.
 */
@DisplayName("the engine keeps the marks of a wrapped method")
class KekropEngineKeptMemberMarksWriteBackTest {

    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();
    private static final String TARGET = "com.example.VarargsTarget";
    private static final String JOIN = "(Ljava/lang/String;[Ljava/lang/String;)Ljava/lang/String;";

    private static final String SOURCE =
            """
            package com.example;

            @org.kekrop.engine.relocate.RelocateFeature
            public class VarargsTarget {
                /** @deprecated javadoc only */
                public String join(final String separator, String... parts) {
                    return String.join(separator, parts);
                }

                @Deprecated
                public String changed(String... parts) {
                    return "";
                }
            }
            """;

    // BYTECODE-GAPS-2
    @Test
    void wrapperKeepsVarargsDeprecationAndParameters(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        Path targetFile = compile(classesDir);
        Marks expected = marks(Files.readAllBytes(targetFile), "join", JOIN);
        assertThat(expected).isEqualTo(new Marks(true, 1, List.of("separator:16", "parts:0"), 1));

        run(classesDir, serviceDir);

        byte[] written = Files.readAllBytes(targetFile);
        BytecodeAssertions.assertValid(written);
        assertThat(marks(written, "join", JOIN)).isEqualTo(expected);
        try (URLClassLoader loader = loader(classesDir)) {
            Class<?> woven = loader.loadClass(TARGET);
            Method join = woven.getMethod("join", String.class, String[].class);
            assertThat(join.isVarArgs()).isTrue();
            assertThat(
                            join.invoke(
                                    woven.getDeclaredConstructor().newInstance(),
                                    "+",
                                    new String[] {"a", "b"}))
                    .isEqualTo("a+b");
        }
    }

    // BYTECODE-GAPS-2, BYTECODE-RELOCATION-3
    @Test
    void helperKeepsItsMarksAndNewMembersGetNone(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        Path targetFile = compile(classesDir);
        Marks original = marks(Files.readAllBytes(targetFile), "join", JOIN);

        run(classesDir, serviceDir);

        byte[] written = Files.readAllBytes(targetFile);
        BytecodeAssertions.assertValid(written);
        assertThat(marks(written, "join$original", JOIN)).isEqualTo(original);
        assertThat(marks(written, "added", JOIN)).isEqualTo(Marks.NONE);
        assertThat(marks(written, "changed", "([Ljava/lang/String;I)Ljava/lang/String;"))
                .isEqualTo(Marks.NONE);
        try (URLClassLoader loader = loader(classesDir)) {
            assertThat(loader.loadClass(TARGET).getMethod("added", String.class, String[].class))
                    .isNotNull();
        }
    }

    private record Marks(
            boolean varargs, int deprecated, List<String> parameters, int parameterTables) {
        static final Marks NONE = new Marks(false, 0, List.of(), 0);
    }

    @NotNull
    private static Marks marks(
            byte @NotNull [] bytes, @NotNull String name, @NotNull String descriptor) {
        MethodModel method =
                ClassFile.of().parse(bytes).methods().stream()
                        .filter(m -> m.methodName().equalsString(name))
                        .filter(m -> m.methodType().equalsString(descriptor))
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("no method " + name + descriptor));
        List<MethodParametersAttribute> tables =
                method.elementStream()
                        .filter(MethodParametersAttribute.class::isInstance)
                        .map(MethodParametersAttribute.class::cast)
                        .toList();
        return new Marks(
                (method.flags().flagsMask() & ClassFile.ACC_VARARGS) != 0,
                (int) method.elementStream().filter(DeprecatedAttribute.class::isInstance).count(),
                tables.stream()
                        .flatMap(t -> t.parameters().stream())
                        .map(p ->
                                p.name().map(Utf8Entry::stringValue).orElse("")
                                        + ":"
                                        + p.flagsMask())
                        .toList(),
                tables.size());
    }

    private static void run(@NotNull Path classesDir, @NotNull Path serviceDir) throws IOException {
        Path serviceFile = serviceDir.resolve("handler-registration");
        Files.write(serviceFile, List.of(RelocateVarargsHandler.class.getName()));
        URL serviceUrl = serviceFile.toUri().toURL();
        ClassLoader handlers =
                new ClassLoader(KekropEngineKeptMemberMarksWriteBackTest.class.getClassLoader()) {
                    @Override
                    public Enumeration<URL> getResources(String name) throws IOException {
                        if (HANDLER_SERVICE.equals(name)) {
                            return Collections.enumeration(Collections.singletonList(serviceUrl));
                        }
                        return super.getResources(name);
                    }
                };
        new KekropEngine().run(new EngineInput(classesDir, handlers));
    }

    @NotNull
    private static URLClassLoader loader(@NotNull Path classesDir) throws IOException {
        return new URLClassLoader(
                new URL[] {classesDir.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }

    @NotNull
    private static Path compile(@NotNull Path classesDir) throws IOException, URISyntaxException {
        Path annotations =
                Path.of(
                        RelocateFeature.class
                                .getProtectionDomain()
                                .getCodeSource()
                                .getLocation()
                                .toURI());
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        JavaFileObject unit =
                new SimpleJavaFileObject(
                        URI.create("string:///com/example/VarargsTarget.java"),
                        JavaFileObject.Kind.SOURCE) {
                    @Override
                    public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                        return SOURCE;
                    }
                };
        StringWriter diagnostics = new StringWriter();
        try (var files = compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            boolean compiled =
                    compiler.getTask(
                                    diagnostics,
                                    files,
                                    null,
                                    List.of(
                                            "--release",
                                            "21",
                                            "-parameters",
                                            "-classpath",
                                            annotations.toString(),
                                            "-d",
                                            classesDir.toString()),
                                    null,
                                    List.of(unit))
                            .call();
            assertThat(compiled).as("javac%n%s", diagnostics).isTrue();
        }
        return classesDir.resolve("com/example/VarargsTarget.class");
    }
}
