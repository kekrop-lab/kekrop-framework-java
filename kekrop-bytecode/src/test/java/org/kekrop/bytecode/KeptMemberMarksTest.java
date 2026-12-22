package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.DeprecatedAttribute;
import java.lang.classfile.attribute.MethodParametersAttribute;
import java.lang.classfile.constantpool.Utf8Entry;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocationBuilder;
import org.kekrop.model.ast.statement.unparsed.UnparsedStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayTypeBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * The marks of an original member that the model cannot carry and that callers see: {@code ACC_VARARGS},
 * {@code Deprecated} and {@code MethodParameters} (BYTECODE-GAPS-2). Every fixture is compiled by
 * {@code javac -parameters}, written with its original bytes, verified and loaded.
 */
@DisplayName("a written member keeps the varargs, deprecation and parameter marks of its original")
class KeptMemberMarksTest {

    private static final String JOIN_DESCRIPTOR = "([Ljava/lang/String;)Ljava/lang/String;";
    private static final String INNER_INIT_DESCRIPTOR = "(Lcom/example/Outer;[Ljava/lang/String;)V";

    private static final Map<String, String> SOURCES =
            Map.of(
                    "Shapes",
                    """
                    public interface Shapes {
                        /** @deprecated javadoc only */
                        String regen(final int count, final String... rest);
                    }
                    """,
                    "Base",
                    """
                    public abstract class Base {
                        @Deprecated
                        public abstract String regen(String... rest);
                    }
                    """,
                    "Old",
                    """
                    /** @deprecated javadoc only */
                    public class Old {
                        /** @deprecated javadoc only */
                        public int documented;

                        @Deprecated public String annotated;

                        public int plain;

                        /** @deprecated javadoc only */
                        public Old(final String... names) {}

                        @Deprecated
                        public static String join(final String... parts) {
                            return String.join("+", parts);
                        }
                    }
                    """,
                    "Marked",
                    """
                    @Deprecated
                    public class Marked {}
                    """,
                    "Outer",
                    """
                    public class Outer {
                        public class Inner {
                            /** @deprecated javadoc only */
                            public Inner(final String... names) {}
                        }
                    }
                    """,
                    "Pair",
                    """
                    public record Pair(@Deprecated String left, String right) {}
                    """,
                    "Label",
                    """
                    public @interface Label {
                        /** @deprecated javadoc only */
                        String value();
                    }
                    """);

    @TempDir private Path dir;

    private final BytecodeMapper mapper = new BytecodeMapper();

    // BYTECODE-GAPS-2, BYTECODE-METHODS-7, BYTECODE-MODIFIERS-7
    @Test
    void regeneratedInterfaceMethod_keepsVarargsDeprecationAndParameters() throws Exception {
        byte[] original = compiled("com.example.Shapes");
        String descriptor = "(I[Ljava/lang/String;)Ljava/lang/String;";
        Marks expected = methodMarks(original, "regen", descriptor);
        assertThat(expected).isEqualTo(new Marks(true, 1, List.of("count:16", "rest:16"), 1));

        byte[] written = rewrite(original);

        assertThat(methodMarks(written, "regen", descriptor)).isEqualTo(expected);
        try (URLClassLoader loader = loaderWith("com.example.Shapes", written)) {
            var method =
                    loader.loadClass("com.example.Shapes")
                            .getDeclaredMethod("regen", int.class, String[].class);
            assertThat(method.isVarArgs()).isTrue();
            assertThat(method.getParameters()[0].getName()).isEqualTo("count");
        }
    }

    // BYTECODE-GAPS-2, BYTECODE-MODIFIERS-7
    @Test
    void regeneratedAbstractClassMethod_keepsVarargsDeprecationAndParameters() throws Exception {
        byte[] original = compiled("com.example.Base");
        Marks expected = methodMarks(original, "regen", JOIN_DESCRIPTOR);
        assertThat(expected).isEqualTo(new Marks(true, 1, List.of("rest:0"), 1));

        byte[] written = rewrite(original);

        assertThat(methodMarks(written, "regen", JOIN_DESCRIPTOR)).isEqualTo(expected);
        try (URLClassLoader loader = loaderWith("com.example.Base", written)) {
            var method =
                    loader.loadClass("com.example.Base").getDeclaredMethod("regen", String[].class);
            assertThat(method.isVarArgs()).isTrue();
        }
    }

    // BYTECODE-GAPS-2
    @Test
    void wrapperOfARelocatedBody_keepsVarargsDeprecationAndParameters() throws Exception {
        byte[] original = compiled("com.example.Old");
        Marks expected = methodMarks(original, "join", JOIN_DESCRIPTOR);
        assertThat(expected).isEqualTo(new Marks(true, 1, List.of("parts:16"), 1));

        byte[] written = writeWrapped(original);

        assertThat(methodMarks(written, "join", JOIN_DESCRIPTOR)).isEqualTo(expected);
        try (URLClassLoader loader = loaderWith("com.example.Old", written)) {
            var method = loader.loadClass("com.example.Old").getMethod("join", String[].class);
            assertThat(method.isVarArgs()).isTrue();
            assertThat(method.getParameters()[0].getName()).isEqualTo("parts");
        }
    }

    // BYTECODE-RELOCATION-3
    @Test
    void relocatedHelper_keepsItsMarksExactlyOnce() throws Exception {
        byte[] original = compiled("com.example.Old");

        byte[] written = writeWrapped(original);

        assertThat(methodMarks(written, "join$original", JOIN_DESCRIPTOR))
                .isEqualTo(methodMarks(original, "join", JOIN_DESCRIPTOR));
        try (URLClassLoader loader = loaderWith("com.example.Old", written)) {
            assertThat(
                            loader.loadClass("com.example.Old")
                                    .getDeclaredMethod("join$original", String[].class))
                    .isNotNull();
        }
    }

    // BYTECODE-GAPS-2
    @Test
    void regeneratedConstructor_keepsVarargsDeprecationAndMandatedParameter() throws Exception {
        byte[] original = compiled("com.example.Outer$Inner");
        Marks expected = methodMarks(original, "<init>", INNER_INIT_DESCRIPTOR);
        assertThat(expected.varargs()).isTrue();
        assertThat(expected.deprecated()).isEqualTo(1);
        assertThat(expected.parameters()).hasSize(2);
        assertThat(expected.parameters().getFirst())
                .as("the outer instance is final and mandated")
                .isEqualTo("this$0:" + (ClassFile.ACC_FINAL | ClassFile.ACC_MANDATED));
        KekropPlainClass model =
                new KekropPlainClassBuilder("com.example.Outer$Inner")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withOwnClass(owner("com.example.Outer$Inner"))
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withParameter(
                                                new KekropMethodParameterBuilder(
                                                                "arg0",
                                                                complex("com.example.Outer"))
                                                        .build())
                                        .withParameter(
                                                new KekropMethodParameterBuilder(
                                                                "arg1", stringArray())
                                                        .build())
                                        .withStatement(
                                                new SuperConstructorInvocationBuilder().build())
                                        .build())
                        .build();

        byte[] written = mapper.write(model, WriteOptions.ofOriginalBytes(original));

        BytecodeAssertions.assertValid(written);
        assertThat(methodMarks(written, "<init>", INNER_INIT_DESCRIPTOR)).isEqualTo(expected);
        try (URLClassLoader loader = loaderWith("com.example.Outer$Inner", written)) {
            Class<?> outer = loader.loadClass("com.example.Outer");
            var constructor =
                    loader.loadClass("com.example.Outer$Inner")
                            .getDeclaredConstructor(outer, String[].class);
            assertThat(constructor.isVarArgs()).isTrue();
        }
    }

    // BYTECODE-GAPS-2
    @Test
    void copiedConstructorAndMethod_keepTheirMarksExactlyOnce() throws Exception {
        byte[] original = compiled("com.example.Old");

        byte[] written = rewrite(original);

        assertThat(methodMarks(written, "<init>", "([Ljava/lang/String;)V"))
                .isEqualTo(new Marks(true, 1, List.of("names:16"), 1));
        assertThat(methodMarks(written, "join", JOIN_DESCRIPTOR))
                .isEqualTo(new Marks(true, 1, List.of("parts:16"), 1));
        try (URLClassLoader loader = loaderWith("com.example.Old", written)) {
            var constructor =
                    loader.loadClass("com.example.Old").getDeclaredConstructor(String[].class);
            assertThat(constructor.isVarArgs()).isTrue();
        }
    }

    // BYTECODE-GAPS-2
    @Test
    void copiedInnerConstructor_keepsItsMandatedParameter() throws Exception {
        byte[] original = compiled("com.example.Outer$Inner");

        byte[] written = rewrite(original);

        assertThat(methodMarks(written, "<init>", INNER_INIT_DESCRIPTOR))
                .isEqualTo(methodMarks(original, "<init>", INNER_INIT_DESCRIPTOR));
        try (URLClassLoader loader = loaderWith("com.example.Outer$Inner", written)) {
            assertThat(loader.loadClass("com.example.Outer$Inner").getDeclaredConstructors())
                    .isNotEmpty();
        }
    }

    // BYTECODE-GAPS-2
    @Test
    void javadocDeprecatedClass_staysDeprecated() throws Exception {
        byte[] original = compiled("com.example.Old");
        assertThat(classDeprecations(original)).isEqualTo(1);

        byte[] written = rewrite(original);

        assertThat(classDeprecations(written)).isEqualTo(1);
    }

    // BYTECODE-GAPS-2
    @Test
    void annotatedDeprecatedClass_keepsTheAttribute() throws Exception {
        byte[] original = compiled("com.example.Marked");
        assertThat(classDeprecations(original)).isEqualTo(1);

        byte[] written = rewrite(original);

        assertThat(classDeprecations(written)).isEqualTo(1);
        try (URLClassLoader loader = loaderWith("com.example.Marked", written)) {
            assertThat(loader.loadClass("com.example.Marked").isAnnotationPresent(Deprecated.class))
                    .isTrue();
        }
    }

    // BYTECODE-GAPS-2
    @Test
    void deprecatedFields_stayDeprecated() throws Exception {
        byte[] original = compiled("com.example.Old");

        byte[] written = rewrite(original);

        assertThat(fieldDeprecations(written, "documented", "I")).isEqualTo(1);
        assertThat(fieldDeprecations(written, "annotated", "Ljava/lang/String;")).isEqualTo(1);
        assertThat(fieldDeprecations(written, "plain", "I")).isZero();
    }

    // BYTECODE-GAPS-2
    @Test
    void deprecatedRecordComponent_keepsItsBackingFieldDeprecated() throws Exception {
        byte[] original = compiled("com.example.Pair");
        assertThat(fieldDeprecations(original, "left", "Ljava/lang/String;")).isEqualTo(1);

        byte[] written = rewrite(original);

        assertThat(fieldDeprecations(written, "left", "Ljava/lang/String;")).isEqualTo(1);
        assertThat(fieldDeprecations(written, "right", "Ljava/lang/String;")).isZero();
    }

    // BYTECODE-GAPS-2
    @Test
    void deprecatedAnnotationElement_staysDeprecated() throws Exception {
        byte[] original = compiled("com.example.Label");

        byte[] written = rewrite(original);

        assertThat(methodMarks(written, "value", "()Ljava/lang/String;").deprecated()).isEqualTo(1);
    }

    // BYTECODE-GAPS-2
    @Test
    void addedMethodAndField_getNoMarks() throws Exception {
        byte[] original = compiled("com.example.Old");
        KekropPlainClass model =
                new KekropPlainClassBuilder("com.example.Old")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withField(
                                new KekropClassFieldBuilder()
                                        .withName("added")
                                        .withType(intType())
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .build())
                        .withMethod(generatedStatic("added", stringType()))
                        .build();

        byte[] written = mapper.write(model, WriteOptions.ofOriginalBytes(original));

        BytecodeAssertions.assertValid(written);
        assertThat(methodMarks(written, "added", JOIN_DESCRIPTOR)).isEqualTo(Marks.NONE);
        assertThat(fieldDeprecations(written, "added", "I")).isZero();
        try (URLClassLoader loader = loaderWith("com.example.Old", written)) {
            var method = loader.loadClass("com.example.Old").getMethod("added", String[].class);
            assertThat(method.isVarArgs()).isFalse();
        }
    }

    // BYTECODE-GAPS-2
    @Test
    void membersWithAChangedDescriptor_getNoMarks() throws Exception {
        byte[] original = compiled("com.example.Old");
        KekropPlainClass model =
                new KekropPlainClassBuilder("com.example.Old")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withField(
                                new KekropClassFieldBuilder()
                                        .withName("documented")
                                        .withType(stringType())
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .build())
                        .withMethod(generatedStatic("join", complex("java.lang.Object")))
                        .build();

        byte[] written = mapper.write(model, WriteOptions.ofOriginalBytes(original));

        BytecodeAssertions.assertValid(written);
        assertThat(methodMarks(written, "join", "([Ljava/lang/String;)Ljava/lang/Object;"))
                .isEqualTo(Marks.NONE);
        assertThat(fieldDeprecations(written, "documented", "Ljava/lang/String;")).isZero();
        try (URLClassLoader loader = loaderWith("com.example.Old", written)) {
            assertThat(loader.loadClass("com.example.Old").getMethod("join", String[].class))
                    .isNotNull();
        }
    }

    // BYTECODE-GAPS-2
    @Test
    void writeWithoutOriginalBytes_addsNoMarks() throws Exception {
        byte[] original = compiled("com.example.Shapes");

        byte[] written = mapper.write(mapper.read(original));

        BytecodeAssertions.assertValid(written);
        assertThat(methodMarks(written, "regen", "(I[Ljava/lang/String;)Ljava/lang/String;"))
                .isEqualTo(Marks.NONE);
    }

    // === helpers
    // ===================================================================================

    private byte @NotNull [] compiled(@NotNull String binaryName) throws IOException {
        JavacFixtures.compile(dir, SOURCES, List.of("-parameters"));
        return Files.readAllBytes(JavacFixtures.classFile(dir, binaryName));
    }

    private byte @NotNull [] rewrite(byte @NotNull [] original) {
        KekropClass<?> model = mapper.read(original);
        byte[] written = mapper.write(model, WriteOptions.ofOriginalBytes(original));
        BytecodeAssertions.assertValid(written);
        return written;
    }

    /** {@code join}'s body moves to {@code join$original} and a generated {@code join} takes its place. */
    private byte @NotNull [] writeWrapped(byte @NotNull [] original) {
        KekropPlainMethod helper =
                new KekropPlainMethodBuilder(
                                "join$original", new KekropReturnTypeBuilder(stringType()).build())
                        .withOwnClass(owner("com.example.Old"))
                        .withAccessLevel(AccessLevel.PRIVATE)
                        .withModifier(KekropModifier.STATIC)
                        .withParameter(
                                new KekropMethodParameterBuilder("arg0", stringArray()).build())
                        .withStatement(new UnparsedStatementBuilder().build())
                        .build();
        KekropPlainClass model =
                new KekropPlainClassBuilder("com.example.Old")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(helper)
                        .withMethod(generatedStatic("join", stringType()))
                        .build();
        byte[] written =
                mapper.write(
                        model,
                        WriteOptions.ofOriginalBytes(original)
                                .withOpaqueSourceRemap(
                                        Map.of(
                                                "join$original" + JOIN_DESCRIPTOR,
                                                "join" + JOIN_DESCRIPTOR)));
        BytecodeAssertions.assertValid(written);
        return written;
    }

    @NotNull
    private static KekropPlainMethod generatedStatic(
            @NotNull String name, @NotNull KekropType returnType) {
        return new KekropPlainMethodBuilder(name, new KekropReturnTypeBuilder(returnType).build())
                .withOwnClass(owner("com.example.Old"))
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC)
                .withParameter(new KekropMethodParameterBuilder("arg0", stringArray()).build())
                .withStatement(
                        new ReturnStatementBuilder()
                                .withExpression(
                                        new StringLiteralExpressionBuilder()
                                                .withValue("generated")
                                                .build())
                                .build())
                .build();
    }

    @NotNull
    private static KekropClass<?> owner(@NotNull String qName) {
        return new KekropPlainClassBuilder(qName).withAccessLevel(AccessLevel.PUBLIC).build();
    }

    @NotNull
    private static KekropType complex(@NotNull String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    @NotNull
    private static KekropType stringType() {
        return complex("java.lang.String");
    }

    @NotNull
    private static KekropType stringArray() {
        return new KekropArrayTypeBuilder().withType(stringType()).build();
    }

    @NotNull
    private static KekropType intType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
    }

    /** A loader over the compiled fixtures with {@code binaryName} replaced by {@code written}. */
    @NotNull
    private URLClassLoader loaderWith(@NotNull String binaryName, byte @NotNull [] written)
            throws IOException {
        Files.write(JavacFixtures.classFile(dir, binaryName), written);
        return new URLClassLoader(
                new URL[] {dir.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }

    /**
     * @param varargs         whether {@code ACC_VARARGS} is set
     * @param deprecated      the number of {@code Deprecated} attributes
     * @param parameters      {@code name:flags} of each {@code MethodParameters} entry
     * @param parameterTables the number of {@code MethodParameters} attributes
     */
    private record Marks(
            boolean varargs, int deprecated, List<String> parameters, int parameterTables) {
        static final Marks NONE = new Marks(false, 0, List.of(), 0);
    }

    @NotNull
    private static Marks methodMarks(
            byte @NotNull [] bytes, @NotNull String name, @NotNull String descriptor) {
        ClassModel model = ClassFile.of().parse(bytes);
        MethodModel method =
                model.methods().stream()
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

    private static int classDeprecations(byte @NotNull [] bytes) {
        return ClassFile.of().parse(bytes).findAttributes(Attributes.deprecated()).size();
    }

    private static int fieldDeprecations(
            byte @NotNull [] bytes, @NotNull String name, @NotNull String descriptor) {
        FieldModel field =
                ClassFile.of().parse(bytes).fields().stream()
                        .filter(f -> f.fieldName().equalsString(name))
                        .filter(f -> f.fieldType().equalsString(descriptor))
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("no field " + name));
        return field.findAttributes(Attributes.deprecated()).size();
    }
}
