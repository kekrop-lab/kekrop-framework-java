package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.write.ConstructorResolver;
import org.kekrop.engine.ctor.MapConsumer;
import org.kekrop.engine.ext.ExternalCalleeInterface;
import org.kekrop.model.ast.expression.new_.NewExpression;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

/**
 * {@link ClasspathConstructorResolver}: the classpath-backed {@link ConstructorResolver}
 * implementation that {@code kekrop-engine} supplies to the write-side SPI seam
 * (BYTECODE-CREATION-5), mirroring {@link ClasspathExternalCallResolver}'s own mechanics
 * (the failure mode this mirrors is a second, subtly different resolution
 * path).
 * <p>
 * The live, engine-driven counterpart of this unit test is
 * {@link KekropEngineConstructorCheckWriteBackTest} — the emit-time check defaults to
 * {@link ConstructorResolver#PERMISSIVE} (inert) unless a real resolver is threaded through
 * {@code write(...)}, so a unit test of this class alone proves nothing about a real build; that other
 * test proves the wiring.
 */
@DisplayName(
        "ClasspathConstructorResolver checks a `new` expression's descriptor off the build classpath")
class ClasspathConstructorResolverTest {

    private static final String MAP_CONSUMER = MapConsumer.class.getName();
    private static final String MAP_CONSUMER_INTERNAL = MAP_CONSUMER.replace('.', '/');

    // Pins ENGINE-CONSTRUCTOR-2.
    @Test
    @DisplayName("a descriptor matching the target's real constructor resolves true")
    void exactMatchResolvesTrue() {
        ClasspathConstructorResolver resolver = resolverOn(getClass().getClassLoader());

        boolean exists =
                resolver.exists(
                        newExpression(MAP_CONSUMER), MAP_CONSUMER_INTERNAL, "(Ljava/util/Map;)V");

        assertThat(exists).isTrue();
    }

    // Pins ENGINE-CONSTRUCTOR-2.
    @Test
    @DisplayName("a synthesised descriptor the target does not declare resolves false")
    void mismatchedDescriptorResolvesFalse() {
        ClasspathConstructorResolver resolver = resolverOn(getClass().getClassLoader());

        boolean exists =
                resolver.exists(
                        newExpression(MAP_CONSUMER),
                        MAP_CONSUMER_INTERNAL,
                        "(Ljava/util/HashMap;)V");

        assertThat(exists).isFalse();
    }

    // Pins ENGINE-CONSTRUCTOR-3.
    @Test
    @DisplayName(
            "an owner absent from the classpath is skipped (resolves true), never a false build failure")
    void absentOwnerIsSkipped() {
        ClasspathConstructorResolver resolver = resolverOn(getClass().getClassLoader());
        String absentOwner = "org/kekrop/engine/ctor/NoSuchConsumer";

        boolean exists =
                resolver.exists(
                        newExpression("org.kekrop.engine.ctor.NoSuchConsumer"),
                        absentOwner,
                        "(Ljava/util/Map;)V");

        assertThat(exists)
                .as(
                        "a genuinely unresolvable owner (e.g. a freshly generated sibling not yet flushed to "
                                + "disk this run) must never fail the build")
                .isTrue();
    }

    // Pins ENGINE-CONSTRUCTOR-3.
    @Test
    @DisplayName(
            "a target reading as a non-plain class (e.g. an interface) is skipped — the read side has "
                    + "no constructor list to check against")
    void nonPlainOwnerIsSkipped() {
        ClasspathConstructorResolver resolver = resolverOn(getClass().getClassLoader());
        String owner = ExternalCalleeInterface.class.getName().replace('.', '/');

        boolean exists =
                resolver.exists(
                        newExpression(ExternalCalleeInterface.class.getName()), owner, "()V");

        assertThat(exists)
                .as(
                        "the model has no constructor list for a non-plain-class owner; this must skip, not reject")
                .isTrue();
    }

    // Pins ENGINE-CONSTRUCTOR-4.
    @Test
    @DisplayName("a malformed owner .class fails with a located EngineException naming the owner")
    void malformedOwnerClassFailsWithLocatedException() {
        String owner = "org/kekrop/engine/ctor/MalformedConsumer";
        ClassLoader malformed =
                new BytesResourceClassLoader(
                        getClass().getClassLoader(),
                        owner + ".class",
                        new byte[] {1, 2, 3, 4, 5, 6, 7, 8});
        ClasspathConstructorResolver resolver = resolverOn(malformed);

        assertThatThrownBy(() ->
                        resolver.exists(
                                newExpression("org.kekrop.engine.ctor.MalformedConsumer"),
                                owner,
                                "()V"))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(owner);
    }

    // Pins ENGINE-CONSTRUCTOR-7.
    @Test
    @DisplayName(
            "the resolver never classloads the constructed type — it only reads its .class resource")
    void neverClassloadsTheTargetType() {
        NoClassloadingClassLoader loader =
                new NoClassloadingClassLoader(getClass().getClassLoader());
        ClasspathConstructorResolver resolver = resolverOn(loader);

        boolean exists =
                resolver.exists(
                        newExpression(MAP_CONSUMER), MAP_CONSUMER_INTERNAL, "(Ljava/util/Map;)V");

        assertThat(exists).isTrue();
        assertThat(loader.classloadAttempts.get())
                .as("the resolver must not classload the constructed type")
                .isZero();
    }

    // Pins ENGINE-CONSTRUCTOR-8.
    @Test
    @DisplayName(
            "the per-run memo reads a given owner's .class at most once across repeated resolves")
    void memoizesOwnerReadsPerRun() {
        String resource = MAP_CONSUMER_INTERNAL + ".class";
        CountingResourceClassLoader loader =
                new CountingResourceClassLoader(getClass().getClassLoader(), resource);
        ClasspathConstructorResolver resolver = resolverOn(loader);

        resolver.exists(newExpression(MAP_CONSUMER), MAP_CONSUMER_INTERNAL, "(Ljava/util/Map;)V");
        resolver.exists(
                newExpression(MAP_CONSUMER), MAP_CONSUMER_INTERNAL, "(Ljava/util/HashMap;)V");

        assertThat(loader.reads.get())
                .as("the owner's .class must be read once and memoized for the rest of the run")
                .isEqualTo(1);
    }

    @Test
    @DisplayName("the resolver is a write-side ConstructorResolver (it fills the SPI seam)")
    void isAConstructorResolver() {
        assertThat(ConstructorResolver.class).isAssignableFrom(ClasspathConstructorResolver.class);
    }

    // --- node + type builders
    // ------------------------------------------------------------------------

    private static NewExpression newExpression(String qName) {
        return new NewExpressionBuilder().withType(complexType(qName)).build();
    }

    private static KekropComplexType complexType(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static ClasspathConstructorResolver resolverOn(ClassLoader classLoader) {
        return new ClasspathConstructorResolver(classLoader);
    }

    // --- fixture class loaders (real fakes, not mocks; mirror ClasspathExternalCallResolverTest)
    // ------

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

    private static final class NoClassloadingClassLoader extends ClassLoader {
        private final AtomicInteger classloadAttempts = new AtomicInteger();

        NoClassloadingClassLoader(ClassLoader parent) {
            super(parent);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) {
            classloadAttempts.incrementAndGet();
            throw new AssertionError("resolver must not classload the constructed type: " + name);
        }
    }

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
