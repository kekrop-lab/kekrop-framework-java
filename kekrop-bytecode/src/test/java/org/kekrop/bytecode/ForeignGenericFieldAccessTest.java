package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.bytecode.write.ExternalCallResolver;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.expression.super_.SuperExpressionBuilder;
import org.kekrop.model.ast.expression.this_.ThisExpressionBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocationBuilder;
import org.kekrop.model.ast.statement.variable.assignment.VariableAssignmentStatementBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.variable.KekropTypeVariableBuilder;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;
import org.kekrop.model.ast.typeparam.KekropTypeParameterBuilder;

/**
 * Task #1080: a generated class {@code Gen<T extends Number>} reads and writes a field typed {@code T} that
 * another class declares, where that class's {@code T} has another bound.
 */
class ForeignGenericFieldAccessTest {

    private static final String GEN = "com.example.Gen";

    // Pins BYTECODE-ACCESS-1.
    @Test
    @DisplayName("a field of another class is erased by the bound its variable carries")
    void foreignFieldTakesItsOwnBound(@TempDir Path dir) throws Exception {
        compile(
                dir,
                "Other",
                "public class Other<T extends CharSequence> { public T value; "
                        + "public Other() { value = (T) \"own\"; } }");
        KekropClassField value = field("value", variable(parameter("CharSequence")));

        Object result = run(dir, value, "java.lang.CharSequence", null);

        assertThat(result).isEqualTo("own");
    }

    // Pins BYTECODE-ACCESS-1.
    @Test
    @DisplayName("a field of another class is not erased by a bound of the generated class")
    void foreignUnboundedFieldErasesToObject(@TempDir Path dir) throws Exception {
        compileUnbounded(dir);
        KekropClassField value = field("value", variable(parameter(null)));

        Object result = run(dir, value, "java.lang.Object", null);

        assertThat(result).isEqualTo("own");
    }

    // Pins BYTECODE-ACCESS-1.
    @Test
    @DisplayName(
            "a field of another class is not taken for a same-named field of the generated one")
    void foreignFieldIsNotConfusedWithADeclaredOne(@TempDir Path dir) throws Exception {
        compileUnbounded(dir);
        KekropClassField value = field("value", variable(parameter(null)));
        KekropClassField declared = field("value", variable(parameter(null)));

        Object result = run(dir, value, "java.lang.Object", declared);

        assertThat(result).isEqualTo("own");
    }

    // Pins BYTECODE-ACCESS-1.
    @Test
    @DisplayName("an inherited field reached through this is not erased by T of the class")
    void inheritedFieldThroughThisErasesToObject(@TempDir Path dir) throws Exception {
        assertInheritedFieldIsRead(dir, new ThisExpressionBuilder().build());
    }

    // Pins BYTECODE-ACCESS-1.
    @Test
    @DisplayName("an inherited field reached through super is not erased by T of the class")
    void inheritedFieldThroughSuperErasesToObject(@TempDir Path dir) throws Exception {
        assertInheritedFieldIsRead(dir, new SuperExpressionBuilder().build());
    }

    // Pins BYTECODE-ACCESS-1.
    @Test
    @DisplayName("a field the generated class declares is erased by the class's own bound")
    void declaredFieldTakesTheClassBound(@TempDir Path dir) throws Exception {
        KekropClassField own = field("own", variable(parameter(null)));
        KekropExpression self = new ThisExpressionBuilder().build();

        Object result =
                invoke(
                        dir,
                        generated()
                                .withField(own)
                                .withMethod(copyAndReturn("java.lang.Number", self, own).build())
                                .build());

        assertThat(result).isNull();
    }

    // Pins BYTECODE-CALLS-1.
    @Test
    @DisplayName(
            "a modelled call of another class's method is not erased by a bound of the generated class")
    void foreignModelledCallErasesToObject(@TempDir Path dir) throws Exception {
        compileGetter(dir);
        KekropPlainMethod get =
                new KekropPlainMethodBuilder(
                                "get",
                                new KekropReturnTypeBuilder(variable(parameter(null))).build())
                        .withOwnClass(
                                new KekropPlainClassBuilder()
                                        .withQName("com.example.Other")
                                        .build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build();

        Object result =
                call(
                        dir,
                        receiver ->
                                new MethodInvocationExpressionBuilder()
                                        .withTarget(receiver)
                                        .withMethod(get)
                                        .build());

        assertThat(result).isEqualTo("own");
    }

    // Pins BYTECODE-CALLS-1.
    @Test
    @DisplayName(
            "an external call of another class's method is not erased by a bound of the generated class")
    void foreignExternalCallErasesToObject(@TempDir Path dir) throws Exception {
        compileGetter(dir);
        ExternalMethodInvocationExpressionBuilder get =
                new ExternalMethodInvocationExpressionBuilder()
                        .withOwnerType(complex("com.example.Other"))
                        .withMethodName("get")
                        .withReturnType(
                                new KekropReturnTypeBuilder(variable(parameter(null))).build());

        Object result = call(dir, receiver -> get.withTarget(receiver).build());

        assertThat(result).isEqualTo("own");
    }

    private static void compileGetter(@NotNull Path dir) throws Exception {
        compile(dir, "Other", "public class Other<T> { public T get() { return (T) \"own\"; } }");
    }

    /** {@code Other o = new Other(); return o.get();} in {@code Gen<T extends Number>}. */
    @Nullable
    private static Object call(
            @NotNull Path dir, @NotNull Function<KekropExpression, KekropExpression> invocation)
            throws Exception {
        KekropComplexType other = complex("com.example.Other");
        KekropLocalVariable o = new KekropLocalVariableBuilder("o", other).build();
        KekropPlainMethod run =
                method("java.lang.Object")
                        .withStatement(
                                new VariableDefinitionStatementBuilder()
                                        .withLocalVariable(o)
                                        .withInitializer(
                                                new NewExpressionBuilder().withType(other).build())
                                        .build())
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                invocation.apply(
                                                        new LocalVariableReferenceExpressionBuilder()
                                                                .withLocalVariable(o)
                                                                .build()))
                                        .build())
                        .build();
        byte[] bytes =
                new BytecodeMapper()
                        .write(
                                generated().withMethod(run).build(),
                                WriteOptions.defaults()
                                        .withExternalCallResolver(external ->
                                                ExternalCallResolver.ExternalCallKind.VIRTUAL));
        return load(dir, bytes);
    }

    private static void assertInheritedFieldIsRead(
            @NotNull Path dir, @NotNull KekropExpression target) throws Exception {
        compile(
                dir,
                "Base",
                "public class Base<T> { public T inherited; "
                        + "public Base() { inherited = (T) \"base\"; } }");
        KekropClassField inherited = field("inherited", variable(parameter(null)));

        Object result =
                invoke(
                        dir,
                        generated()
                                .withSuperClass(complex("com.example.Base"))
                                .withMethod(
                                        copyAndReturn("java.lang.Object", target, inherited)
                                                .build())
                                .build());

        assertThat(result).isEqualTo("base");
    }

    /** {@code Other o = new Other(); o.value = o.value; return o.value;} in {@code Gen<T>}. */
    @Nullable
    private static Object run(
            @NotNull Path dir,
            @NotNull KekropClassField value,
            @NotNull String returnType,
            @Nullable KekropClassField declared)
            throws Exception {
        KekropComplexType other = complex("com.example.Other");
        KekropLocalVariable o = new KekropLocalVariableBuilder("o", other).build();
        KekropExpression receiver =
                new LocalVariableReferenceExpressionBuilder().withLocalVariable(o).build();
        KekropPlainMethod run =
                method(returnType)
                        .withStatement(
                                new VariableDefinitionStatementBuilder()
                                        .withLocalVariable(o)
                                        .withInitializer(
                                                new NewExpressionBuilder().withType(other).build())
                                        .build())
                        .withStatement(
                                new VariableAssignmentStatementBuilder()
                                        .withTarget(access(receiver, value))
                                        .withValue(access(receiver, value))
                                        .build())
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(access(receiver, value))
                                        .build())
                        .build();
        KekropPlainClassBuilder builder = generated().withMethod(run);
        if (declared != null) {
            builder.withField(declared);
        }
        return invoke(dir, builder.build());
    }

    /** {@code target.field = target.field; return target.field;} */
    @NotNull
    private static KekropPlainMethodBuilder copyAndReturn(
            @NotNull String returnType,
            @NotNull KekropExpression target,
            @NotNull KekropClassField field) {
        return method(returnType)
                .withStatement(
                        new VariableAssignmentStatementBuilder()
                                .withTarget(access(target, field))
                                .withValue(access(target, field))
                                .build())
                .withStatement(
                        new ReturnStatementBuilder().withExpression(access(target, field)).build());
    }

    @NotNull
    private static KekropPlainClassBuilder generated() {
        return new KekropPlainClassBuilder()
                .withQName(GEN)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withTypeParameter(parameter("Number"))
                .withConstructor(
                        new KekropConstructorBuilder()
                                .withOwnClass(new KekropPlainClassBuilder().withQName(GEN).build())
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withStatement(new SuperConstructorInvocationBuilder().build())
                                .build());
    }

    @NotNull
    private static KekropPlainMethodBuilder method(@NotNull String returnType) {
        return new KekropPlainMethodBuilder(
                        "run", new KekropReturnTypeBuilder(complex(returnType)).build())
                .withOwnClass(new KekropPlainClassBuilder().withQName(GEN).build())
                .withAccessLevel(AccessLevel.PUBLIC);
    }

    @Nullable
    private static Object invoke(@NotNull Path dir, @NotNull KekropPlainClass model)
            throws Exception {
        return load(dir, new BytecodeMapper().write(model));
    }

    @Nullable
    private static Object load(@NotNull Path dir, byte @NotNull [] bytes) throws Exception {
        BytecodeAssertions.assertValid(bytes, dir);
        Path file = JavacFixtures.classFile(dir, GEN);
        Files.createDirectories(file.getParent());
        Files.write(file, bytes);
        try (URLClassLoader loader = new URLClassLoader(new URL[] {dir.toUri().toURL()})) {
            Class<?> type = loader.loadClass(GEN);
            return type.getMethod("run").invoke(type.getConstructor().newInstance());
        }
    }

    private static void compileUnbounded(@NotNull Path dir) throws Exception {
        compile(
                dir,
                "Other",
                "public class Other<T> { public T value; "
                        + "public Other() { value = (T) \"own\"; } }");
    }

    private static void compile(@NotNull Path dir, @NotNull String name, @NotNull String source)
            throws Exception {
        JavacFixtures.compile(dir, Map.of(name, source));
    }

    @NotNull
    private static KekropTypeParameter parameter(@Nullable String bound) {
        KekropTypeParameterBuilder builder = new KekropTypeParameterBuilder("T");
        if (bound != null) {
            builder.withBound(new KekropTypeArgumentBuilder(complex("java.lang." + bound)).build());
        }
        return builder.build();
    }

    @NotNull
    private static KekropType variable(@NotNull KekropTypeParameter parameter) {
        return new KekropTypeVariableBuilder().withParameter(parameter).build();
    }

    @NotNull
    private static KekropComplexType complex(@NotNull String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    @NotNull
    private static KekropClassField field(@NotNull String name, @NotNull KekropType type) {
        return new KekropClassFieldBuilder(name, type).withAccessLevel(AccessLevel.PUBLIC).build();
    }

    @NotNull
    private static KekropExpression access(
            @NotNull KekropExpression target, @NotNull KekropClassField field) {
        return new FieldAccessorExpressionBuilder().withTarget(target).withField(field).build();
    }
}
