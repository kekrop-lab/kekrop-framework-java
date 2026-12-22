package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.StringWriter;
import java.lang.classfile.ClassFile;
import java.lang.classfile.attribute.SignatureAttribute;
import java.lang.constant.ClassDesc;
import java.lang.reflect.TypeVariable;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.tools.ToolProvider;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.class_.record.KekropRecord;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;
import org.kekrop.model.ast.typearg.list.KekropTypeArgumentList;

/**
 * Task #1080: a class, field, method or record component whose types nobody changed is written with its original
 * {@code Signature}, so the arguments of an outer level survive; a changed one gets a built, valid one.
 */
class KeptSignatureTest {

    private static final String CHAIN =
            "public class Chain<T> { "
                    + "public class Node { public T value; public Node next; public Node[] all; "
                    + "public java.util.List<Node> list; public Node self() { return this; } } "
                    + "public abstract class Shape { public abstract Node node(); "
                    + "public abstract void take(Node n); "
                    + "public abstract <X extends Exception> void fail() throws X; } "
                    + "public class Leaf extends Node { } }";

    private static final String PLAIN =
            "public class Plain extends B<String>.C<Integer> { "
                    + "public Plain() { new B<String>().super(); } "
                    + "public B<String>.C<Integer> field; "
                    + "public B<String>.C<Integer> get() { return field; } "
                    + "public abstract static class Holder { "
                    + "public abstract void put(B<String>.C<Integer> value); } "
                    + "public record Rec(B<String>.C<Integer> part) { } }";

    private static final String B = "public class B<X> { public class C<Y> { } }";

    // Pins BYTECODE-GENERICS-1, BYTECODE-GENERICS-6, BYTECODE-GENERICS-7, BYTECODE-GENERICS-13.
    @Test
    @DisplayName(
            "members naming a sibling inner class keep their Signature, and reflection and javac accept them")
    void siblingInnerClassSignaturesSurvive(@TempDir Path dir) throws Exception {
        JavacFixtures.compile(dir, Map.of("Chain", CHAIN));
        List<String> before = reflected(dir, "Chain$Node", "Chain$Shape", "Chain$Leaf");

        for (String name : List.of("Chain$Node", "Chain$Shape", "Chain$Leaf")) {
            rewrite(dir, "com.example." + name);
        }

        assertThat(reflected(dir, "Chain$Node", "Chain$Shape", "Chain$Leaf")).isEqualTo(before);
        javacAgainst(
                dir,
                "public class Use { String run(Chain<String>.Node n, Chain<String>.Leaf l) { "
                        + "String a = n.next.value; String b = n.all[0].self().value; "
                        + "String c = n.list.get(0).value; return l.next.value + a + b + c; } }");
    }

    // Pins BYTECODE-GENERICS-1, BYTECODE-RECORDS-5.
    @Test
    @DisplayName("a type of a generic outer level in a plain class keeps its Signature")
    void outerArgumentsSurviveInPlainClass(@TempDir Path dir) throws Exception {
        JavacFixtures.compile(dir, Map.of("B", B, "Plain", PLAIN));
        String[] names = {"Plain", "Plain$Holder", "Plain$Rec"};
        List<String> before = reflected(dir, names);

        for (String name : names) {
            rewrite(dir, "com.example." + name);
        }

        assertThat(reflected(dir, names)).isEqualTo(before);
    }

    // Pins BYTECODE-GENERICS-1.
    @Test
    @DisplayName(
            "a handler sees the arguments of the nested class's own level, and a built Signature is valid")
    void builtSignatureLeavesOuterArgumentsOut(@TempDir Path dir) throws Exception {
        JavacFixtures.compile(dir, Map.of("B", B, "Plain", PLAIN, "Chain", CHAIN));
        Path file = JavacFixtures.classFile(dir, "com.example.Plain");
        byte[] original = Files.readAllBytes(file);
        KekropPlainClass model = (KekropPlainClass) new BytecodeMapper().read(original);
        KekropType read = Objects.requireNonNull(model.getFieldByName("field")).getType();

        assertThat(((KekropComplexType) read).getArgumentList())
                .extracting(argument -> argument.getType().getName())
                .containsExactly("java.lang.Integer");
        KekropComplexType list =
                new KekropComplexTypeBuilder()
                        .withQName("java.util.List")
                        .withArgumentList(
                                KekropTypeArgumentList.of(
                                        new KekropTypeArgumentBuilder(read).build()))
                        .build();
        KekropPlainClass changed =
                model.createBuilder()
                        .withField(
                                new KekropClassFieldBuilder("added", list)
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .build())
                        .build();
        byte[] rewritten =
                new BytecodeMapper().write(changed, WriteOptions.ofOriginalBytes(original));
        BytecodeAssertions.assertValid(rewritten, dir);
        Files.write(file, rewritten);

        assertThat(EnclosingTypeVariableRoundTripTest.signatures(rewritten))
                .contains("field added Ljava/util/List<Lcom/example/B$C<Ljava/lang/Integer;>;>;")
                .contains("field field Lcom/example/B<Ljava/lang/String;>.C<Ljava/lang/Integer;>;");
        try (URLClassLoader loader = loader(dir)) {
            assertThat(
                            loader.loadClass("com.example.Plain")
                                    .getField("added")
                                    .getGenericType()
                                    .getTypeName())
                    .isEqualTo("java.util.List<com.example.B$C<java.lang.Integer>>");
        }
    }

    // Pins BYTECODE-GENERICS-1, BYTECODE-RECORDS-5.
    @Test
    @DisplayName(
            "a record component of a sibling type reads with its own level and keeps its Signature")
    void recordComponentOfOuterLevelKeepsSignature(@TempDir Path dir) throws Exception {
        JavacFixtures.compile(dir, Map.of("B", B, "Plain", PLAIN));
        byte[] original = Files.readAllBytes(JavacFixtures.classFile(dir, "com.example.Plain$Rec"));
        KekropRecord model = (KekropRecord) new BytecodeMapper().read(original);

        assertThat(
                        ((KekropComplexType) model.getRecordComponents().get(0).getType())
                                .getArgumentList())
                .extracting(argument -> argument.getType().getName())
                .containsExactly("java.lang.Integer");
    }

    // Pins BYTECODE-GENERICS-1, BYTECODE-GENERICS-8.
    @Test
    @DisplayName(
            "a changed throws list drops the original generic throws clause for a built Signature")
    void changedThrowsListIsNotContradictedBySignature(@TempDir Path dir) throws Exception {
        JavacFixtures.compile(
                dir,
                Map.of(
                        "Top",
                        "public abstract class Top { "
                                + "public abstract <X extends Exception> void fail(X x) throws X; }"));
        Path file = JavacFixtures.classFile(dir, "com.example.Top");
        byte[] original = Files.readAllBytes(file);
        KekropPlainClass model = (KekropPlainClass) new BytecodeMapper().read(original);
        KekropPlainMethod fail = model.getDeclaredMethods().iterator().next();
        KekropPlainMethod quiet =
                new KekropPlainMethodBuilder(fail.getName(), fail.getReturnType())
                        .withOwnClass(fail.getOwnClass())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.ABSTRACT)
                        .withTypeParameter(fail.getTypeParameterList().iterator().next())
                        .withParameter(fail.getParameterList().iterator().next())
                        .build();

        byte[] rewritten =
                new BytecodeMapper()
                        .write(
                                model.createBuilder().withoutMethod(fail).withMethod(quiet).build(),
                                WriteOptions.ofOriginalBytes(original));

        assertThat(EnclosingTypeVariableRoundTripTest.signatures(original))
                .containsExactly(
                        "method fail(Ljava/lang/Exception;)V <X:Ljava/lang/Exception;>(TX;)V^TX;");
        assertThat(EnclosingTypeVariableRoundTripTest.signatures(rewritten))
                .containsExactly(
                        "method fail(Ljava/lang/Exception;)V <X:Ljava/lang/Exception;>(TX;)V");
    }

    // Pins BYTECODE-GENERICS-1.
    @Test
    @DisplayName("an enum whose interfaces nobody changed keeps its class Signature")
    void enumKeepsClassSignature() {
        ClassDesc self = ClassDesc.of("com.example.Empty");
        String signature =
                "Ljava/lang/Enum<Lcom/example/Empty;>;"
                        + "Ljava/util/function/Supplier<Ljava/lang/String;>;";
        byte[] original =
                ClassFile.of()
                        .build(
                                self,
                                builder -> {
                                    builder.withFlags(
                                            ClassFile.ACC_PUBLIC
                                                    | ClassFile.ACC_FINAL
                                                    | ClassFile.ACC_ENUM);
                                    builder.withSuperclass(ClassDesc.of("java.lang.Enum"));
                                    builder.withInterfaceSymbols(
                                            ClassDesc.of("java.util.function.Supplier"));
                                    builder.with(
                                            SignatureAttribute.of(
                                                    builder.constantPool().utf8Entry(signature)));
                                });
        BytecodeMapper mapper = new BytecodeMapper();

        byte[] rewritten =
                mapper.write(mapper.read(original), WriteOptions.ofOriginalBytes(original));

        assertThat(EnclosingTypeVariableRoundTripTest.signatures(rewritten))
                .containsExactly("class " + signature);
    }

    // Pins BYTECODE-GENERICS-1, BYTECODE-OPACITY-5.
    @Test
    @DisplayName(
            "a copied method or constructor whose generic types changed gets a built Signature")
    void changedTypesOfCopiedBodyGetBuiltSignature(@TempDir Path dir) throws Exception {
        JavacFixtures.compile(
                dir,
                Map.of(
                        "Top",
                        "import java.util.List; public class Top { "
                                + "public Top(List<String> in) { } "
                                + "public List<String> typed() { return null; } "
                                + "public List<String> dropped() { return null; } "
                                + "public List added() { return null; } "
                                + "public <X> List<X> own(X x) { return null; } }"));
        Path file = JavacFixtures.classFile(dir, "com.example.Top");
        byte[] original = Files.readAllBytes(file);
        KekropPlainClass model = (KekropPlainClass) new BytecodeMapper().read(original);
        KekropConstructor constructor = model.getConstructorList().iterator().next();
        // A built class has no way to drop a constructor, so the model is assembled anew.
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder("com.example.Top").withAccessLevel(AccessLevel.PUBLIC);
        builder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(constructor.getOwnClass())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(
                                new KekropMethodParameterBuilder("in", list("Integer")).build())
                        .withStatement(constructor.getStatementList().get(0))
                        .build());
        Map<String, KekropType> returns =
                Map.of(
                        "typed", list("Integer"),
                        "dropped", complex("java.util.List"),
                        "added", list("Long"));
        for (KekropPlainMethod method : model.getDeclaredMethods()) {
            KekropType returned = returns.get(method.getName());
            if (returned == null) {
                builder.withMethod(method);
            } else {
                builder.withMethod(
                        new KekropPlainMethodBuilder(
                                        method.getName(),
                                        new KekropReturnTypeBuilder(returned).build())
                                .withOwnClass(method.getOwnClass())
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withStatement(method.getStatementList().get(0))
                                .build());
            }
        }

        byte[] rewritten =
                new BytecodeMapper().write(builder.build(), WriteOptions.ofOriginalBytes(original));

        BytecodeAssertions.assertValid(rewritten, dir);
        assertThat(EnclosingTypeVariableRoundTripTest.signatures(rewritten))
                .containsExactly(
                        "method <init>(Ljava/util/List;)V (Ljava/util/List<Ljava/lang/Integer;>;)V",
                        "method added()Ljava/util/List; ()Ljava/util/List<Ljava/lang/Long;>;",
                        "method own(Ljava/lang/Object;)Ljava/util/List; "
                                + "<X:Ljava/lang/Object;>(TX;)Ljava/util/List<TX;>;",
                        "method typed()Ljava/util/List; ()Ljava/util/List<Ljava/lang/Integer;>;");
    }

    // Pins BYTECODE-GENERICS-1, BYTECODE-GENERICS-3, BYTECODE-NESTING-6.
    @Test
    @DisplayName(
            "a written local or anonymous class answers its enclosing method and field types as before")
    void localAndAnonymousClassKeepTheMethodsVariable(@TempDir Path dir) throws Exception {
        JavacFixtures.compile(
                dir,
                Map.of(
                        "Top",
                        "public class Top { public static <T extends Number> void run(T x) { "
                                + "class Local { T value; T[] all; java.util.List<T> list; } "
                                + "new Object() { T kept = x; }; } }"));
        String[] names = {"com.example.Top$1Local", "com.example.Top$1"};
        List<String> before = enclosed(dir, names);

        for (String name : names) {
            rewrite(dir, name);
        }

        assertThat(enclosed(dir, names)).isEqualTo(before);
        assertThat(before)
                .contains(
                        "com.example.Top$1Local value T of public static void com.example.Top.run(java.lang.Number)",
                        "com.example.Top$1 kept T of public static void com.example.Top.run(java.lang.Number)");
    }

    /** Per field: its generic type and, for a variable, the declaration that the variable resolves to. */
    @NotNull
    private static List<String> enclosed(@NotNull Path dir, @NotNull String... names)
            throws Exception {
        List<String> result = new ArrayList<>();
        try (URLClassLoader loader = loader(dir)) {
            for (String name : names) {
                Class<?> type = loader.loadClass(name);
                result.add(name + " enclosing " + type.getEnclosingMethod());
                for (var field : type.getDeclaredFields()) {
                    // javac's captured-value field; the model has no synthetic flag.
                    if (field.getName().startsWith("val$")) {
                        continue;
                    }
                    var generic = field.getGenericType();
                    result.add(
                            name
                                    + " "
                                    + field.getName()
                                    + " "
                                    + generic.getTypeName()
                                    + (generic instanceof TypeVariable<?> variable
                                            ? " of " + variable.getGenericDeclaration()
                                            : ""));
                }
            }
        }
        result.sort(null);
        return result;
    }

    @NotNull
    private static KekropComplexType complex(@NotNull String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    @NotNull
    private static KekropType list(@NotNull String element) {
        return new KekropComplexTypeBuilder()
                .withQName("java.util.List")
                .withArgumentList(
                        KekropTypeArgumentList.of(
                                new KekropTypeArgumentBuilder(complex("java.lang." + element))
                                        .build()))
                .build();
    }

    /** Every generic type that reflection answers for the classes: it throws on an invalid {@code Signature}. */
    @NotNull
    private static List<String> reflected(@NotNull Path dir, @NotNull String... names)
            throws Exception {
        List<String> result = new ArrayList<>();
        try (URLClassLoader loader = loader(dir)) {
            for (String name : names) {
                Class<?> type = loader.loadClass("com.example." + name);
                result.add(name + " super " + type.getGenericSuperclass().getTypeName());
                for (var field : type.getDeclaredFields()) {
                    result.add(field.getName() + " " + field.getGenericType().getTypeName());
                }
                for (var method : type.getDeclaredMethods()) {
                    result.add(
                            method.getName()
                                    + " "
                                    + method.getGenericReturnType().getTypeName()
                                    + " "
                                    + Arrays.toString(method.getGenericParameterTypes())
                                    + " "
                                    + Arrays.toString(method.getGenericExceptionTypes()));
                }
                if (type.isRecord()) {
                    for (var component : type.getRecordComponents()) {
                        result.add(
                                component.getName()
                                        + " "
                                        + component.getGenericType().getTypeName());
                    }
                }
            }
        }
        result.sort(null);
        return result;
    }

    @NotNull
    private static URLClassLoader loader(@NotNull Path dir) throws Exception {
        return new URLClassLoader(new URL[] {dir.toUri().toURL()});
    }

    private static void rewrite(@NotNull Path dir, @NotNull String binaryName) throws Exception {
        Path file = JavacFixtures.classFile(dir, binaryName);
        byte[] original = Files.readAllBytes(file);
        BytecodeMapper mapper = new BytecodeMapper();
        byte[] rewritten =
                mapper.write(mapper.read(original), WriteOptions.ofOriginalBytes(original));
        BytecodeAssertions.assertValid(rewritten, dir);
        assertThat(EnclosingTypeVariableRoundTripTest.signatures(rewritten))
                .as("signatures of %s", binaryName)
                .isEqualTo(EnclosingTypeVariableRoundTripTest.signatures(original));
        Files.write(file, rewritten);
    }

    private static void javacAgainst(@NotNull Path dir, @NotNull String source) throws Exception {
        Path file = dir.resolve("src/com/example/Use.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "package com.example; " + source);
        StringWriter diagnostics = new StringWriter();
        var compiler = ToolProvider.getSystemJavaCompiler();
        try (var files = compiler.getStandardFileManager(null, null, null)) {
            boolean compiled =
                    compiler.getTask(
                                    diagnostics,
                                    files,
                                    null,
                                    List.of("-classpath", dir.toString(), "-d", dir.toString()),
                                    null,
                                    files.getJavaFileObjects(file))
                            .call();
            assertThat(compiled).as("javac%n%s", diagnostics).isTrue();
        }
    }
}
