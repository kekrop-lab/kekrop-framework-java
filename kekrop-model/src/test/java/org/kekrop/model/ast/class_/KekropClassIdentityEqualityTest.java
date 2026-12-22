package org.kekrop.model.ast.class_;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.annotation.KekropAnnotationBuilder;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.class_.enum_.KekropEnumBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

@DisplayName("KekropClass / KekropType identity equality Tests")
class KekropClassIdentityEqualityTest {

    @Test
    @DisplayName(
            "MODEL-EQUALITY-7: classes with the same qName and runtime class are equal and share a hash code")
    void classesWithSameQNameAndKindAreEqual() {
        KekropClass<?> first = new KekropPlainClassBuilder().withQName("com.example.Foo").build();
        KekropClass<?> second = new KekropPlainClassBuilder().withQName("com.example.Foo").build();

        assertThat(first).isEqualTo(second).hasSameHashCodeAs(second);
    }

    @Test
    @DisplayName(
            "MODEL-EQUALITY-7: classes with the same qName but another runtime class are not equal")
    void classesOfDifferentRuntimeClassAreNotEqual() {
        KekropClass<?> plain = new KekropPlainClassBuilder().withQName("com.example.Foo").build();
        KekropClass<?> enumeration = new KekropEnumBuilder("com.example.Foo").build();

        assertThat(plain).isNotEqualTo(enumeration);
    }

    @Test
    @DisplayName("MODEL-EQUALITY-7: types with the same qName differ when their annotations differ")
    void typesCompareAnnotationsToo() {
        KekropComplexType marker =
                new KekropComplexTypeBuilder().withQName("com.example.Marker").build();
        KekropAnnotationMap annotated = KekropAnnotationMap.of();
        annotated.put(marker, new KekropAnnotationBuilder(marker).build());

        KekropComplexType plainType =
                new KekropComplexTypeBuilder().withQName("com.example.Foo").build();
        KekropComplexType sameType =
                new KekropComplexTypeBuilder().withQName("com.example.Foo").build();
        KekropComplexType annotatedType =
                new KekropComplexTypeBuilder()
                        .withQName("com.example.Foo")
                        .withAnnotationMap(annotated)
                        .build();

        assertThat(plainType).isEqualTo(sameType);
        assertThat(plainType).isNotEqualTo(annotatedType);
    }
}
