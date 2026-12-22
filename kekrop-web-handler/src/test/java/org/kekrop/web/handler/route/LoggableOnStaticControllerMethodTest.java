package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.bytecode.WriteOptions;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.engine.ClasspathExternalCallResolver;
import org.kekrop.engine.Context;
import org.kekrop.engine.MethodTrigger;
import org.kekrop.logger.handler.LoggableHandler;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.KekropAnnotationBuilder;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.KekropClassBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpressionBuilder;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.operator.BinaryOperator;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Proves — rather than assumes — the escalated design decision WEB-HANDLER-ROUTETABLE-5 ("verify, do not
 * assume, that {@code @Loggable} still works on a {@code static} controller method"): {@code Context
 * #relocateBodyToHelper}'s own contract states the helper is created with the SAME signature and
 * modifiers, and {@code static} is not among its documented exclusions (constructors/static
 * initializers, non-plain class kinds, a generic signature) — so weaving a {@code static} method should
 * hold. Exercised against the REAL {@link LoggableHandler} (a {@code kekrop-logger-handler} test-only
 * dependency, added for exactly this one proof), never a re-implementation of its own logic, and proven
 * in real bytecode: built, verified with {@code BytecodeAssertions}, loaded through a fresh classloader,
 * and actually invoked — the same discipline this module's own generator tests already use.
 */
class LoggableOnStaticControllerMethodTest {

    // Pins WEB-HANDLER-DISPATCHER-12.
    @Test
    @DisplayName(
            "@Loggable weaves a static method exactly as it would an instance one: the wrapper and "
                    + "its relocated helper both stay static, and the woven call still returns the right value")
    void loggableWeavesAStaticMethodCorrectly(@TempDir Path dir) throws Exception {
        KekropType intType = new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
        KekropMethodParameter xParam = new KekropMethodParameterBuilder("x", intType).build();
        KekropExpression xRef =
                new MethodParameterReferenceExpressionBuilder().withMethodParameter(xParam).build();
        KekropExpression square =
                new BinaryOperationExpressionBuilder()
                        .withLeft(xRef)
                        .withOperator(BinaryOperator.MULTIPLY)
                        .withRight(xRef)
                        .build();
        KekropAnnotation loggable =
                new KekropAnnotationBuilder(complexType("org.kekrop.logger.Loggable")).build();

        // ownClass must be THIS class, not a throwaway placeholder: LoggableHandler reads it (e.g.
        // to
        // qualify the injected logger field it wraps around) — a mismatched ownClass would silently
        // point generated code at a class this test never writes.
        KekropPlainClassBuilder calculatorBuilder =
                new KekropPlainClassBuilder("com.example.Calculator")
                        .withAccessLevel(AccessLevel.PUBLIC);
        KekropPlainClass calculatorSnapshot = calculatorBuilder.build();
        KekropPlainMethod squareMethod =
                new KekropPlainMethodBuilder("square")
                        .withReturnType(intType)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(calculatorSnapshot)
                        .withAnnotation(loggable)
                        .withParameter(xParam)
                        .withStatement(new ReturnStatementBuilder().withExpression(square).build())
                        .build();
        KekropPlainClass calculator = calculatorBuilder.withMethod(squareMethod).build();

        WrappingContext ctx =
                new WrappingContext(calculator, List.of(new MethodTrigger(squareMethod, loggable)));
        new LoggableHandler().handle(ctx);
        KekropPlainClass woven = (KekropPlainClass) ctx.editClass().build();

        URLClassLoader probeLoader = freshLoader(dir);
        byte[] bytes =
                new BytecodeMapper()
                        .write(
                                woven,
                                WriteOptions.defaults()
                                        .withExternalCallResolver(
                                                new ClasspathExternalCallResolver(probeLoader)));
        probeLoader.close();
        Path target = dir.resolve("com/example/Calculator.class");
        Files.createDirectories(target.getParent());
        Files.write(target, bytes);
        try (URLClassLoader verifyLoader = freshLoader(dir)) {
            BytecodeAssertions.assertValid(bytes, verifyLoader);
        }

        try (URLClassLoader loader = freshLoader(dir)) {
            Class<?> loaded = Class.forName("com.example.Calculator", true, loader);
            Method wrapper = loaded.getDeclaredMethod("square", int.class);
            assertThat(Modifier.isStatic(wrapper.getModifiers()))
                    .as("the wrapper must stay static")
                    .isTrue();
            Object result = wrapper.invoke(null, 6);
            assertThat(result).isEqualTo(36);

            boolean anyHelperStillStatic = false;
            for (Method m : loaded.getDeclaredMethods()) {
                if (!m.getName().equals("square")
                        && m.getParameterCount() == 1
                        && m.getParameterTypes()[0] == int.class) {
                    anyHelperStillStatic = Modifier.isStatic(m.getModifiers());
                }
            }
            assertThat(anyHelperStillStatic)
                    .as("the relocated helper must stay static too")
                    .isTrue();
        }
    }

    @NotNull
    private static KekropComplexType complexType(@NotNull String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    @NotNull
    private static URLClassLoader freshLoader(@NotNull Path dir) throws Exception {
        List<URL> urls = new ArrayList<>();
        urls.add(dir.toUri().toURL());
        urls.add(codeSourceUrl(org.kekrop.logger.KekropLogger.class));
        return new URLClassLoader(urls.toArray(new URL[0]), ClassLoader.getPlatformClassLoader());
    }

    @NotNull
    private static URL codeSourceUrl(@NotNull Class<?> type) {
        return type.getProtectionDomain().getCodeSource().getLocation();
    }

    /**
     * A {@link Context} over a single plain class that implements {@link #relocateBodyToHelper} against
     * the REAL model — mirroring {@code kekrop-logger-handler}'s own {@code LoggableHandlerTest}
     * {@code WrappingContext} (a copy-constructor rename, never a decompiler trick): move the method
     * verbatim under a new name (parameters/modifiers/annotations/body carried over unchanged; only the
     * name is re-seeded), then refresh the read-side snapshot so {@code currentClass().getMethod(...)}
     * sees it.
     */
    private static final class WrappingContext implements Context {
        @NotNull private KekropClass<?> currentClass;
        @NotNull private final List<MethodTrigger> triggers;
        private KekropPlainClassBuilder builder;

        private WrappingContext(
                @NotNull KekropPlainClass currentClass, @NotNull List<MethodTrigger> triggers) {
            this.currentClass = currentClass;
            this.triggers = triggers;
        }

        @NotNull
        @Override
        public KekropClass<?> currentClass() {
            return currentClass;
        }

        @NotNull
        @Override
        public KekropClassBuilder<?, ?, ?> editClass() {
            if (builder == null) {
                builder = (KekropPlainClassBuilder) currentClass.createBuilder();
            }
            return builder;
        }

        @NotNull
        @Override
        public KekropClass<?> neighbor(@NotNull String qName) {
            throw new UnsupportedOperationException("resolves no neighbors");
        }

        @NotNull
        @Override
        public KekropClassBuilder<?, ?, ?> editNeighbor(@NotNull String qName) {
            throw new UnsupportedOperationException("resolves no neighbors");
        }

        @NotNull
        @Override
        public KekropPlainClassBuilder createClass(@NotNull String qName) {
            throw new UnsupportedOperationException("creates no classes");
        }

        @NotNull
        @Override
        public List<MethodTrigger> triggeringMethods() {
            return triggers;
        }

        @Override
        public void relocateBodyToHelper(
                @NotNull KekropPlainMethod method, @NotNull String helperName) {
            KekropPlainMethod helper =
                    new KekropPlainMethodBuilder(method)
                            .withName(helperName)
                            .withReturnType(method.getReturnType())
                            .build();
            KekropPlainClassBuilder plainBuilder = (KekropPlainClassBuilder) editClass();
            plainBuilder.withoutMethod(method);
            plainBuilder.withMethod(helper);
            currentClass = plainBuilder.build();
        }
    }
}
