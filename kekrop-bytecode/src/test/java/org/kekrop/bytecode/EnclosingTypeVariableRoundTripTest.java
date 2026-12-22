package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.classfile.AttributedElement;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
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

/**
 * Task #1080: member, local and anonymous classes that name a type variable of an enclosing class or method.
 * Each case compiles {@code Target} with the real {@code javac}, reads the nested classes, writes them back and
 * lets the original {@code Caller} use the written classes.
 */
class EnclosingTypeVariableRoundTripTest {

    private record Shape(
            @NotNull String name,
            @NotNull String target,
            @NotNull List<String> rewritten,
            @NotNull String caller,
            @NotNull String expected) {}

    private static final List<Shape> SHAPES =
            List.of(
                    new Shape(
                            "an inner class with a bounded variable",
                            "public class Target<T extends Number> { public class Inner { "
                                    + "public T value; public T[] all; public T[][] grid; "
                                    + "public Inner(T v) { value = v; } "
                                    + "public T get() { return value; } "
                                    + "public void set(T v) { value = v; } "
                                    + "public T[] same(T[] v) { return v; } "
                                    + "public java.util.List<T> list() "
                                    + "{ return java.util.List.of(value); } } }",
                            List.of("Target$Inner"),
                            "var n = new Target<Integer>().new Inner(5); n.set(6); "
                                    + "n.all = new Integer[] {7}; "
                                    + "return \"\" + n.get() + n.value + n.same(n.all)[0] "
                                    + "+ n.list();",
                            "667[6]"),
                    new Shape(
                            "an inner class with an unbounded variable",
                            "public class Target<T> { public class Inner { public T value; "
                                    + "public Inner(T v) { value = v; } "
                                    + "public T get() { return value; } } }",
                            List.of("Target$Inner"),
                            "var n = new Target<String>().new Inner(\"s\"); "
                                    + "return n.get() + n.value;",
                            "ss"),
                    new Shape(
                            "two levels of inner classes",
                            "public class Target<A extends Number> { "
                                    + "public class Mid<B extends CharSequence> { "
                                    + "public class Leaf { public A a; public B b; "
                                    + "public Leaf(A a, B b) { this.a = a; this.b = b; } "
                                    + "public A a() { return a; } public B b() { return b; } "
                                    + "public <R extends A> R pick(R r) { return r; } } } }",
                            List.of("Target$Mid", "Target$Mid$Leaf"),
                            "var leaf = new Target<Integer>().new Mid<String>().new Leaf(1, \"x\"); "
                                    + "return \"\" + leaf.a() + leaf.b() "
                                    + "+ leaf.<Integer>pick(2);",
                            "1x2"),
                    new Shape(
                            "a generic inner class whose bounds name the enclosing variable",
                            "public class Target<T extends Number> { "
                                    + "public class Inner<U extends T> "
                                    + "implements java.util.function.Supplier<U> { "
                                    + "public U u; public T t; public U get() { return u; } "
                                    + "public <R extends U> R narrow(R r) { return r; } } }",
                            List.of("Target$Inner"),
                            "var n = new Target<Integer>().new Inner<Integer>(); "
                                    + "n.u = 3; n.t = 4; "
                                    + "return \"\" + n.get() + n.t + n.narrow(5);",
                            "345"),
                    new Shape(
                            "an abstract method of an inner class",
                            "public class Target<T extends Number> { "
                                    + "public abstract class Inner { "
                                    + "public abstract T echo(T v); } }",
                            List.of("Target$Inner"),
                            "Target<Integer>.Inner i = new Target<Integer>().new Inner() { "
                                    + "public Integer echo(Integer v) { return v; } }; "
                                    + "return \"\" + i.echo(8);",
                            "8"),
                    new Shape(
                            "a local class in a static generic method",
                            "public class Target { "
                                    + "public static <T extends Number> String run(T x) { "
                                    + "class Local { T value; T[] all; "
                                    + "Local(T v) { value = v; } T get() { return value; } } "
                                    + "return \"\" + new Local(x).get(); } }",
                            List.of("Target$1Local"),
                            "return Target.run(5);",
                            "5"),
                    new Shape(
                            "a local class that captures a parameter of a static generic method",
                            "public class Target { "
                                    + "public static <T extends Number> String run(T x) { "
                                    + "class Local { T get() { return x; } } "
                                    + "return \"\" + new Local().get(); } }",
                            List.of("Target$1Local"),
                            "return Target.run(5);",
                            "5"),
                    new Shape(
                            "a local class in an instance method, unbounded",
                            "public class Target { public <T> String run(T x) { "
                                    + "class Local { T value = x; T get() { return value; } } "
                                    + "return \"\" + new Local().get(); } }",
                            List.of("Target$1Local"),
                            "return new Target().run(\"u\");",
                            "u"),
                    new Shape(
                            "a local class in a generic constructor",
                            "public class Target { public final String result; "
                                    + "public <T extends CharSequence> Target(T x) { "
                                    + "class Local { T get() { return x; } } "
                                    + "result = \"\" + new Local().get(); } }",
                            List.of("Target$1Local"),
                            "return new Target(\"abc\").result;",
                            "abc"),
                    new Shape(
                            "a generic local class bounded by the class variable",
                            "public class Target<T extends Number> { "
                                    + "public String run(T x) { "
                                    + "class Local<U extends T> { U value; "
                                    + "U keep(U v) { value = v; return value; } } "
                                    + "return \"\" + new Local<T>().keep(x); } }",
                            List.of("Target$1Local"),
                            "return new Target<Integer>().run(9);",
                            "9"),
                    new Shape(
                            "an anonymous class in a static generic method",
                            "public class Target { "
                                    + "public static <T extends Number> String run(T x) { "
                                    + "java.util.function.Supplier<T> s = "
                                    + "new java.util.function.Supplier<T>() { "
                                    + "public T get() { return x; } }; "
                                    + "return \"\" + s.get(); } }",
                            List.of("Target$1"),
                            "return Target.run(5);",
                            "5"),
                    new Shape(
                            "an anonymous class in a generic class, with a field",
                            "public class Target<T> { public String run(T x) { "
                                    + "return new Object() { T kept = x; "
                                    + "String show() { return \"\" + kept; } }.show(); } }",
                            List.of("Target$1"),
                            "return new Target<String>().run(\"a\");",
                            "a"),
                    new Shape(
                            "an inner class variable that hides the class variable",
                            "public class Target<T extends Number> { "
                                    + "public class Inner<T extends CharSequence> { "
                                    + "public T value; "
                                    + "public T echo(T v) { value = v; return value; } } }",
                            List.of("Target$Inner"),
                            "return new Target<Integer>().new Inner<String>().echo(\"h\");",
                            "h"),
                    new Shape(
                            "a method variable that hides the enclosing variable",
                            "public class Target<T extends Number> { public class Inner { "
                                    + "public <T extends CharSequence> T echo(T v) "
                                    + "{ return v; } } }",
                            List.of("Target$Inner"),
                            "return new Target<Integer>().new Inner().echo(\"m\");",
                            "m"));

    // Pins BYTECODE-GENERICS-3, BYTECODE-GENERICS-6, BYTECODE-GENERICS-7, BYTECODE-GENERICS-12,
    // BYTECODE-GENERICS-13.
    @TestFactory
    @DisplayName("a class naming an enclosing type variable is read, written back and used")
    Stream<DynamicTest> nestedClassesSurviveWriteBack(@TempDir Path dir) {
        return SHAPES.stream()
                .map(shape ->
                        DynamicTest.dynamicTest(
                                shape.name(),
                                () -> {
                                    Path classes = dir.resolve("" + SHAPES.indexOf(shape));
                                    compile(classes, shape);
                                    assertThat(JavacFixtures.call(classes))
                                            .isEqualTo(shape.expected());

                                    for (String simpleName : shape.rewritten()) {
                                        rewrite(classes, "com.example." + simpleName);
                                    }

                                    assertThat(JavacFixtures.call(classes))
                                            .isEqualTo(shape.expected());
                                }));
    }

    private static void rewrite(@NotNull Path classes, @NotNull String binaryName)
            throws Exception {
        Path file = JavacFixtures.classFile(classes, binaryName);
        byte[] original = Files.readAllBytes(file);
        BytecodeMapper mapper = new BytecodeMapper();

        byte[] rewritten =
                mapper.write(mapper.read(original), WriteOptions.ofOriginalBytes(original));

        BytecodeAssertions.assertValid(rewritten, classes);
        assertThat(JavacFixtures.members(rewritten))
                .as("descriptors of %s", binaryName)
                .isEqualTo(JavacFixtures.members(original));
        assertThat(signatures(rewritten))
                .as("signatures of %s", binaryName)
                .isEqualTo(signatures(original));
        Files.write(file, rewritten);
    }

    /** Every {@code Signature} attribute of the class and its members, sorted. */
    @NotNull
    static List<String> signatures(byte @NotNull [] bytes) {
        ClassModel model = ClassFile.of().parse(bytes);
        List<String> signatures = new ArrayList<>();
        add(signatures, "class", model);
        model.fields().forEach(f -> add(signatures, "field " + f.fieldName().stringValue(), f));
        model.methods()
                .forEach(m ->
                        add(
                                signatures,
                                "method "
                                        + m.methodName().stringValue()
                                        + m.methodType().stringValue(),
                                m));
        model.findAttribute(Attributes.record())
                .ifPresent(record ->
                        record.components()
                                .forEach(c ->
                                        c.findAttribute(Attributes.signature())
                                                .ifPresent(s ->
                                                        signatures.add(
                                                                "component "
                                                                        + c.name().stringValue()
                                                                        + " "
                                                                        + s.signature()
                                                                                .stringValue()))));
        signatures.sort(null);
        // javac writes an interface bound after an empty class bound ("::"), which the model does
        // not tell
        // apart from a class bound; the writer emits ":" for every class, nested or not.
        return signatures.stream().map(s -> s.replace("::", ":")).toList();
    }

    private static void add(
            @NotNull List<String> sink, @NotNull String owner, @NotNull AttributedElement element) {
        element.findAttribute(Attributes.signature())
                .ifPresent(s -> sink.add(owner + " " + s.signature().stringValue()));
    }

    private static void compile(@NotNull Path dir, @NotNull Shape shape) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("Target", shape.target());
        sources.put(
                "Caller",
                "public class Caller { public static String call() { " + shape.caller() + " } }");
        JavacFixtures.compile(dir, sources);
    }
}
