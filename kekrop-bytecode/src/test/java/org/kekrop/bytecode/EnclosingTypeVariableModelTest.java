package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.classfile.ClassBuilder;
import java.lang.classfile.ClassFile;
import java.lang.classfile.attribute.InnerClassInfo;
import java.lang.classfile.attribute.InnerClassesAttribute;
import java.lang.classfile.attribute.RecordAttribute;
import java.lang.classfile.attribute.RecordComponentInfo;
import java.lang.classfile.attribute.SignatureAttribute;
import java.lang.classfile.constantpool.ConstantPoolBuilder;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.record.KekropRecord;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.this_.ThisExpressionBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayTypeBuilder;
import org.kekrop.model.ast.type.variable.KekropTypeVariable;
import org.kekrop.model.ast.type.variable.KekropTypeVariableBuilder;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;
import org.kekrop.model.ast.typeparam.KekropTypeParameterBuilder;

/**
 * Task #1080: what a handler sees of a variable that an enclosing declaration declares, what a write does with a
 * member it adds or a body it generates over one, and which names stay malformed input.
 */
class EnclosingTypeVariableModelTest {

    private static final String INNER = "com.example.Target$Inner";

    private static final String SOURCE =
            "public class Target<T extends Number> { public class Inner { "
                    + "public T value; "
                    + "public T get() { return value; } "
                    + "public T direct() { return null; } "
                    + "public T viaCall() { return null; } } }";

    // Pins BYTECODE-GENERICS-3, BYTECODE-GENERICS-4.
    @Test
    @DisplayName("a handler sees the name of an enclosing variable, and no bound for it")
    void handlerSeesNameWithoutBound(@TempDir Path dir) throws Exception {
        KekropPlainClass model = read(compile(dir));

        KekropType field = field(model, "value").getType();
        KekropType returned = method(model, "get").getReturnType().getType();

        assertThat(List.of(field, returned))
                .allSatisfy(type -> {
                    assertThat(type).isInstanceOf(KekropTypeVariable.class);
                    KekropTypeVariable variable = (KekropTypeVariable) type;
                    assertThat(variable.getName()).isEqualTo("T");
                    assertThat(variable.getParameter().getBounds()).isEmpty();
                });
        assertThat(model.getTypeParameterList()).isEmpty();
        assertThat(method(model, "get").getTypeParameterList()).isEmpty();
    }

    // Pins BYTECODE-GENERICS-13, BYTECODE-ACCESS-1.
    @Test
    @DisplayName(
            "a generated body reaches a read field and method typed by an enclosing variable "
                    + "with their original descriptors")
    void generatedBodyUsesOriginalDescriptors(@TempDir Path dir) throws Exception {
        byte[] original = compile(dir);
        KekropPlainClass model = read(original);
        KekropPlainMethod direct = method(model, "direct");
        KekropPlainMethod viaCall = method(model, "viaCall");
        KekropExpression fieldRead = thisField(field(model, "value"));
        KekropExpression call =
                new MethodInvocationExpressionBuilder()
                        .withTarget(new ThisExpressionBuilder().build())
                        .withMethod(method(model, "get"))
                        .build();
        KekropPlainClass changed =
                model.createBuilder()
                        .withoutMethod(direct)
                        .withMethod(returning(direct, fieldRead))
                        .withoutMethod(viaCall)
                        .withMethod(returning(viaCall, call))
                        .build();

        byte[] rewritten =
                new BytecodeMapper().write(changed, WriteOptions.ofOriginalBytes(original));

        BytecodeAssertions.assertValid(rewritten, dir);
        Files.write(JavacFixtures.classFile(dir, INNER), rewritten);
        try (URLClassLoader loader = new URLClassLoader(new URL[] {dir.toUri().toURL()})) {
            Class<?> outer = loader.loadClass("com.example.Target");
            Class<?> inner = loader.loadClass(INNER);
            Object instance =
                    inner.getConstructor(outer).newInstance(outer.getConstructor().newInstance());
            inner.getField("value").set(instance, 11);
            assertThat(inner.getMethod("direct").invoke(instance)).isEqualTo(11);
            assertThat(inner.getMethod("viaCall").invoke(instance)).isEqualTo(11);
        }
    }

    private record Addition(
            byte @NotNull [] original,
            @NotNull KekropPlainClass model,
            @NotNull KekropType variable) {

        void assertWriteFails(@NotNull String member, @NotNull KekropPlainClass changed) {
            assertThatThrownBy(() ->
                            new BytecodeMapper()
                                    .write(changed, WriteOptions.ofOriginalBytes(original)))
                    .isInstanceOf(BytecodeException.class)
                    .hasMessageContaining("Inner")
                    .hasMessageContaining(member);
        }

        /** A method that returns the class's own {@code value} field. */
        @NotNull
        KekropPlainMethodBuilder method(@NotNull String name, @NotNull KekropType returnType) {
            return new KekropPlainMethodBuilder(
                            name, new KekropReturnTypeBuilder(returnType).build())
                    .withOwnClass(model)
                    .withAccessLevel(AccessLevel.PUBLIC)
                    .withStatement(
                            new ReturnStatementBuilder()
                                    .withExpression(thisField(field(model, "value")))
                                    .build());
        }
    }

    // Pins BYTECODE-GENERICS-13.
    @TestFactory
    @DisplayName("an added member typed by an enclosing variable fails the write, naming it")
    Stream<DynamicTest> addedMembersFailTheWrite(@TempDir Path dir) {
        Map<String, Consumer<Addition>> additions = new LinkedHashMap<>();
        additions.put(
                "a field",
                a ->
                        a.assertWriteFails(
                                "addedField",
                                a.model()
                                        .createBuilder()
                                        .withField(field("addedField", a.variable()))
                                        .build()));
        additions.put(
                "a field of an array type",
                a ->
                        a.assertWriteFails(
                                "addedArray",
                                a.model()
                                        .createBuilder()
                                        .withField(
                                                field(
                                                        "addedArray",
                                                        new KekropArrayTypeBuilder()
                                                                .withType(a.variable())
                                                                .build()))
                                        .build()));
        additions.put(
                "a method",
                a ->
                        a.assertWriteFails(
                                "addedMethod",
                                a.model()
                                        .createBuilder()
                                        .withMethod(a.method("addedMethod", a.variable()).build())
                                        .build()));
        additions.put(
                "a method whose own variable is bounded by it",
                a -> {
                    KekropTypeParameter own =
                            new KekropTypeParameterBuilder("R")
                                    .withBound(new KekropTypeArgumentBuilder(a.variable()).build())
                                    .build();
                    KekropType r =
                            new KekropTypeVariableBuilder()
                                    .withParameter(new KekropTypeParameterBuilder("R").build())
                                    .build();
                    a.assertWriteFails(
                            "addedGeneric",
                            a.model()
                                    .createBuilder()
                                    .withMethod(
                                            a.method("addedGeneric", r)
                                                    .withTypeParameter(own)
                                                    .build())
                                    .build());
                });
        return additions.entrySet().stream()
                .map(addition ->
                        DynamicTest.dynamicTest(
                                addition.getKey(),
                                () -> {
                                    Path classes = dir.resolve(addition.getKey().replace(' ', '-'));
                                    byte[] original = compile(classes);
                                    KekropPlainClass model = read(original);
                                    addition.getValue()
                                            .accept(
                                                    new Addition(
                                                            original,
                                                            model,
                                                            field(model, "value").getType()));
                                }));
    }

    // Pins BYTECODE-GENERICS-3.
    @TestFactory
    @DisplayName("an undeclared variable name in a top-level class is malformed input")
    Stream<DynamicTest> undeclaredNameInTopLevelClassIsMalformed() {
        Map<String, Consumer<ClassBuilder>> shapes = new LinkedHashMap<>();
        shapes.put(
                "in a field signature",
                builder ->
                        builder.withField(
                                "value",
                                ConstantDescs.CD_Object,
                                field ->
                                        field.withFlags(ClassFile.ACC_PUBLIC)
                                                .with(signature("TX;"))));
        shapes.put(
                "in a method signature",
                builder ->
                        builder.withMethod(
                                "get",
                                MethodTypeDesc.of(ConstantDescs.CD_Object),
                                ClassFile.ACC_PUBLIC | ClassFile.ACC_ABSTRACT,
                                method -> method.with(signature("()TX;"))));
        shapes.put(
                "in the class signature",
                builder ->
                        builder.with(
                                signature("Ljava/lang/Object;Ljava/util/function/Supplier<TX;>;")));
        shapes.put(
                "beside the InnerClasses entry of a class it declares",
                builder -> {
                    builder.with(
                            InnerClassesAttribute.of(
                                    InnerClassInfo.of(
                                            ClassDesc.of("com.example.Top$Member"),
                                            Optional.of(ClassDesc.of("com.example.Top")),
                                            Optional.of("Member"),
                                            ClassFile.ACC_PUBLIC)));
                    builder.withField(
                            "value",
                            ConstantDescs.CD_Object,
                            field -> field.withFlags(ClassFile.ACC_PUBLIC).with(signature("TX;")));
                });
        return shapes.entrySet().stream()
                .map(shape ->
                        DynamicTest.dynamicTest(
                                shape.getKey(),
                                () -> {
                                    byte[] bytes =
                                            ClassFile.of()
                                                    .build(
                                                            ClassDesc.of("com.example.Top"),
                                                            builder -> {
                                                                builder.withFlags(
                                                                        ClassFile.ACC_PUBLIC
                                                                                | ClassFile
                                                                                        .ACC_ABSTRACT);
                                                                shape.getValue().accept(builder);
                                                            });

                                    assertThatThrownBy(() -> new BytecodeMapper().read(bytes))
                                            .isInstanceOf(BytecodeException.class)
                                            .hasStackTraceContaining("'X'");
                                }));
    }

    // Pins BYTECODE-GENERICS-3, BYTECODE-GENERICS-6. javac writes no such record (a member record
    // is static),
    // so the class file is built with the Class-File API.
    @Test
    @DisplayName("a record component of a member class reads and keeps an enclosing variable")
    void recordComponentOfMemberClassReads() {
        ClassDesc self = ClassDesc.of("com.example.Top$Rec");
        byte[] original =
                ClassFile.of()
                        .build(
                                self,
                                builder -> {
                                    builder.withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL);
                                    builder.withSuperclass(ClassDesc.of("java.lang.Record"));
                                    builder.with(
                                            InnerClassesAttribute.of(
                                                    InnerClassInfo.of(
                                                            self,
                                                            Optional.of(
                                                                    ClassDesc.of(
                                                                            "com.example.Top")),
                                                            Optional.of("Rec"),
                                                            ClassFile.ACC_PUBLIC
                                                                    | ClassFile.ACC_STATIC
                                                                    | ClassFile.ACC_FINAL)));
                                    builder.with(
                                            RecordAttribute.of(
                                                    RecordComponentInfo.of(
                                                            "value",
                                                            ConstantDescs.CD_Number,
                                                            signature("TT;"))));
                                    builder.withField(
                                            "value",
                                            ConstantDescs.CD_Number,
                                            field ->
                                                    field.withFlags(
                                                                    ClassFile.ACC_PRIVATE
                                                                            | ClassFile.ACC_FINAL)
                                                            .with(signature("TT;")));
                                });
        BytecodeMapper mapper = new BytecodeMapper();

        KekropClass<?> model = mapper.read(original);
        byte[] rewritten = mapper.write(model, WriteOptions.ofOriginalBytes(original));

        assertThat(model).isInstanceOf(KekropRecord.class);
        assertThat(Objects.requireNonNull(model.getFieldMap().get("value")).getType())
                .isInstanceOf(KekropTypeVariable.class);
        BytecodeAssertions.assertValid(rewritten);
        assertThat(JavacFixtures.members(rewritten)).isEqualTo(JavacFixtures.members(original));
        assertThat(EnclosingTypeVariableRoundTripTest.signatures(rewritten))
                .isEqualTo(EnclosingTypeVariableRoundTripTest.signatures(original));
    }

    @NotNull
    private static SignatureAttribute signature(@NotNull String signature) {
        return SignatureAttribute.of(ConstantPoolBuilder.of().utf8Entry(signature));
    }

    private static byte @NotNull [] compile(@NotNull Path dir) throws Exception {
        JavacFixtures.compile(dir, Map.of("Target", SOURCE));
        return Files.readAllBytes(JavacFixtures.classFile(dir, INNER));
    }

    @NotNull
    private static KekropPlainClass read(byte @NotNull [] bytes) {
        return (KekropPlainClass) new BytecodeMapper().read(bytes);
    }

    @NotNull
    private static KekropClassField field(@NotNull KekropPlainClass model, @NotNull String name) {
        return Objects.requireNonNull(model.getFieldByName(name));
    }

    @NotNull
    private static KekropPlainMethod method(@NotNull KekropPlainClass model, @NotNull String name) {
        for (KekropPlainMethod method : model.getDeclaredMethods()) {
            if (method.getName().equals(name)) {
                return method;
            }
        }
        throw new AssertionError("no method " + name);
    }

    @NotNull
    private static KekropPlainMethod returning(
            @NotNull KekropPlainMethod original, @NotNull KekropExpression expression) {
        return new KekropPlainMethodBuilder(original.getName(), original.getReturnType())
                .withOwnClass(original.getOwnClass())
                .withAccessLevel(AccessLevel.PUBLIC)
                .withStatement(new ReturnStatementBuilder().withExpression(expression).build())
                .build();
    }

    @NotNull
    private static KekropExpression thisField(@NotNull KekropClassField field) {
        return new FieldAccessorExpressionBuilder()
                .withTarget(new ThisExpressionBuilder().build())
                .withField(field)
                .build();
    }

    @NotNull
    private static KekropClassField field(@NotNull String name, @NotNull KekropType type) {
        return new KekropClassFieldBuilder(name, type).withAccessLevel(AccessLevel.PUBLIC).build();
    }
}
