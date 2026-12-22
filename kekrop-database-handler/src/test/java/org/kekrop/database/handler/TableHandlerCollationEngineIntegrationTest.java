package org.kekrop.database.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.attribute.RuntimeInvisibleAnnotationsAttribute;
import java.lang.constant.ClassDesc;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.database.Attribute;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.handler.fixture.CollationOnIntegerEntity;
import org.kekrop.database.handler.fixture.CollationOnTextColumnsEntity;

// Pins DATABASE-HANDLER-VALIDATION-23, DATABASE-COLLATION-1, DATABASE-ANNOTATION-5.
/**
 * The end-to-end oracle for a declared collation at build time: a collation on an {@code INT}
 * attribute fails the build with a message naming the entity, the field and the logical type, and a
 * collation on a {@code STRING} and on a {@code TEXT} attribute builds and is baked into the metadata.
 *
 * <p>Test-first staging: {@code @Attribute.collation()} does not exist yet, so the compiled fixtures carry
 * none; each test adds the {@code collation} member to every {@code @Attribute} of the fixture's {@code
 * .class} bytes (see {@link #declareCollation}) before the real {@link org.kekrop.engine.KekropEngine}
 * runs. Both tests are red while the handler neither validates nor bakes the member, and need no change
 * once the member exists.
 */
@DisplayName("A declared column collation at build time")
class TableHandlerCollationEngineIntegrationTest {

    private static final String COLLATION = "ru-x-icu";

    // Pins DATABASE-HANDLER-VALIDATION-23, DATABASE-COLLATION-1.
    @Test
    @DisplayName(
            "a collation on an INT attribute fails the build, addressed by class, field, the "
                    + "collation member and the INT type")
    void collationOnAnIntegerAttributeFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, CollationOnIntegerEntity.class);
        declareCollation(classesDir, CollationOnIntegerEntity.class, COLLATION);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(CollationOnIntegerEntity.class.getName())
                .hasMessageContaining("1 violation(s)")
                .hasMessageContaining("field 'quantity'")
                .hasMessageContaining("collation")
                .hasMessageContaining("INT");
    }

    // Pins DATABASE-COLLATION-1, DATABASE-ANNOTATION-5.
    @Test
    @DisplayName(
            "a collation on a STRING and on a TEXT attribute builds and is baked into the metadata")
    void collationOnStringAndTextAttributesBuildsAndIsBaked(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, CollationOnTextColumnsEntity.class);
        declareCollation(classesDir, CollationOnTextColumnsEntity.class, COLLATION);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, CollationOnTextColumnsEntity.class);

        List<Object> attributes = attributes(classesDir, CollationOnTextColumnsEntity.class);
        assertThat(reflect(attributeNamed(attributes, "title"), "collation")).isEqualTo(COLLATION);
        assertThat(reflect(attributeNamed(attributes, "body"), "collation")).isEqualTo(COLLATION);
    }

    /**
     * Adds the {@code collation} member to every {@code @Attribute} annotation of the fixture's compiled
     * {@code .class}, standing in for a source-level {@code @Attribute(collation = ...)} the annotation
     * cannot yet carry.
     */
    private static void declareCollation(
            @NotNull Path classesDir, @NotNull Class<?> type, @NotNull String collation)
            throws Exception {
        Path file = classesDir.resolve(type.getName().replace('.', '/') + ".class");
        ClassDesc attribute = ClassDesc.of(Attribute.class.getName());
        ClassFile classFile = ClassFile.of();
        byte[] patched =
                classFile.transformClass(
                        classFile.parse(Files.readAllBytes(file)),
                        ClassTransform.transformingFields((builder, element) -> {
                            if (element
                                    instanceof RuntimeInvisibleAnnotationsAttribute annotations) {
                                List<Annotation> rewritten = new ArrayList<>();
                                for (Annotation annotation : annotations.annotations()) {
                                    if (annotation.classSymbol().equals(attribute)) {
                                        List<AnnotationElement> elements =
                                                new ArrayList<>(annotation.elements());
                                        elements.add(
                                                AnnotationElement.ofString("collation", collation));
                                        rewritten.add(
                                                Annotation.of(annotation.classSymbol(), elements));
                                    } else {
                                        rewritten.add(annotation);
                                    }
                                }
                                builder.with(RuntimeInvisibleAnnotationsAttribute.of(rewritten));
                            } else {
                                builder.with(element);
                            }
                        }));
        Files.write(file, patched);
    }

    @NotNull
    private List<Object> attributes(@NotNull Path classesDir, @NotNull Class<?> entityType)
            throws Exception {
        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(entityType.getName(), true, loader);
            Class<?> registrarClass =
                    Class.forName(
                            entityType.getPackageName()
                                    + "."
                                    + entityType.getSimpleName()
                                    + "KekropRegistrar",
                            true,
                            loader);
            Class<?> entityRegistryClass =
                    Class.forName(EntityRegistry.class.getName(), true, loader);

            Object registrar = registrarClass.getDeclaredConstructor().newInstance();
            registrarClass.getMethod("registerAll").invoke(registrar);
            Object tableMeta =
                    entityRegistryClass.getMethod("metaOf", Class.class).invoke(null, entityClass);

            @SuppressWarnings("unchecked")
            List<Object> elements =
                    (List<Object>) Objects.requireNonNull(reflect(tableMeta, "attributes"));
            return elements;
        }
    }

    @NotNull
    private static Object attributeNamed(@NotNull List<Object> attributes, @NotNull String name) {
        return attributes.stream()
                .filter(attribute -> name.equals(reflect(attribute, "name")))
                .findFirst()
                .orElseThrow(() ->
                        new AssertionError(
                                "no baked attribute named '" + name + "' in " + attributes));
    }

    @NotNull
    private static Object reflect(@NotNull Object target, @NotNull String accessor) {
        try {
            return Objects.requireNonNull(target.getClass().getMethod(accessor).invoke(target));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(
                    "cannot read '" + accessor + "' of " + target.getClass().getName(), e);
        }
    }

    @NotNull
    private static URLClassLoader freshLoaderFor(@NotNull Path classesDir) throws Exception {
        URL[] urls = {
            classesDir.toUri().toURL(),
            codeSourceUrl(KekropEntity.class),
            codeSourceUrl(EntityAccess.class),
        };
        return new URLClassLoader(urls, ClassLoader.getPlatformClassLoader());
    }

    @NotNull
    private static URL codeSourceUrl(@NotNull Class<?> type) {
        return type.getProtectionDomain().getCodeSource().getLocation();
    }

    private void copyCompiledClassInto(@NotNull Path classesDir, @NotNull Class<?> type)
            throws Exception {
        String resource = type.getName().replace('.', '/') + ".class";
        Path target = classesDir.resolve(resource);
        Files.createDirectories(target.getParent());
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            Files.copy(in, target);
        }
    }

    private static void assertJvmValid(@NotNull Path classesDir, @NotNull Class<?> type)
            throws Exception {
        BytecodeAssertions.assertValid(
                Files.readAllBytes(classesDir.resolve(type.getName().replace('.', '/') + ".class")),
                classesDir);
    }
}
