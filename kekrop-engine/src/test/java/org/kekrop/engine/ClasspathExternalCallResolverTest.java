package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.kekrop.bytecode.write.ExternalCallResolver.ExternalCallKind.INTERFACE;
import static org.kekrop.bytecode.write.ExternalCallResolver.ExternalCallKind.STATIC;
import static org.kekrop.bytecode.write.ExternalCallResolver.ExternalCallKind.VIRTUAL;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.write.ExternalCallResolver;
import org.kekrop.engine.ext.ExternalCallee;
import org.kekrop.engine.ext.ExternalCalleeGeneric;
import org.kekrop.engine.ext.ExternalCalleeInterface;
import org.kekrop.engine.ext.ExternalCalleeInterfaceMembers;
import org.kekrop.engine.ext.ExternalCalleeSub;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpression;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpressionBuilder;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Specification for the classpath-backed {@link ExternalCallResolver}
 * implementation that {@code kekrop-engine} supplies to the write-side SPI seam.
 * <p>
 * <b>What it pins.</b> Given an {@link ExternalMethodInvocationExpression} naming a foreign owner type
 * and method, the resolver resolves the owner's {@code .class} through the run's class loader
 * ({@code classLoader.getResourceAsStream(internalName + ".class")} — the same no-classload pattern as
 * {@link UnhandledTriggerDiagnostic}), reads it, finds the method by name + the descriptor built
 * from the node's parameter / return types, walks up the superclass / superinterface chain to locate
 * it and read its access flags, and derives the {@link ExternalCallResolver.ExternalCallKind}:
 * <ul>
 *   <li>{@code static} method &rarr; {@code STATIC};</li>
 *   <li>owner is an interface (non-static) &rarr; {@code INTERFACE};</li>
 *   <li>otherwise &rarr; {@code VIRTUAL};</li>
 *   <li>{@code <init>} / {@code private} &rarr; fail-fast (out of scope).</li>
 * </ul>
 * A missing owner / missing method / malformed {@code .class} surfaces as a <b>located</b>
 * {@link EngineException} naming the offending owner (and, for a missing method, the method) — mirroring
 * the neighbor-loader wrap in {@link ClassWorld#loadNeighbor}. The resolver memoizes per run (per
 * instance) and <b>never classloads</b> a foreign type.
 * <p>
 * <b>Pinned public surface.</b> The behaviour above is the canonical contract; this test fixes the
 * minimal surface that implements it:
 * a {@code final class org.kekrop.engine.ClasspathExternalCallResolver implements
 * org.kekrop.bytecode.write.ExternalCallResolver}, constructed per run from the run's {@link ClassLoader}
 * ({@code new ClasspathExternalCallResolver(ClassLoader)}), so its method memo is per-run by
 * construction. {@code resolve(ExternalMethodInvocationExpression)} is the SPI method.
 * <p>
 * <b>Oracle</b> : a fixture classpath ({@code org.kekrop.engine.ext.*}) with known
 * static / virtual / interface methods &rarr; the expected kind; a located {@link EngineException} on a
 * missing method / owner / malformed class. The resolver generates no bytecode, so there is no
 * {@code BytecodeAssertions} gate here — its oracle is the resolved kind and the located failure.
 * <p>
 * The test is written against the public surface above.
 */
@DisplayName("ClasspathExternalCallResolver resolves the invoke kind off the build classpath")
class ClasspathExternalCallResolverTest {

    private static final String CALLEE = ExternalCallee.class.getName();
    private static final String GENERIC_CALLEE = ExternalCalleeGeneric.class.getName();

    // --- kind resolution: the happy-path oracle
    // ------------------------------------------------------

    // Pins ENGINE-EXTERNAL-2.
    @Test
    @DisplayName("a static method on a class owner resolves to STATIC")
    void staticMethodResolvesToStatic() {
        ClasspathExternalCallResolver resolver = resolverOn(getClass().getClassLoader());

        ExternalCallResolver.ExternalCallKind kind =
                resolver.resolve(call(CALLEE, "staticOp", intType()));

        assertThat(kind).isEqualTo(STATIC);
    }

    // Pins ENGINE-EXTERNAL-2.
    @Test
    @DisplayName("an instance method on a class owner resolves to VIRTUAL")
    void instanceMethodResolvesToVirtual() {
        ClasspathExternalCallResolver resolver = resolverOn(getClass().getClassLoader());

        ExternalCallResolver.ExternalCallKind kind =
                resolver.resolve(call(CALLEE, "virtualOp", intType()));

        assertThat(kind).isEqualTo(VIRTUAL);
    }

    // Pins ENGINE-EXTERNAL-2.
    @Test
    @DisplayName("a method whose owner type is an interface resolves to INTERFACE")
    void interfaceOwnerResolvesToInterface() {
        ClasspathExternalCallResolver resolver = resolverOn(getClass().getClassLoader());

        ExternalCallResolver.ExternalCallKind kind =
                resolver.resolve(
                        call(ExternalCalleeInterface.class.getName(), "interfaceOp", intType()));

        assertThat(kind).isEqualTo(INTERFACE);
    }

    // --- generic-method matching: the classfile's own descriptor ------------------------

    // Pins ENGINE-EXTERNAL-7.
    @Test
    @DisplayName("a generic method's own erased descriptor matches — no false \"method not found\"")
    void genericMethodResolvesToStatic() {
        ClasspathExternalCallResolver resolver = resolverOn(getClass().getClassLoader());

        // ExternalCalleeGeneric#genericOp is declared <E extends Enum<E>> E genericOp(Class<E>,
        // int) —
        // reading it through the kekrop-bytecode model overwrites the return type with the type
        // variable E
        // (BYTECODE-GENERICS-1). The call site here names the erased shape a real caller would use:
        // the target
        // descriptor built from these node types must equal the classfile's own erased descriptor
        // (Ljava/lang/Class;I)Ljava/lang/Enum; for the match to succeed.
        ExternalCallResolver.ExternalCallKind kind =
                resolver.resolve(
                        call(
                                GENERIC_CALLEE,
                                "genericOp",
                                returnType(complexType("java.lang.Enum")),
                                complexType("java.lang.Class"),
                                intType()));

        assertThat(kind).isEqualTo(STATIC);
    }

    // Pins ENGINE-EXTERNAL-4.
    @Test
    @DisplayName(
            "a genuinely absent method on a generic-bearing owner still reports absent, "
                    + "never a signature-unreadable false negative")
    void absentMethodOnGenericBearingOwnerStillReportsAbsent() {
        ClasspathExternalCallResolver resolver = resolverOn(getClass().getClassLoader());

        assertThatThrownBy(() ->
                        resolver.resolve(
                                call(
                                        GENERIC_CALLEE,
                                        "noSuchGenericOp",
                                        complexType("java.lang.Class"),
                                        intType())))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(GENERIC_CALLEE)
                .hasMessageContaining("noSuchGenericOp");
    }

    // --- interface static/default methods: newly reachable, not equally safe ------

    // Pins ENGINE-EXTERNAL-13.
    @Test
    @DisplayName(
            "a static method declared on an interface fails fast — the write side cannot emit it")
    void staticInterfaceMethodFailsFast() {
        ClasspathExternalCallResolver resolver = resolverOn(getClass().getClassLoader());
        String owner = ExternalCalleeInterfaceMembers.class.getName();

        // Previously ClassModelVisitor dropped every concrete interface member, so this method was
        // never even reachable — "not found" was accidentally true. DeclaredMethodProbe reports it,
        // so the
        // resolver must now say WHY it still refuses, not silently fall back to "not found" (which
        // would be
        // false: the method genuinely exists) and never resolve it to a kind kekrop-bytecode's
        // ExpressionEmitter
        // cannot lower correctly (STATIC is always emitted as invokestatic with itf=false).
        assertThatThrownBy(() -> resolver.resolve(call(owner, "staticInterfaceOp", intType())))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(owner)
                .hasMessageContaining("staticInterfaceOp")
                .hasMessageContaining("static")
                .hasMessageContaining("interface");
    }

    // Pins ENGINE-EXTERNAL-15.
    @Test
    @DisplayName(
            "a default (non-static) interface method resolves to INTERFACE — sound, unlike its "
                    + "static sibling")
    void defaultInterfaceMethodResolvesToInterface() {
        ClasspathExternalCallResolver resolver = resolverOn(getClass().getClassLoader());

        // A default method dispatches via invokeinterface exactly like an abstract one —
        // kekrop-bytecode's
        // ExpressionEmitter computes itf=true for INTERFACE kind regardless of whether the target
        // has a
        // body, so this newly-reachable match is sound and needs no bound.
        ExternalCallResolver.ExternalCallKind kind =
                resolver.resolve(
                        call(
                                ExternalCalleeInterfaceMembers.class.getName(),
                                "defaultOp",
                                intType()));

        assertThat(kind).isEqualTo(INTERFACE);
    }

    // --- walk-up: the method is declared in a supertype, not on the owner
    // ----------------------------

    // Pins ENGINE-EXTERNAL-3.
    @Test
    @DisplayName(
            "an inherited instance method (declared in the superclass) resolves to VIRTUAL via walk-up")
    void inheritedInstanceMethodResolvesToVirtual() {
        ClasspathExternalCallResolver resolver = resolverOn(getClass().getClassLoader());

        ExternalCallResolver.ExternalCallKind kind =
                resolver.resolve(
                        call(ExternalCalleeSub.class.getName(), "inheritedVirtualOp", intType()));

        assertThat(kind).isEqualTo(VIRTUAL);
    }

    // Pins ENGINE-EXTERNAL-3.
    @Test
    @DisplayName(
            "an inherited static method (declared in the superclass) resolves to STATIC via walk-up")
    void inheritedStaticMethodResolvesToStatic() {
        ClasspathExternalCallResolver resolver = resolverOn(getClass().getClassLoader());

        ExternalCallResolver.ExternalCallKind kind =
                resolver.resolve(
                        call(ExternalCalleeSub.class.getName(), "inheritedStaticOp", intType()));

        assertThat(kind).isEqualTo(STATIC);
    }

    // --- located failures: missing method / owner / malformed / out-of-scope
    // -------------------------

    // Pins ENGINE-EXTERNAL-4.
    @Test
    @DisplayName(
            "a method absent from the owner fails with a located EngineException naming owner and method")
    void missingMethodFailsWithLocatedException() {
        ClasspathExternalCallResolver resolver = resolverOn(getClass().getClassLoader());

        assertThatThrownBy(() -> resolver.resolve(call(CALLEE, "noSuchOp", intType())))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(CALLEE)
                .hasMessageContaining("noSuchOp");
    }

    // Pins ENGINE-EXTERNAL-4.
    @Test
    @DisplayName(
            "a name match with the wrong descriptor is not a match: located EngineException (descriptor-based lookup)")
    void wrongDescriptorIsNotAMatch() {
        ClasspathExternalCallResolver resolver = resolverOn(getClass().getClassLoader());

        // staticOp():I (no parameters) must NOT match the (I)I fixture: lookup is by name +
        // descriptor.
        assertThatThrownBy(() -> resolver.resolve(call(CALLEE, "staticOp")))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(CALLEE)
                .hasMessageContaining("staticOp");
    }

    // Pins ENGINE-EXTERNAL-5.
    @Test
    @DisplayName(
            "an owner type absent from the classpath fails with a located EngineException naming the owner")
    void missingOwnerFailsWithLocatedException() {
        ClasspathExternalCallResolver resolver = resolverOn(getClass().getClassLoader());
        String absentOwner = "org.kekrop.engine.ext.NoSuchExternalCallee";

        assertThatThrownBy(() -> resolver.resolve(call(absentOwner, "anyOp", intType())))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(absentOwner);
    }

    // Pins ENGINE-EXTERNAL-5.
    @Test
    @DisplayName("a malformed owner .class fails with a located EngineException naming the owner")
    void malformedOwnerClassFailsWithLocatedException() {
        String owner = "org.kekrop.engine.ext.MalformedCallee";
        String resource = owner.replace('.', '/') + ".class";
        ClassLoader malformed =
                new BytesResourceClassLoader(
                        getClass().getClassLoader(), resource, new byte[] {1, 2, 3, 4, 5, 6, 7, 8});
        ClasspathExternalCallResolver resolver = resolverOn(malformed);

        assertThatThrownBy(() -> resolver.resolve(call(owner, "anyOp", intType())))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(owner);
    }

    // Pins ENGINE-EXTERNAL-6.
    @Test
    @DisplayName("an external <init> invocation fails fast (unsupported by the resolver)")
    void constructorInvocationFailsFast() {
        ClasspathExternalCallResolver resolver = resolverOn(getClass().getClassLoader());

        assertThatThrownBy(() -> resolver.resolve(call(CALLEE, "<init>", voidReturn())))
                .isInstanceOf(EngineException.class);
    }

    // Pins ENGINE-EXTERNAL-6.
    @Test
    @DisplayName("an external private method fails fast (unsupported by the resolver)")
    void privateMethodFailsFast() {
        ClasspathExternalCallResolver resolver = resolverOn(getClass().getClassLoader());

        assertThatThrownBy(() -> resolver.resolve(call(CALLEE, "privateOp", intType())))
                .isInstanceOf(EngineException.class);
    }

    // Pins ENGINE-EXTERNAL-1 / ENGINE-EXTERNAL-6: the limit is stated in user terms, no internal
    // plan label.
    @Test
    @DisplayName(
            "the external <init> failure states the constructor limit without an internal plan label")
    void constructorFailureMessageHasNoPlanLabel() {
        ClasspathExternalCallResolver resolver = resolverOn(getClass().getClassLoader());

        assertThatThrownBy(() -> resolver.resolve(call(CALLEE, "<init>", voidReturn())))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining("constructor")
                .hasMessageNotContaining("8.3d");
    }

    // Pins ENGINE-EXTERNAL-6.
    @Test
    @DisplayName(
            "the external private method failure states the private-method limit without a plan label")
    void privateMethodFailureMessageHasNoPlanLabel() {
        ClasspathExternalCallResolver resolver = resolverOn(getClass().getClassLoader());

        assertThatThrownBy(() -> resolver.resolve(call(CALLEE, "privateOp", intType())))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining("private")
                .hasMessageNotContaining("8.3d");
    }

    // Pins ENGINE-EXTERNAL-13.
    @Test
    @DisplayName(
            "the static-interface-method failure states the interface limit without a plan label")
    void staticInterfaceMethodFailureMessageHasNoPlanLabel() {
        ClasspathExternalCallResolver resolver = resolverOn(getClass().getClassLoader());
        String owner = ExternalCalleeInterfaceMembers.class.getName();

        assertThatThrownBy(() -> resolver.resolve(call(owner, "staticInterfaceOp", intType())))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining("static")
                .hasMessageContaining("interface")
                .hasMessageNotContaining("8.3d");
    }

    // --- architectural invariants
    // --------------------------------------------------------------------

    @Test
    @DisplayName("the resolver is a write-side ExternalCallResolver (it fills the SPI seam)")
    void isAnExternalCallResolver() {
        assertThat(ExternalCallResolver.class)
                .isAssignableFrom(ClasspathExternalCallResolver.class);
    }

    // Pins ENGINE-EXTERNAL-18.
    @Test
    @DisplayName(
            "the resolver never classloads the foreign owner — it only reads its .class resource")
    void neverClassloadsTheForeignOwner() {
        // A loader that serves resources from the real test classpath but THROWS on any classload:
        // if the
        // resolver classloaded the owner it would trip the assertion; resolving purely via
        // getResourceAsStream
        // succeeds. This pins the no-classload architecture invariant (FRAMEWORK-MATCHING-2).
        NoClassloadingClassLoader loader =
                new NoClassloadingClassLoader(getClass().getClassLoader());
        ClasspathExternalCallResolver resolver = resolverOn(loader);

        ExternalCallResolver.ExternalCallKind kind =
                resolver.resolve(call(CALLEE, "staticOp", intType()));

        assertThat(kind).isEqualTo(STATIC);
        assertThat(loader.classloadAttempts.get())
                .as("the resolver must not classload the foreign owner")
                .isZero();
    }

    // Pins ENGINE-EXTERNAL-18.
    @Test
    @DisplayName(
            "the per-run memo reads a given owner's .class at most once across repeated resolves")
    void memoizesOwnerReadsPerRun() {
        String resource = CALLEE.replace('.', '/') + ".class";
        CountingResourceClassLoader loader =
                new CountingResourceClassLoader(getClass().getClassLoader(), resource);
        ClasspathExternalCallResolver resolver = resolverOn(loader);

        // Two resolves against the same owner (both methods declared directly on it, so no walk-up
        // reads).
        resolver.resolve(call(CALLEE, "staticOp", intType()));
        resolver.resolve(call(CALLEE, "virtualOp", intType()));

        assertThat(loader.reads.get())
                .as("the owner's .class must be read once and memoized for the rest of the run")
                .isEqualTo(1);
    }

    // --- node + type builders
    // ------------------------------------------------------------------------

    /**
     * Builds an {@link ExternalMethodInvocationExpression} naming {@code owner.methodName} with the given
     * parameter types and an {@code int} return; arguments are irrelevant to resolution and omitted.
     */
    private static ExternalMethodInvocationExpression call(
            String owner, String methodName, KekropType... parameterTypes) {
        return call(owner, methodName, returnType(intType()), parameterTypes);
    }

    private static ExternalMethodInvocationExpression call(
            String owner,
            String methodName,
            KekropReturnType returnType,
            KekropType... parameterTypes) {
        ExternalMethodInvocationExpressionBuilder builder =
                new ExternalMethodInvocationExpressionBuilder()
                        .withOwnerType(complexType(owner))
                        .withMethodName(methodName)
                        .withReturnType(returnType);
        for (KekropType parameterType : parameterTypes) {
            builder.withParameterType(parameterType);
        }
        return builder.build();
    }

    private static ClasspathExternalCallResolver resolverOn(ClassLoader classLoader) {
        return new ClasspathExternalCallResolver(classLoader);
    }

    private static KekropComplexType complexType(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropType intType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
    }

    private static KekropReturnType returnType(KekropType type) {
        return new KekropReturnTypeBuilder(type).build();
    }

    private static KekropReturnType voidReturn() {
        return returnType(new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.VOID).build());
    }

    // --- fixture class loaders (real fakes, not mocks)
    // -----------------------------------------------

    /**
     * Serves a single caller-supplied byte[] for one resource name (and delegates everything else),
     * modelling a malformed {@code .class} on the build classpath.
     */
    private static final class BytesResourceClassLoader extends ClassLoader {
        private final String resourceName;
        private final byte[] bytes;

        BytesResourceClassLoader(ClassLoader parent, String resourceName, byte[] bytes) {
            super(parent);
            this.resourceName = resourceName;
            this.bytes = bytes.clone();
        }

        @Override
        public InputStream getResourceAsStream(String name) {
            if (resourceName.equals(name)) {
                return new ByteArrayInputStream(bytes.clone());
            }
            return super.getResourceAsStream(name);
        }
    }

    /**
     * Delegates resource reads to its parent but refuses to classload anything: any {@code loadClass}
     * call records an attempt and throws. Used to prove the resolver resolves purely by reading the
     * {@code .class} resource, never by classloading the foreign owner.
     */
    private static final class NoClassloadingClassLoader extends ClassLoader {
        private final AtomicInteger classloadAttempts = new AtomicInteger();

        NoClassloadingClassLoader(ClassLoader parent) {
            super(parent);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) {
            classloadAttempts.incrementAndGet();
            throw new AssertionError("resolver must not classload the foreign owner: " + name);
        }
    }

    /**
     * Counts how many times one resource name is read via {@code getResourceAsStream}, so a test can
     * assert the resolver memoizes a given owner's {@code .class} and does not re-read it within a run.
     */
    private static final class CountingResourceClassLoader extends ClassLoader {
        private final String resourceName;
        private final AtomicInteger reads = new AtomicInteger();

        CountingResourceClassLoader(ClassLoader parent, String resourceName) {
            super(parent);
            this.resourceName = resourceName;
        }

        @Override
        public InputStream getResourceAsStream(String name) {
            if (resourceName.equals(name)) {
                reads.incrementAndGet();
            }
            return super.getResourceAsStream(name);
        }
    }
}
