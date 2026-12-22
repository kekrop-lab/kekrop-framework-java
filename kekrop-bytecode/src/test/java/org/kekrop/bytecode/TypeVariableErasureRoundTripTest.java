package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;

/**
 * Task #1079: members typed by a type variable, written back from the read model. Each case compiles a
 * {@code Target} and a {@code Caller} linked against the original, writes {@code Target} back, and lets the
 * original {@code Caller} use the written class.
 */
class TypeVariableErasureRoundTripTest {

    private record Shape(
            @NotNull String name,
            @NotNull String target,
            @NotNull String call,
            @NotNull String expected,
            @NotNull String... helpers) {}

    private static final List<Shape> SHAPES =
            List.of(
                    new Shape(
                            "a class variable as parameter and return type",
                            "public class Target<T extends Number> { "
                                    + "public T echo(T v) { return v; } }",
                            "new Target<Integer>().echo(5)",
                            "5"),
                    new Shape(
                            "a method variable",
                            "public class Target { "
                                    + "public <T extends Number> T echo(T v) { return v; } }",
                            "new Target().echo(5)",
                            "5"),
                    new Shape(
                            "a variable of a static method",
                            "public class Target { "
                                    + "public static <T extends Number> T echo(T v) { return v; } }",
                            "Target.echo(5)",
                            "5"),
                    new Shape(
                            "varargs",
                            "public class Target { "
                                    + "@SafeVarargs public static <T extends Number> T first(T... v) "
                                    + "{ return v[0]; } }",
                            "Target.first(7, 8)",
                            "7"),
                    new Shape(
                            "an array of a method variable",
                            "public class Target { "
                                    + "public static <T extends Number> T[] same(T[] v) "
                                    + "{ return v; } }",
                            "Target.same(new Integer[] {3})[0]",
                            "3"),
                    new Shape(
                            "a two-dimensional array of a class variable",
                            "public class Target<T extends Number> { "
                                    + "public T[][] same(T[][] v) { return v; } }",
                            "new Target<Integer>().same(new Integer[][] {{4}})[0][0]",
                            "4"),
                    new Shape(
                            "a bound that is a class variable",
                            "public class Target<T extends Number> { "
                                    + "public <U extends T> U echo(U v) { return v; } }",
                            "new Target<Number>().echo(6)",
                            "6"),
                    new Shape(
                            "a bound that is a later method variable",
                            "public class Target { "
                                    + "public static <A extends B, B extends Number> A echo(A v) "
                                    + "{ return v; } }",
                            "Target.<Integer, Integer>echo(9)",
                            "9"),
                    new Shape(
                            "a class bound with a further interface bound",
                            "public class Target<T extends Number & Comparable<T>> { "
                                    + "public T echo(T v) { return v; } }",
                            "new Target<Integer>().echo(5)",
                            "5"),
                    new Shape(
                            "T extends Object & Comparable",
                            "public class Target<T extends Object & Comparable<? super T>> { "
                                    + "public T echo(T v) { return v; } }",
                            "new Target<String>().echo(\"s\")",
                            "s"),
                    new Shape(
                            "an interface bound",
                            "public class Target { "
                                    + "public <T extends CharSequence> T echo(T v) { return v; } }",
                            "new Target().echo(\"s\")",
                            "s"),
                    new Shape(
                            "a recursive bound",
                            "public class Target { "
                                    + "public static <T extends Comparable<T>> T echo(T v) "
                                    + "{ return v; } }",
                            "Target.echo(\"s\")",
                            "s"),
                    new Shape(
                            "a method variable that hides the class variable",
                            "public class Target<T extends Number> { "
                                    + "public <T extends CharSequence> T echo(T v) { return v; } }",
                            "new Target<Integer>().echo(\"s\")",
                            "s"),
                    new Shape(
                            "an abstract method",
                            "public abstract class Target<T extends Number> { "
                                    + "public abstract T echo(T v); }",
                            "((Target<Integer>) new Impl()).echo(5)",
                            "5",
                            "Impl",
                            "public class Impl extends Target<Integer> { "
                                    + "public Integer echo(Integer v) { return v; } }"),
                    new Shape(
                            "interface methods",
                            "public interface Target<T extends Number> { T echo(T v); "
                                    + "<U extends CharSequence> U other(U u); }",
                            "((Target<Integer>) new Impl()).echo(5) + "
                                    + "((Target<Integer>) new Impl()).other(\"s\")",
                            "5s",
                            "Impl",
                            "public class Impl implements Target<Integer> { "
                                    + "public Integer echo(Integer v) { return v; } "
                                    + "public <U extends CharSequence> U other(U u) { return u; } }"),
                    new Shape(
                            "fields, one of an array type",
                            "public class Target<T extends Number> { "
                                    + "public T value; public T[] all; }",
                            "Holder.use()",
                            "12",
                            "Holder",
                            "public class Holder { public static String use() { "
                                    + "Target<Integer> t = new Target<>(); t.value = 1; "
                                    + "t.all = new Integer[] {2}; "
                                    + "return \"\" + t.value + t.all[0]; } }"),
                    new Shape(
                            "record components and accessors",
                            "public record Target<T extends Number>(T value, T[] all) {}",
                            "Holder.use()",
                            "12",
                            "Holder",
                            "public class Holder { public static String use() { "
                                    + "Target<Integer> t = new Target<>(1, new Integer[] {2}); "
                                    + "return \"\" + t.value() + t.all()[0]; } }"));

    // Pins BYTECODE-GENERICS-13.
    @TestFactory
    @DisplayName("a written member typed by a type variable keeps its descriptor and body")
    Stream<DynamicTest> membersKeepTheirDescriptors(@TempDir Path dir) {
        return SHAPES.stream()
                .map(shape ->
                        DynamicTest.dynamicTest(
                                shape.name(),
                                () -> {
                                    Path classes = dir.resolve("" + SHAPES.indexOf(shape));
                                    compile(classes, shape);
                                    Path file =
                                            JavacFixtures.classFile(classes, "com.example.Target");
                                    byte[] original = Files.readAllBytes(file);
                                    assertThat(JavacFixtures.call(classes))
                                            .isEqualTo(shape.expected());
                                    BytecodeMapper mapper = new BytecodeMapper();

                                    byte[] rewritten =
                                            mapper.write(
                                                    mapper.read(original),
                                                    WriteOptions.ofOriginalBytes(original));

                                    BytecodeAssertions.assertValid(rewritten, classes);
                                    assertThat(JavacFixtures.members(rewritten))
                                            .isEqualTo(JavacFixtures.members(original));
                                    Files.write(file, rewritten);
                                    assertThat(JavacFixtures.call(classes))
                                            .isEqualTo(shape.expected());
                                }));
    }

    // Pins BYTECODE-OPACITY-12.
    @Test
    @DisplayName("a body that matches no method fails the write, naming class and method")
    void unmatchedBodyFailsTheWrite(@TempDir Path dir) throws Exception {
        compile(
                dir,
                new Shape(
                        "a plain method",
                        "public class Target { public int echo(int v) { return v; } }",
                        "new Target().echo(5)",
                        "5"));
        byte[] original = Files.readAllBytes(JavacFixtures.classFile(dir, "com.example.Target"));
        BytecodeMapper mapper = new BytecodeMapper();
        var model = mapper.read(original);
        // the public relocation option, naming a source method that the original bytes do not have
        WriteOptions options =
                WriteOptions.ofOriginalBytes(original)
                        .withOpaqueSourceRemap(Map.of("echo(I)I", "gone(I)I"));

        assertThatThrownBy(() -> mapper.write(model, options))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining("Target")
                .hasMessageContaining("echo");
    }

    private static void compile(@NotNull Path dir, @NotNull Shape shape) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("Target", shape.target());
        sources.put(
                "Caller",
                "public class Caller { public static String call() { return String.valueOf("
                        + shape.call()
                        + "); } }");
        for (int i = 0; i < shape.helpers().length; i += 2) {
            sources.put(shape.helpers()[i], shape.helpers()[i + 1]);
        }
        JavacFixtures.compile(dir, sources);
    }
}
