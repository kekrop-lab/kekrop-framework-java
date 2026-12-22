package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.StringWriter;
import java.lang.classfile.Annotation;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.RuntimeInvisibleParameterAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleParameterAnnotationsAttribute;
import java.lang.constant.ClassDesc;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.enum_.KekropEnum;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.record.KekropRecord;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.type.complex.KekropComplexType;

/**
 * Task #1079: the annotations of constructor parameters in the read model, on classes compiled by the real
 * {@code javac}. {@code R} is runtime-visible, {@code C} has class retention.
 */
class ConstructorParameterAnnotationReadTest {

    private static final String RUNTIME = "com.example.R";
    private static final String CLASS = "com.example.C";

    private record Shape(
            @NotNull String name, @NotNull String source, @NotNull List<String> expected) {}

    private record Extended(
            @NotNull String name, @NotNull String source, @NotNull String binaryName) {}

    private static final List<Shape> ANNOTATED =
            List.of(
                    new Shape(
                            "a plain class, wide parameter types between the annotated ones",
                            "public class Host { public Host(long a, @R String b, int c, "
                                    + "@C double d, @R @C Object e) {} }",
                            List.of("", "R", "", "C", "RC")),
                    new Shape(
                            "a record with an explicit canonical constructor",
                            "public record Host(String a, long b) { "
                                    + "public Host(@R String a, @C long b) "
                                    + "{ this.a = a; this.b = b; } }",
                            List.of("R", "C")),
                    new Shape(
                            "a record with a compact canonical constructor",
                            "public record Host(@R String a, @C long b, @R @C int c) "
                                    + "{ public Host {} }",
                            List.of("R", "C", "RC")),
                    new Shape(
                            "a record with an implicit canonical constructor",
                            "public record Host(@R String a, @C long b, @R @C int c) {}",
                            List.of("R", "C", "RC")));

    private static final String PARAMETERS = "(@R String a, @C String b)";

    private static final List<Extended> EXTENDED =
            List.of(
                    new Extended(
                            "an inner class",
                            "public class Host { class Inner { Inner" + PARAMETERS + " {} } }",
                            "com.example.Host$Inner"),
                    new Extended(
                            "an enum",
                            "public enum Host { X(\"a\", \"b\"); Host" + PARAMETERS + " {} }",
                            "com.example.Host"),
                    new Extended(
                            "a local class that captures a variable",
                            "public class Host { void run(int captured) { class Local { Local"
                                    + PARAMETERS
                                    + " {} int use() { return captured; } } } }",
                            "com.example.Host$1Local"));

    // Pins BYTECODE-ANNOTATIONS-11.
    @TestFactory
    @DisplayName("each constructor parameter carries the annotations written on it")
    Stream<DynamicTest> parametersCarryTheirAnnotations(@TempDir Path dir) {
        return ANNOTATED.stream()
                .map(shape ->
                        DynamicTest.dynamicTest(
                                shape.name(),
                                () -> {
                                    byte[] original =
                                            compile(
                                                    dir.resolve("" + ANNOTATED.indexOf(shape)),
                                                    shape.source(),
                                                    "com.example.Host");

                                    KekropClass<?> model = new BytecodeMapper().read(original);

                                    assertThat(annotationsOfOnlyConstructor(model))
                                            .isEqualTo(shape.expected());
                                }));
    }

    // Pins BYTECODE-ANNOTATIONS-11.
    @TestFactory
    @DisplayName("a written constructor has each parameter annotation exactly once")
    Stream<DynamicTest> writeBackKeepsEachParameterAnnotationOnce(@TempDir Path dir) {
        return ANNOTATED.stream()
                .map(shape ->
                        DynamicTest.dynamicTest(
                                shape.name(),
                                () -> {
                                    byte[] original =
                                            compile(
                                                    dir.resolve("" + ANNOTATED.indexOf(shape)),
                                                    shape.source(),
                                                    "com.example.Host");
                                    BytecodeMapper mapper = new BytecodeMapper();

                                    byte[] rewritten =
                                            mapper.write(
                                                    mapper.read(original),
                                                    WriteOptions.ofOriginalBytes(original));

                                    BytecodeAssertions.assertValid(rewritten);
                                    assertThat(writtenAnnotations(rewritten))
                                            .isEqualTo(shape.expected());
                                    assertThat(annotationsOfOnlyConstructor(mapper.read(rewritten)))
                                            .isEqualTo(shape.expected());
                                }));
    }

    // Pins BYTECODE-ANNOTATIONS-11.
    @TestFactory
    @DisplayName("a parameter list the compiler extended assigns no parameter annotation")
    Stream<DynamicTest> extendedParameterListAssignsNone(@TempDir Path dir) {
        return EXTENDED.stream()
                .map(shape ->
                        DynamicTest.dynamicTest(
                                shape.name(),
                                () -> {
                                    byte[] original =
                                            compile(
                                                    dir.resolve("" + EXTENDED.indexOf(shape)),
                                                    shape.source(),
                                                    shape.binaryName());
                                    assertThat(visibleLists(original).size())
                                            .as(
                                                    "the attribute lists fewer parameters than the descriptor")
                                            .isLessThan(
                                                    constructorOf(original)
                                                            .methodTypeSymbol()
                                                            .parameterCount());

                                    KekropClass<?> model = new BytecodeMapper().read(original);

                                    assertThat(annotationsOfConstructors(model))
                                            .allMatch(String::isEmpty);
                                }));
    }

    // Pins BYTECODE-ANNOTATIONS-11.
    @TestFactory
    @DisplayName("a written constructor keeps the attribute of an extended parameter list")
    Stream<DynamicTest> writeBackKeepsTheShortAttribute(@TempDir Path dir) {
        return EXTENDED.stream()
                .filter(shape -> !"an enum".equals(shape.name()))
                .map(shape ->
                        DynamicTest.dynamicTest(
                                shape.name(),
                                () -> {
                                    byte[] original =
                                            compile(
                                                    dir.resolve("" + EXTENDED.indexOf(shape)),
                                                    shape.source(),
                                                    shape.binaryName());
                                    BytecodeMapper mapper = new BytecodeMapper();

                                    byte[] rewritten =
                                            mapper.write(
                                                    mapper.read(original),
                                                    WriteOptions.ofOriginalBytes(original));

                                    BytecodeAssertions.assertValid(rewritten);
                                    assertThat(visibleLists(rewritten))
                                            .isEqualTo(visibleLists(original));
                                    assertThat(invisibleLists(rewritten))
                                            .isEqualTo(invisibleLists(original));
                                }));
    }

    // === the model
    // ==========================================================================================

    /** The annotations of the one constructor of a plain class or a record. */
    @NotNull
    private static List<String> annotationsOfOnlyConstructor(@NotNull KekropClass<?> model) {
        if (model instanceof KekropPlainClass plain) {
            assertThat(plain.getConstructorList()).hasSize(1);
        } else {
            assertThat(((KekropRecord) model).getConstructorList()).hasSize(1);
        }
        return annotationsOfConstructors(model);
    }

    /**
     * Per parameter of every modelled constructor, {@code R} and {@code C} for the annotations it carries.
     * The model of an enum may carry no constructor.
     */
    @NotNull
    private static List<String> annotationsOfConstructors(@NotNull KekropClass<?> model) {
        List<KekropConstructor> constructors = new ArrayList<>();
        switch (model) {
            case KekropPlainClass plain -> plain.getConstructorList().forEach(constructors::add);
            case KekropRecord record -> record.getConstructorList().forEach(constructors::add);
            case KekropEnum enumeration ->
                    enumeration.getConstructorList().forEach(constructors::add);
            default -> throw new AssertionError("unexpected model " + model);
        }
        List<String> result = new ArrayList<>();
        List<KekropMethodParameter> parameters = new ArrayList<>();
        constructors.forEach(c -> c.getParameterList().forEach(parameters::add));
        for (KekropMethodParameter parameter : parameters) {
            StringBuilder found = new StringBuilder();
            for (KekropComplexType type : parameter.getAnnotationMap().keySet()) {
                boolean visible =
                        Objects.requireNonNull(parameter.getAnnotationMap().get(type)).isVisible();
                if (RUNTIME.equals(type.getName())) {
                    assertThat(visible).isTrue();
                    found.insert(0, "R");
                } else {
                    assertThat(type.getName()).isEqualTo(CLASS);
                    assertThat(visible).isFalse();
                    found.append('C');
                }
            }
            result.add(found.toString());
        }
        return result;
    }

    // === the class file
    // =====================================================================================

    /** The same shape as {@link #annotationsOfOnlyConstructor}, read from the bytes, duplicates included. */
    @NotNull
    private static List<String> writtenAnnotations(byte @NotNull [] bytes) {
        List<List<String>> visible = visibleLists(bytes);
        List<List<String>> invisible = invisibleLists(bytes);
        List<String> result = new ArrayList<>();
        for (int i = 0; i < constructorOf(bytes).methodTypeSymbol().parameterCount(); i++) {
            StringBuilder found = new StringBuilder();
            visible.get(i).forEach(found::append);
            invisible.get(i).forEach(found::append);
            result.add(found.toString());
        }
        return result;
    }

    @NotNull
    private static MethodModel constructorOf(byte @NotNull [] bytes) {
        List<MethodModel> constructors =
                ClassFile.of().parse(bytes).methods().stream()
                        .filter(method -> method.methodName().equalsString("<init>"))
                        .toList();
        assertThat(constructors).hasSize(1);
        return constructors.getFirst();
    }

    @NotNull
    private static List<List<String>> visibleLists(byte @NotNull [] bytes) {
        var attributes =
                constructorOf(bytes)
                        .findAttributes(Attributes.runtimeVisibleParameterAnnotations());
        assertThat(attributes).hasSize(1);
        RuntimeVisibleParameterAnnotationsAttribute attribute = attributes.getFirst();
        return names(attribute.parameterAnnotations());
    }

    @NotNull
    private static List<List<String>> invisibleLists(byte @NotNull [] bytes) {
        var attributes =
                constructorOf(bytes)
                        .findAttributes(Attributes.runtimeInvisibleParameterAnnotations());
        assertThat(attributes).hasSize(1);
        RuntimeInvisibleParameterAnnotationsAttribute attribute = attributes.getFirst();
        return names(attribute.parameterAnnotations());
    }

    @NotNull
    private static List<List<String>> names(@NotNull List<List<Annotation>> perParameter) {
        return perParameter.stream()
                .map(list ->
                        list.stream()
                                .map(Annotation::classSymbol)
                                .map(ClassDesc::displayName)
                                .toList())
                .toList();
    }

    // === javac
    // ==============================================================================================

    private static byte @NotNull [] compile(
            @NotNull Path dir, @NotNull String host, @NotNull String binaryName) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("Host", "package com.example; " + host);
        sources.put("R", annotationSource("R", "RUNTIME"));
        sources.put("C", annotationSource("C", "CLASS"));
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        try (StandardJavaFileManager files =
                compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            Files.createDirectories(dir);
            files.setLocation(StandardLocation.CLASS_OUTPUT, List.of(dir.toFile()));
            List<JavaFileObject> units = new ArrayList<>();
            sources.forEach((name, source) -> units.add(source(name, source)));
            StringWriter diagnostics = new StringWriter();
            boolean compiled =
                    compiler.getTask(
                                    diagnostics,
                                    files,
                                    null,
                                    List.of("--release", "21"),
                                    null,
                                    units)
                            .call();
            assertThat(compiled).as("javac%n%s", diagnostics).isTrue();
        }
        return Files.readAllBytes(dir.resolve(binaryName.replace('.', '/') + ".class"));
    }

    @NotNull
    private static String annotationSource(@NotNull String name, @NotNull String retention) {
        return "package com.example; @java.lang.annotation.Retention("
                + "java.lang.annotation.RetentionPolicy."
                + retention
                + ") @java.lang.annotation.Target(java.lang.annotation.ElementType.PARAMETER) "
                + "public @interface "
                + name
                + " {}";
    }

    @NotNull
    private static JavaFileObject source(@NotNull String name, @NotNull String code) {
        return new SimpleJavaFileObject(
                URI.create("string:///com/example/" + name + ".java"), JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return code;
            }
        };
    }
}
