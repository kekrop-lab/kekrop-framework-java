package org.kekrop.model.collection;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.collection.list.KekropList;
import org.kekrop.model.collection.map.KekropMap;

/**
 * Pins the factory shape of the collection hierarchy: MODEL-COLLECTIONS-5 (abstract bases carry no
 * factories and no public constructors) and MODEL-COLLECTIONS-6 (every concrete collection provides
 * its own suffix-free {@code empty()}, {@code of()} and {@code copyOf()}).
 */
@DisplayName("Collection factory shape Tests")
class KekropCollectionFactoryShapeTest {

    @Test
    @DisplayName(
            "MODEL-COLLECTIONS-5: KekropList and KekropMap are abstract, factory-free and have no public constructors")
    void abstractBasesHaveNoFactoriesAndNoPublicConstructors() {
        for (Class<?> base : new Class<?>[] {KekropList.class, KekropMap.class}) {
            assertThat(Modifier.isAbstract(base.getModifiers()))
                    .as(base.getSimpleName() + " is abstract")
                    .isTrue();

            for (Constructor<?> constructor : base.getDeclaredConstructors()) {
                assertThat(Modifier.isPublic(constructor.getModifiers()))
                        .as(base.getSimpleName() + " constructor " + constructor)
                        .isFalse();
            }

            Set<String> factories =
                    Arrays.stream(base.getDeclaredMethods())
                            .filter(m ->
                                    Modifier.isStatic(m.getModifiers())
                                            && Modifier.isPublic(m.getModifiers()))
                            .map(Method::getName)
                            .collect(Collectors.toCollection(TreeSet::new));
            assertThat(factories).as(base.getSimpleName() + " public static methods").isEmpty();
        }
    }

    @Test
    @DisplayName(
            "MODEL-COLLECTIONS-6: every concrete collection has public static empty, of and copyOf without suffixes")
    void everyConcreteCollectionProvidesPlainFactories() {
        Set<Class<?>> concrete =
                new ClassFileImporter()
                                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                                .importPackages("org.kekrop.model")
                                .stream()
                                .filter(c ->
                                        c.isAssignableTo(KekropList.class)
                                                || c.isAssignableTo(KekropMap.class))
                                .filter(c -> !c.getModifiers().contains(JavaModifier.ABSTRACT))
                                .filter(c -> !c.isNestedClass() && !c.isAnonymousClass())
                                .map(JavaClass::reflect)
                                .collect(Collectors.toCollection(LinkedHashSet::new));

        assertThat(concrete).as("discovered concrete collections").isNotEmpty();

        for (Class<?> collection : concrete) {
            for (String factory : new String[] {"empty", "of", "copyOf"}) {
                boolean present =
                        Arrays.stream(collection.getDeclaredMethods())
                                .anyMatch(m ->
                                        m.getName().equals(factory)
                                                && Modifier.isStatic(m.getModifiers())
                                                && Modifier.isPublic(m.getModifiers()));
                assertThat(present).as(collection.getName() + "." + factory + "()").isTrue();
            }
        }
    }
}
