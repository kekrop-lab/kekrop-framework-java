package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.kekrop.engine.Context;
import org.kekrop.engine.EngineException;
import org.kekrop.engine.Handler;
import org.kekrop.engine.MethodTrigger;
import org.kekrop.model.ast.annotation.KekropAnnotationBuilder;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.KekropClassBuilder;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.interface_.KekropInterfaceBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

/**
 * The wiring oracle for the four thin group-implementation handlers (WEB-HANDLER-GROUPWIRING-1). {@link
 * DispatcherGeneratorTest#sharedGroupInterfaceProducesExactlyOneImplementation} already proves the full
 * end-to-end shape (real bytecode, loaded and invoked, shared across two verbs and two controllers) for
 * {@link PathGroupImplementationHandler}; this class covers what that one does not — each of the four
 * owns the RIGHT group-marker annotation, each delegates to {@link
 * GroupImplementationGenerator#generate(Context)}, and a group-marker annotation on a class rather than
 * an interface is a build ERROR naming the offending class, never a silent no-op ({@code
 * @Target(ElementType.TYPE)} does not restrict placement to an interface, so this is genuine, if
 * unusual, misuse — see {@code GroupImplementationGenerator#generate(Context)}'s own javadoc).
 */
class GroupImplementationHandlersTest {

    // Pins WEB-HANDLER-GROUPWIRING-1.
    @Test
    void eachHandlerOwnsItsOwnGroupAnnotation() {
        assertThat(new PathGroupImplementationHandler().handles())
                .isEqualTo(org.kekrop.web.PathGroup.class);
        assertThat(new QueryGroupImplementationHandler().handles())
                .isEqualTo(org.kekrop.web.QueryGroup.class);
        assertThat(new HeaderGroupImplementationHandler().handles())
                .isEqualTo(org.kekrop.web.HeaderGroup.class);
        assertThat(new CookieGroupImplementationHandler().handles())
                .isEqualTo(org.kekrop.web.CookieGroup.class);
    }

    // Pins WEB-HANDLER-GROUPWIRING-1.
    @Test
    void pathGroupHandlerCreatesTheImplementationClass() {
        assertHandlerCreatesImplementation(
                new PathGroupImplementationHandler(), "org.kekrop.web.PathGroup");
    }

    // Pins WEB-HANDLER-GROUPWIRING-1.
    @Test
    void queryGroupHandlerCreatesTheImplementationClass() {
        assertHandlerCreatesImplementation(
                new QueryGroupImplementationHandler(), "org.kekrop.web.QueryGroup");
    }

    // Pins WEB-HANDLER-GROUPWIRING-1.
    @Test
    void headerGroupHandlerCreatesTheImplementationClass() {
        assertHandlerCreatesImplementation(
                new HeaderGroupImplementationHandler(), "org.kekrop.web.HeaderGroup");
    }

    // Pins WEB-HANDLER-GROUPWIRING-1.
    @Test
    void cookieGroupHandlerCreatesTheImplementationClass() {
        assertHandlerCreatesImplementation(
                new CookieGroupImplementationHandler(), "org.kekrop.web.CookieGroup");
    }

    private void assertHandlerCreatesImplementation(
            @NotNull Handler handler, @NotNull String markerQName) {
        KekropInterface iface =
                groupInterface(
                        "com.example." + handler.getClass().getSimpleName() + "Group",
                        markerQName,
                        plainMethod("value", stringType()));
        FakeContext ctx = new FakeContext(iface);

        handler.handle(ctx);

        String implQName = GroupImplementationGenerator.implementationQName(iface.getQName());
        assertThat(ctx.created).containsKey(implQName);
        KekropPlainClass built = ctx.created.get(implQName).build();
        boolean implementsGroupInterface = false;
        for (KekropComplexType type : built.getInterfaceList()) {
            if (type.getName().equals(iface.getQName())) {
                implementsGroupInterface = true;
                break;
            }
        }
        assertThat(implementsGroupInterface).as("must implement " + iface.getQName()).isTrue();
    }

    // Pins WEB-HANDLER-GROUPWIRING-5.
    @Test
    void classAnnotatedInsteadOfInterfaceIsBuildErrorNamingTheClass() {
        // @Target(ElementType.TYPE) does not restrict placement to an interface — this compiles
        // cleanly
        // against the real @PathGroup annotation, a misuse this generator must catch, never
        // silently skip.
        KekropPlainClass misannotated =
                new KekropPlainClassBuilder("com.example.NotReallyAGroup")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.PathGroup"))
                                        .build())
                        .build();
        FakeContext ctx = new FakeContext(misannotated);

        assertThatThrownBy(() -> new PathGroupImplementationHandler().handle(ctx))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.NotReallyAGroup")
                .hasMessageContaining("not an interface");
        assertThat(ctx.created).isEmpty();
    }

    // === fixtures & a minimal Context double
    // ===========================================================

    @NotNull
    private static KekropInterface groupInterface(
            @NotNull String qName,
            @NotNull String markerAnnotationQName,
            @NotNull KekropPlainMethod... methods) {
        KekropInterfaceBuilder builder =
                new KekropInterfaceBuilder(qName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType(markerAnnotationQName))
                                        .build());
        for (KekropPlainMethod method : methods) {
            builder.withMethod(method);
        }
        return builder.build();
    }

    @NotNull
    private static KekropPlainMethod plainMethod(
            @NotNull String name, @NotNull KekropType returnType) {
        return new KekropPlainMethodBuilder(name)
                .withReturnType(returnType)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.ABSTRACT)
                .withOwnClass(new KekropPlainClassBuilder("com.example.Owner").build())
                .build();
    }

    @NotNull
    private static KekropType stringType() {
        return complexType("java.lang.String");
    }

    @NotNull
    private static KekropComplexType complexType(@NotNull String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    /**
     * A minimal {@link Context} double: {@code current} is fixed at construction, {@link #createClass}
     * tracks every builder it hands out, and every other member the wiring never calls
     * throws — the identical shape {@code DispatcherGeneratorTest}'s own {@code FakeContext} uses,
     * kept separate here since this class needs neither its {@code universe}/neighbor resolution nor its
     * real-bytecode write/verify/load machinery.
     */
    private static final class FakeContext implements Context {

        @NotNull private final KekropClass<?> current;
        @NotNull final Map<String, KekropPlainClassBuilder> created = new HashMap<>();

        FakeContext(@NotNull KekropClass<?> current) {
            this.current = current;
        }

        @NotNull
        @Override
        public KekropClass<?> currentClass() {
            return current;
        }

        @NotNull
        @Override
        public KekropClassBuilder<?, ?, ?> editClass() {
            throw new UnsupportedOperationException("not needed by this wiring");
        }

        @NotNull
        @Override
        public KekropClass<?> neighbor(@NotNull String qName) {
            throw new EngineException("no such neighbor in this fixture: " + qName);
        }

        @NotNull
        @Override
        public KekropClassBuilder<?, ?, ?> editNeighbor(@NotNull String qName) {
            throw new UnsupportedOperationException("not needed by this wiring");
        }

        @NotNull
        @Override
        public KekropPlainClassBuilder createClass(@NotNull String qName) {
            KekropPlainClassBuilder builder = new KekropPlainClassBuilder(qName);
            created.put(qName, builder);
            return builder;
        }

        @NotNull
        @Override
        public List<MethodTrigger> triggeringMethods() {
            return List.of();
        }

        @Override
        public void relocateBodyToHelper(
                @NotNull KekropPlainMethod method, @NotNull String helperName) {
            throw new UnsupportedOperationException("not needed by this wiring");
        }
    }
}
