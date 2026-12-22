package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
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
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.variable.KekropTypeVariable;
import org.kekrop.model.ast.typearg.KekropTypeArgument;

/** Task #1079: the generic parameter types of a constructor in the read model, on {@code javac} output. */
class ConstructorGenericParameterReadTest {

    private static final String LIST = "java.util.List";
    private static final String STRINGS = "java.util.List<java.lang.String>";

    private record Shape(
            @NotNull String name,
            @NotNull String source,
            @NotNull String binaryName,
            @NotNull List<String> parameters) {

        private static Shape of(String name, String source, String... parameters) {
            return new Shape(name, source, "com.example.Target", List.of(parameters));
        }
    }

    private static final List<Shape> SHAPES =
            List.of(
                    Shape.of(
                            "a plain class with a class variable",
                            "public class Target<T extends Number> { public Target(T a, "
                                    + "java.util.List<T> b, T[] c, java.util.List<String> d, "
                                    + "long e) {} }",
                            "var T",
                            LIST + "<var T>",
                            "var T[]",
                            STRINGS,
                            "long"),
                    Shape.of(
                            "a constructor with a variable of its own",
                            "public class Target { public <U extends CharSequence> Target(U a, "
                                    + "java.util.List<U> b, java.util.List<String> c) {} }",
                            "java.lang.CharSequence",
                            LIST,
                            STRINGS),
                    Shape.of(
                            "a record with an explicit canonical constructor",
                            "public record Target<T extends Number>(T value, "
                                    + "java.util.List<String> names) { "
                                    + "public Target(T value, java.util.List<String> names) "
                                    + "{ this.value = value; this.names = names; } }",
                            "var T",
                            STRINGS),
                    Shape.of(
                            "a record with a compact canonical constructor",
                            "public record Target<T extends Number>(T value, "
                                    + "java.util.List<String> names) { public Target {} }",
                            "var T",
                            STRINGS),
                    Shape.of(
                            "a record with an implicit canonical constructor",
                            "public record Target<T extends Number>(T value, "
                                    + "java.util.List<String> names) {}",
                            "var T",
                            STRINGS),
                    new Shape(
                            "an inner class with a generic parameter",
                            "public class Target { class Inner { "
                                    + "Inner(java.util.List<String> a, int b) {} } }",
                            "com.example.Target$Inner",
                            List.of("com.example.Target", LIST, "int")),
                    new Shape(
                            "an inner class naming the outer class's variable",
                            "public class Target<T extends Number> { class Inner { "
                                    + "Inner(T a) {} } }",
                            "com.example.Target$Inner",
                            List.of("com.example.Target", "java.lang.Number")),
                    new Shape(
                            "a local class that captures a variable",
                            "public class Target { static void run(int captured) { class Local { "
                                    + "Local(java.util.List<String> a) {} "
                                    + "int use() { return captured; } } } }",
                            "com.example.Target$1Local",
                            List.of(LIST, "int")));

    // Pins BYTECODE-GENERICS-12.
    @TestFactory
    @DisplayName(
            "a constructor parameter has the generic type of the signature, else the erased one")
    Stream<DynamicTest> parametersHaveTheirGenericTypes(@TempDir Path dir) {
        return SHAPES.stream()
                .map(shape ->
                        DynamicTest.dynamicTest(
                                shape.name(),
                                () -> {
                                    byte[] original =
                                            compile(dir.resolve("" + SHAPES.indexOf(shape)), shape);

                                    KekropClass<?> model = new BytecodeMapper().read(original);

                                    assertThat(parametersOfOnlyConstructor(model))
                                            .isEqualTo(shape.parameters());
                                }));
    }

    // Pins BYTECODE-GENERICS-12, BYTECODE-GENERICS-13.
    @TestFactory
    @DisplayName("a written constructor keeps its descriptor and body")
    Stream<DynamicTest> writeBackKeepsTheConstructor(@TempDir Path dir) {
        return SHAPES.stream()
                .map(shape ->
                        DynamicTest.dynamicTest(
                                shape.name(),
                                () -> {
                                    Path classes = dir.resolve("" + SHAPES.indexOf(shape));
                                    byte[] original = compile(classes, shape);
                                    BytecodeMapper mapper = new BytecodeMapper();

                                    byte[] rewritten =
                                            mapper.write(
                                                    mapper.read(original),
                                                    WriteOptions.ofOriginalBytes(original));

                                    BytecodeAssertions.assertValid(rewritten, classes);
                                    assertThat(JavacFixtures.members(rewritten))
                                            .isEqualTo(JavacFixtures.members(original));
                                }));
    }

    // Pins BYTECODE-GENERICS-12.
    @TestFactory
    @DisplayName("an enum with a generic constructor parameter reads without a wrong type")
    Stream<DynamicTest> enumConstructorReads(@TempDir Path dir) {
        return Stream.of(
                DynamicTest.dynamicTest(
                        "an enum",
                        () -> {
                            byte[] original =
                                    compile(
                                            dir,
                                            Shape.of(
                                                    "an enum",
                                                    "public enum Target { X(java.util.List.of()); "
                                                            + "Target(java.util.List<String> a) {} }"));

                            KekropEnum model = (KekropEnum) new BytecodeMapper().read(original);

                            // the read model need not carry an enum constructor; one it carries
                            // keeps the erasure
                            model.getConstructorList()
                                    .forEach(constructor ->
                                            assertThat(render(constructor))
                                                    .containsExactly(
                                                            "java.lang.String", "int", LIST));
                        }));
    }

    private static byte @NotNull [] compile(@NotNull Path dir, @NotNull Shape shape)
            throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("Target", shape.source());
        JavacFixtures.compile(dir, sources);
        return Files.readAllBytes(JavacFixtures.classFile(dir, shape.binaryName()));
    }

    @NotNull
    private static List<String> parametersOfOnlyConstructor(@NotNull KekropClass<?> model) {
        List<KekropConstructor> constructors = new ArrayList<>();
        if (model instanceof KekropPlainClass plain) {
            plain.getConstructorList().forEach(constructors::add);
        } else {
            ((KekropRecord) model).getConstructorList().forEach(constructors::add);
        }
        assertThat(constructors).hasSize(1);
        return render(constructors.getFirst());
    }

    @NotNull
    private static List<String> render(@NotNull KekropConstructor constructor) {
        List<String> result = new ArrayList<>();
        for (KekropMethodParameter parameter : constructor.getParameterList()) {
            result.add(render(parameter.getType()));
        }
        return result;
    }

    @NotNull
    private static String render(@NotNull KekropType type) {
        return switch (type) {
            case KekropTypeVariable variable -> "var " + variable.getName();
            case KekropArrayType array -> render(array.getType()) + "[]";
            case KekropComplexType complex -> {
                List<String> arguments = new ArrayList<>();
                for (KekropTypeArgument argument : complex.getArgumentList()) {
                    arguments.add(render(argument.getType()));
                }
                yield arguments.isEmpty()
                        ? complex.getName()
                        : complex.getName() + "<" + String.join(", ", arguments) + ">";
            }
            default -> type.getName();
        };
    }
}
