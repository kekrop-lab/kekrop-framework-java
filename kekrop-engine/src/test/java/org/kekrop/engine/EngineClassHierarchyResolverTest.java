package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.ClassHierarchyResolver.ClassHierarchyInfo;
import java.lang.constant.ClassDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

/**
 * {@link EngineClassHierarchyResolver}: the Class-File API hierarchy resolver the engine passes on every write
 * (ENGINE-HIERARCHY-1 .. 5). A {@link ClassHierarchyInfo} exposes no accessors, so an answer is compared with
 * the expected one by equality.
 */
@DisplayName(
        "EngineClassHierarchyResolver answers from the run's models, then the classpath, then the JDK")
class EngineClassHierarchyResolverTest {

    private static final String WRITTEN = "com.example.Written";

    /** Held by the outer class on purpose: reading it must not initialize {@link Probe}. */
    private static final AtomicBoolean PROBE_INITIALIZED = new AtomicBoolean();

    /** Classpath fixtures: a small real hierarchy compiled with this test class. */
    static class Base {}

    static class Child extends Base {}

    interface Marker {}

    /** Never touched by anything but the resolver: its static initializer must never run. */
    static class Probe extends Base {
        static {
            PROBE_INITIALIZED.set(true);
        }
    }

    // Pins ENGINE-HIERARCHY-1, ENGINE-HIERARCHY-2.
    @Test
    @DisplayName("a type known only to the run's ClassWorld resolves from its model")
    void classWorldOnlyType(@TempDir Path classesDir) {
        ClassWorld world = new ClassWorld(classesDir);
        world.createClass("com.example.OnlyInTheWorld")
                .withSuperClass(complexType(Base.class.getName()));
        CountingLoader loader = new CountingLoader(getClass().getClassLoader());

        ClassHierarchyInfo info =
                resolver(world, loader).getClassInfo(ClassDesc.of("com.example.OnlyInTheWorld"));

        assertThat(info).isEqualTo(ClassHierarchyInfo.ofClass(ClassDesc.of(Base.class.getName())));
        assertThat(loader.resourceReads)
                .as("the first source that knows the type answers; the classpath is not consulted")
                .isEmpty();
    }

    // Pins ENGINE-HIERARCHY-2.
    @Test
    @DisplayName(
            "a class re-parented in the run answers from its model, not from its bytes on disk")
    void reParentedTypeModelWins(@TempDir Path classesDir) throws IOException {
        copyCompiledClassInto(classesDir, Child.class);
        ClassWorld world = new ClassWorld(classesDir);
        ((KekropPlainClassBuilder) world.editNeighbor(Child.class.getName()))
                .withSuperClass(complexType("java.util.ArrayList"));

        ClassHierarchyInfo info =
                resolver(world, getClass().getClassLoader())
                        .getClassInfo(ClassDesc.of(Child.class.getName()));

        assertThat(info)
                .as("the .class on the classpath says Base; the run's model says ArrayList")
                .isEqualTo(ClassHierarchyInfo.ofClass(ClassDesc.of("java.util.ArrayList")))
                .isNotEqualTo(ClassHierarchyInfo.ofClass(ClassDesc.of(Base.class.getName())));
    }

    // Pins ENGINE-HIERARCHY-1, ENGINE-CLASSPATH-1.
    @Test
    @DisplayName(
            "a type only on the compile classpath is parsed from its bytes through the shared cache")
    void classpathOnlyType(@TempDir Path classesDir) {
        ClassWorld world = new ClassWorld(classesDir);

        ClassHierarchyInfo info =
                resolver(world, getClass().getClassLoader())
                        .getClassInfo(ClassDesc.of(Child.class.getName()));

        assertThat(info).isEqualTo(ClassHierarchyInfo.ofClass(ClassDesc.of(Base.class.getName())));
    }

    // Pins ENGINE-HIERARCHY-1.
    @Test
    @DisplayName("a JDK type resolves even when the run's loader serves nothing")
    void jdkType(@TempDir Path classesDir) {
        ClassWorld world = new ClassWorld(classesDir);

        ClassHierarchyInfo info =
                resolver(world, new EmptyLoader())
                        .getClassInfo(ClassDesc.of("java.util.ArrayList"));

        assertThat(info)
                .isEqualTo(ClassHierarchyInfo.ofClass(ClassDesc.of("java.util.AbstractList")));
    }

    // Pins ENGINE-HIERARCHY-1.
    @Test
    @DisplayName("an interface answers as an interface, from the classpath and from the JDK alike")
    void interfaceType(@TempDir Path classesDir) {
        ClassWorld world = new ClassWorld(classesDir);
        EngineClassHierarchyResolver resolver = resolver(world, getClass().getClassLoader());

        assertThat(resolver.getClassInfo(ClassDesc.of(Marker.class.getName())))
                .isEqualTo(ClassHierarchyInfo.ofInterface());
        assertThat(resolver.getClassInfo(ClassDesc.of("java.util.List")))
                .isEqualTo(ClassHierarchyInfo.ofInterface());
    }

    // Pins ENGINE-HIERARCHY-1.
    @Test
    @DisplayName("a created class with no superclass answers Object, the implicit superclass")
    void createdClassWithoutSuperclass(@TempDir Path classesDir) {
        ClassWorld world = new ClassWorld(classesDir);
        world.createClass("com.example.Contract");
        assertThat(
                        resolver(world, getClass().getClassLoader())
                                .getClassInfo(ClassDesc.of("com.example.Contract")))
                .isEqualTo(ClassHierarchyInfo.ofClass(ClassDesc.of("java.lang.Object")));
    }

    // Pins ENGINE-HIERARCHY-4.
    @Test
    @DisplayName(
            "an unknown type fails with a BytecodeException naming the type and the class being written")
    void unknownTypeFailsFast(@TempDir Path classesDir) {
        ClassWorld world = new ClassWorld(classesDir);
        EngineClassHierarchyResolver resolver = resolver(world, getClass().getClassLoader());

        assertThatThrownBy(() -> resolver.getClassInfo(ClassDesc.of("com.nowhere.Missing")))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining("com.nowhere.Missing")
                .hasMessageContaining(WRITTEN);
    }

    // Pins ENGINE-HIERARCHY-3, ENGINE-CLASSPATH-1.
    @Test
    @DisplayName("resolving a classpath type never classloads or initializes it")
    void neverClassloads(@TempDir Path classesDir) {
        ClassWorld world = new ClassWorld(classesDir);
        CountingLoader loader = new CountingLoader(getClass().getClassLoader());

        ClassHierarchyInfo info =
                resolver(world, loader).getClassInfo(ClassDesc.of(Probe.class.getName()));

        assertThat(info).isEqualTo(ClassHierarchyInfo.ofClass(ClassDesc.of(Base.class.getName())));
        assertThat(PROBE_INITIALIZED.get())
                .as("static initializer of the probe class ran")
                .isFalse();
        assertThat(loader.classloads).as("classes loaded through the run's loader").isEmpty();
        assertThat(loader.resourceReads)
                .containsExactly(Probe.class.getName().replace('.', '/') + ".class");
    }

    // Pins ENGINE-CLASSPATH-1, ENGINE-CLASSPATH-2.
    @Test
    @DisplayName(
            "the cache reads a class once for every reader, and does not remember an absent class as found")
    void sharedCacheReadsOnce(@TempDir Path classesDir) throws IOException {
        CountingLoader loader = new CountingLoader(getClass().getClassLoader());
        ClasspathBytesCache cache = new ClasspathBytesCache(loader);
        ClassWorld world = new ClassWorld(classesDir);
        String childInternal = Child.class.getName().replace('.', '/');

        new EngineClassHierarchyResolver(world, cache, WRITTEN)
                .getClassInfo(ClassDesc.of(Child.class.getName()));
        new EngineClassHierarchyResolver(world, cache, "com.example.Other")
                .getClassInfo(ClassDesc.of(Child.class.getName()));
        new ClasspathConstructorResolver(cache)
                .exists(newExpressionFor(Child.class), childInternal, "()V");
        assertThat(cache.read(childInternal)).isNotNull();

        assertThat(loader.resourceReads).containsExactly(childInternal + ".class");

        assertThat(cache.read("com/nowhere/Missing")).isNull();
        assertThat(cache.read("com/nowhere/Missing")).isNull();
        assertThat(loader.resourceReads).filteredOn(name -> name.contains("Missing")).hasSize(2);
    }

    // --- helpers
    // -------------------------------------------------------------------------------------

    private static EngineClassHierarchyResolver resolver(ClassWorld world, ClassLoader loader) {
        return new EngineClassHierarchyResolver(world, new ClasspathBytesCache(loader), WRITTEN);
    }

    private static KekropComplexType complexType(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static org.kekrop.model.ast.expression.new_.NewExpression newExpressionFor(
            Class<?> type) {
        return new org.kekrop.model.ast.expression.new_.NewExpressionBuilder()
                .withType(complexType(type.getName()))
                .build();
    }

    private void copyCompiledClassInto(Path classesDir, Class<?> type) throws IOException {
        String resource = type.getName().replace('.', '/') + ".class";
        Path target = classesDir.resolve(resource);
        Files.createDirectories(target.getParent());
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            Files.copy(in, target);
        }
    }

    /** Records every resource read and every class load attempt that reaches the run's loader. */
    private static final class CountingLoader extends ClassLoader {
        private final List<String> resourceReads = new ArrayList<>();
        private final List<String> classloads = new ArrayList<>();

        CountingLoader(ClassLoader parent) {
            super(parent);
        }

        @Override
        public InputStream getResourceAsStream(String name) {
            resourceReads.add(name);
            return super.getResourceAsStream(name);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            classloads.add(name);
            return super.loadClass(name, resolve);
        }
    }

    /** A loader that serves no resource at all, like a deliberately isolated one. */
    private static final class EmptyLoader extends ClassLoader {
        EmptyLoader() {
            super(null);
        }

        @Override
        public InputStream getResourceAsStream(String name) {
            return null;
        }
    }
}
