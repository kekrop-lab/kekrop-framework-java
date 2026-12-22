package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.InvokeInstruction;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.interface_.KekropInterfaceBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.expression.super_.SuperExpressionBuilder;
import org.kekrop.model.ast.expression.this_.ThisExpressionBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocationBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Specification for generated calls whose opcode depends on who calls whom: private methods of a
 * nestmate, static methods owned by an interface, and private, static, constructor and super calls of
 * the generated class itself. Every written class is verified, loaded and run.
 */
class NestmateInvocationTest {

    private static final String OUTER = "com.example.Outer";
    private static final String TARGET = OUTER + "$Target";
    private static final String FACE = OUTER + "$Face";
    private static final String IMPL = OUTER + "$Impl";
    private static final String BASE = OUTER + "$Base";
    private static final String CALLER = OUTER + "$Caller";
    private static final String GENERATED = "com.example.Generated";
    private static final String GENERATED_IMPL = "com.example.GeneratedImpl";

    private static final String SOURCE =
            """
            public class Outer {
                public static class Target {
                    private Target() {}
                    private int secret() { return 7; }
                    private static int hidden() { return 11; }
                }
                public interface Face {
                    private int secret() { return 13; }
                    private static int hidden() { return 17; }
                    static int open() { return 19; }
                }
                public static class Impl implements Face {}
                public static class Base {
                    public int base() { return 23; }
                }
                public static class Caller {}
            }
            """;

    private final BytecodeMapper mapper = new BytecodeMapper();

    @TempDir Path root;

    private Path compiled;

    @BeforeEach
    void compileTheNest() throws IOException {
        compiled = root.resolve("compiled");
        JavacFixtures.compile(compiled, Map.of("Outer", SOURCE));
    }

    // === private instance methods of a nestmate ===

    // BYTECODE-CALLS-10
    @Test
    void privateInstanceMethodOfANestmateClass_isCalledThroughInvokevirtual() throws Exception {
        KekropPlainMethod secret = callee(plain(TARGET), "secret", AccessLevel.PRIVATE);
        KekropPlainMethod call = staticCall(CALLER, intType(), invoke(newOf(TARGET), secret));

        Run run = runInNestmate(call);

        assertThat(run.result()).isEqualTo(7);
        assertCall(run.bytes(), "call", "secret", Opcode.INVOKEVIRTUAL, false);
    }

    // BYTECODE-CALLS-10
    @Test
    void privateInstanceMethodOfANestmateInterface_isCalledThroughInvokeinterface()
            throws Exception {
        KekropPlainMethod secret = callee(face(FACE), "secret", AccessLevel.PRIVATE);
        KekropPlainMethod call = staticCall(CALLER, intType(), invoke(newOf(IMPL), secret));

        Run run = runInNestmate(call);

        assertThat(run.result()).isEqualTo(13);
        assertCall(run.bytes(), "call", "secret", Opcode.INVOKEINTERFACE, true);
    }

    // === static methods owned by an interface ===

    // BYTECODE-CALLS-10
    @Test
    void publicStaticMethodOfAnInterface_runsWhenCalledFromOutside() throws Exception {
        KekropPlainMethod open = staticCallee(face(FACE), "open", AccessLevel.PUBLIC);
        KekropPlainMethod call = staticCall(CALLER, intType(), invoke(null, open));

        Run run = runInNestmate(call);

        assertThat(run.result()).isEqualTo(19);
        assertCall(run.bytes(), "call", "open", Opcode.INVOKESTATIC, true);
    }

    // BYTECODE-CALLS-10
    @Test
    void privateStaticMethodOfANestmateInterface_runsWhenCalledFromOutside() throws Exception {
        KekropPlainMethod hidden = staticCallee(face(FACE), "hidden", AccessLevel.PRIVATE);
        KekropPlainMethod call = staticCall(CALLER, intType(), invoke(null, hidden));

        Run run = runInNestmate(call);

        assertThat(run.result()).isEqualTo(17);
        assertCall(run.bytes(), "call", "hidden", Opcode.INVOKESTATIC, true);
    }

    // BYTECODE-CALLS-10
    @Test
    void publicStaticMethodOfAnInterface_runsWhenCalledInsideTheInterface() throws Exception {
        assertStaticCallInsideTheGeneratedInterface(AccessLevel.PUBLIC);
    }

    // BYTECODE-CALLS-10
    @Test
    void privateStaticMethodOfAnInterface_runsWhenCalledInsideTheInterface() throws Exception {
        assertStaticCallInsideTheGeneratedInterface(AccessLevel.PRIVATE);
    }

    // === guards: calls that stay as they are ===

    // BYTECODE-CALLS-10
    @Test
    void privateInstanceMethodOfTheClassItself_staysInvokespecial() throws Exception {
        KekropPlainMethod own = callee(plain(GENERATED), "own", AccessLevel.PRIVATE);
        KekropPlainClass model =
                generatedClass()
                        .withMethod(
                                method(
                                        plain(GENERATED),
                                        "own",
                                        AccessLevel.PRIVATE,
                                        intType(),
                                        number(29)))
                        .withMethod(staticCall(GENERATED, intType(), invoke(newOf(GENERATED), own)))
                        .build();

        byte[] bytes = mapper.write(model);

        assertThat(callStatic(verified(bytes), GENERATED)).isEqualTo(29);
        assertCall(bytes, "call", "own", Opcode.INVOKESPECIAL, false);
    }

    // BYTECODE-CALLS-10
    @Test
    void privateInstanceMethodOfTheInterfaceItself_staysInvokespecial() throws Exception {
        KekropPlainMethod secret = callee(face(GENERATED), "secret", AccessLevel.PRIVATE);
        byte[] face =
                mapper.write(
                        new KekropInterfaceBuilder(GENERATED)
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withMethod(
                                        method(
                                                face(GENERATED),
                                                "secret",
                                                AccessLevel.PRIVATE,
                                                intType(),
                                                number(31)))
                                .withMethod(
                                        method(
                                                face(GENERATED),
                                                "call",
                                                AccessLevel.PUBLIC,
                                                intType(),
                                                invoke(
                                                        new ThisExpressionBuilder().build(),
                                                        secret)))
                                .build());
        byte[] impl =
                mapper.write(
                        new KekropPlainClassBuilder(GENERATED_IMPL)
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withInterface(complexType(GENERATED))
                                .withConstructor(constructor(GENERATED_IMPL, AccessLevel.PUBLIC))
                                .build());
        BytecodeAssertions.assertValid(face);
        BytecodeAssertions.assertValid(impl, Map.of("com/example/Generated", face));

        ClassLoader loader = new BytesLoader(Map.of(GENERATED, face, GENERATED_IMPL, impl));
        Object instance = loader.loadClass(GENERATED_IMPL).getConstructor().newInstance();
        Object result = loader.loadClass(GENERATED).getMethod("call").invoke(instance);

        assertThat(result).isEqualTo(31);
        assertCall(face, "call", "secret", Opcode.INVOKESPECIAL, true);
    }

    // BYTECODE-CALLS-10
    @Test
    void privateStaticMethodOfTheClassItself_staysInvokestaticWithoutTheInterfaceFlag()
            throws Exception {
        KekropPlainMethod own = staticCallee(plain(GENERATED), "own", AccessLevel.PRIVATE);
        KekropPlainClass model =
                generatedClass()
                        .withMethod(
                                staticMethod(
                                        plain(GENERATED),
                                        "own",
                                        AccessLevel.PRIVATE,
                                        intType(),
                                        number(37)))
                        .withMethod(staticCall(GENERATED, intType(), invoke(null, own)))
                        .build();

        byte[] bytes = mapper.write(model);

        assertThat(callStatic(verified(bytes), GENERATED)).isEqualTo(37);
        assertCall(bytes, "call", "own", Opcode.INVOKESTATIC, false);
    }

    // BYTECODE-CALLS-10
    @Test
    void privateStaticMethodOfANestmateClass_runs() throws Exception {
        KekropPlainMethod hidden = staticCallee(plain(TARGET), "hidden", AccessLevel.PRIVATE);
        KekropPlainMethod call = staticCall(CALLER, intType(), invoke(null, hidden));

        Run run = runInNestmate(call);

        assertThat(run.result()).isEqualTo(11);
        assertCall(run.bytes(), "call", "hidden", Opcode.INVOKESTATIC, false);
    }

    @Test
    void privateConstructorOfTheClassItself_runs() throws Exception {
        KekropPlainClass model =
                new KekropPlainClassBuilder(GENERATED)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(constructor(GENERATED, AccessLevel.PRIVATE))
                        .withMethod(staticCall(GENERATED, objectType(), newOf(GENERATED)))
                        .build();

        byte[] bytes = mapper.write(model);

        Object created = callStatic(verified(bytes), GENERATED);
        assertThat(created.getClass().getName()).isEqualTo(GENERATED);
    }

    @Test
    void privateConstructorOfANestmate_runs() throws Exception {
        KekropPlainMethod call = staticCall(CALLER, objectType(), newOf(TARGET));

        Run run = runInNestmate(call);

        assertThat(run.result().getClass().getName()).isEqualTo(TARGET);
    }

    @Test
    void superCall_staysInvokespecialAgainstTheSuperclass() throws Exception {
        KekropPlainMethod base = callee(plain(BASE), "base", AccessLevel.PUBLIC);
        KekropPlainClass model =
                generatedClass()
                        .withSuperClass(complexType(BASE))
                        .withMethod(
                                method(
                                        plain(GENERATED),
                                        "base",
                                        AccessLevel.PUBLIC,
                                        intType(),
                                        invoke(new SuperExpressionBuilder().build(), base)))
                        .build();

        byte[] bytes = mapper.write(model);

        BytecodeAssertions.assertValid(bytes, compiled);
        try (URLClassLoader parent = loader(compiled)) {
            Class<?> type = new BytesLoader(Map.of(GENERATED, bytes), parent).loadClass(GENERATED);
            Object instance = type.getConstructor().newInstance();
            assertThat(type.getMethod("base").invoke(instance)).isEqualTo(23);
        }
        assertCall(bytes, "base", "base", Opcode.INVOKESPECIAL, false);
    }

    // === helpers ===

    private record Run(Object result, byte[] bytes) {}

    /** Adds {@code call} to the nestmate {@code Outer$Caller}, writes it back and runs it in the nest. */
    @NotNull
    private Run runInNestmate(@NotNull KekropPlainMethod call) throws Exception {
        Path file = JavacFixtures.classFile(compiled, CALLER);
        byte[] original = Files.readAllBytes(file);
        KekropPlainClass model =
                new KekropPlainClassBuilder((KekropPlainClass) mapper.read(original))
                        .withMethod(call)
                        .build();

        byte[] bytes = mapper.write(model, WriteOptions.ofOriginalBytes(original));

        BytecodeAssertions.assertValid(bytes, compiled);
        Files.write(file, bytes);
        try (URLClassLoader loader = loader(compiled)) {
            return new Run(callStatic(loader, CALLER), bytes);
        }
    }

    private void assertStaticCallInsideTheGeneratedInterface(@NotNull AccessLevel calleeAccess)
            throws Exception {
        KekropPlainMethod own = staticCallee(face(GENERATED), "own", calleeAccess);

        byte[] bytes =
                mapper.write(
                        new KekropInterfaceBuilder(GENERATED)
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withMethod(
                                        staticMethod(
                                                face(GENERATED),
                                                "own",
                                                calleeAccess,
                                                intType(),
                                                number(41)))
                                .withMethod(
                                        staticMethod(
                                                face(GENERATED),
                                                "call",
                                                AccessLevel.PUBLIC,
                                                intType(),
                                                invoke(null, own)))
                                .build());

        assertThat(callStatic(verified(bytes), GENERATED)).isEqualTo(41);
        assertCall(bytes, "call", "own", Opcode.INVOKESTATIC, true);
    }

    private static void assertCall(
            byte[] bytes, String caller, String callee, Opcode opcode, boolean interfaceFlag) {
        List<InvokeInstruction> calls =
                ClassFile.of().parse(bytes).methods().stream()
                        .filter(m -> caller.equals(m.methodName().stringValue()))
                        .flatMap(m -> m.code().stream())
                        .flatMap(code -> code.elementList().stream())
                        .filter(InvokeInstruction.class::isInstance)
                        .map(InvokeInstruction.class::cast)
                        .filter(c -> callee.equals(c.name().stringValue()))
                        .toList();

        assertThat(calls).hasSize(1);
        assertThat(calls.getFirst().opcode()).isEqualTo(opcode);
        assertThat(calls.getFirst().isInterface()).isEqualTo(interfaceFlag);
    }

    private static Object callStatic(ClassLoader loader, String name) throws Exception {
        return loader.loadClass(name).getMethod("call").invoke(null);
    }

    /** Verifies the generated class {@code Generated} and returns a loader that defines it. */
    private static ClassLoader verified(byte[] bytes) {
        BytecodeAssertions.assertValid(bytes);
        return new BytesLoader(Map.of(GENERATED, bytes));
    }

    private static URLClassLoader loader(Path dir) throws IOException {
        return new URLClassLoader(
                new URL[] {dir.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }

    private static KekropPlainClassBuilder generatedClass() {
        return new KekropPlainClassBuilder(GENERATED)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withConstructor(constructor(GENERATED, AccessLevel.PUBLIC));
    }

    private static KekropConstructor constructor(String owner, AccessLevel access) {
        return new KekropConstructorBuilder()
                .withOwnClass(plain(owner))
                .withAccessLevel(access)
                .withStatement(new SuperConstructorInvocationBuilder().build())
                .build();
    }

    private static KekropClass<?> plain(String qName) {
        return new KekropPlainClassBuilder(qName).build();
    }

    private static KekropClass<?> face(String qName) {
        return new KekropInterfaceBuilder(qName).withAccessLevel(AccessLevel.PUBLIC).build();
    }

    /** A modelled {@code int} instance callee: only its header counts. */
    private static KekropPlainMethod callee(KekropClass<?> owner, String name, AccessLevel access) {
        return new KekropPlainMethodBuilder(name, returnOf(intType()))
                .withOwnClass(owner)
                .withAccessLevel(access)
                .build();
    }

    /** A modelled {@code static int} callee: only its header counts. */
    private static KekropPlainMethod staticCallee(
            KekropClass<?> owner, String name, AccessLevel access) {
        return new KekropPlainMethodBuilder(name, returnOf(intType()))
                .withOwnClass(owner)
                .withAccessLevel(access)
                .withModifier(KekropModifier.STATIC)
                .build();
    }

    /** An instance method returning {@code value}. */
    private static KekropPlainMethod method(
            KekropClass<?> owner,
            String name,
            AccessLevel access,
            KekropType type,
            KekropExpression value) {
        return new KekropPlainMethodBuilder(name, returnOf(type))
                .withOwnClass(owner)
                .withAccessLevel(access)
                .withStatement(new ReturnStatementBuilder().withExpression(value).build())
                .build();
    }

    /** A static method returning {@code value}. */
    private static KekropPlainMethod staticMethod(
            KekropClass<?> owner,
            String name,
            AccessLevel access,
            KekropType type,
            KekropExpression value) {
        return new KekropPlainMethodBuilder(name, returnOf(type))
                .withOwnClass(owner)
                .withAccessLevel(access)
                .withModifier(KekropModifier.STATIC)
                .withStatement(new ReturnStatementBuilder().withExpression(value).build())
                .build();
    }

    /** {@code public static <type> call()} of the plain class {@code owner}. */
    private static KekropPlainMethod staticCall(
            String owner, KekropType type, KekropExpression value) {
        return staticMethod(plain(owner), "call", AccessLevel.PUBLIC, type, value);
    }

    private static KekropExpression invoke(
            @Nullable KekropExpression target, KekropPlainMethod method) {
        MethodInvocationExpressionBuilder builder =
                new MethodInvocationExpressionBuilder().withMethod(method);
        if (target != null) {
            builder.withTarget(target);
        }
        return builder.build();
    }

    private static KekropExpression newOf(String qName) {
        return new NewExpressionBuilder().withType(complexType(qName)).build();
    }

    private static KekropExpression number(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropReturnType returnOf(KekropType type) {
        return new KekropReturnTypeBuilder(type).build();
    }

    private static KekropComplexType complexType(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropType objectType() {
        return complexType("java.lang.Object");
    }

    private static KekropType intType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
    }

    private static final class BytesLoader extends ClassLoader {

        private final Map<String, byte[]> classes;

        BytesLoader(Map<String, byte[]> classes) {
            this(classes, ClassLoader.getPlatformClassLoader());
        }

        BytesLoader(Map<String, byte[]> classes, ClassLoader parent) {
            super(parent);
            this.classes = classes;
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            byte[] bytes = classes.get(name);
            if (bytes == null) {
                throw new ClassNotFoundException(name);
            }
            return defineClass(name, bytes, 0, bytes.length);
        }
    }
}
