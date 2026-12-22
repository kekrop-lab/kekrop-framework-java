package org.kekrop.model.ast.class_.enum_;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.KekropAnnotationBuilder;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.collection.map.KekropMap;

@DisplayName("KekropEnumConstant annotation map Tests")
class KekropEnumConstantAnnotationTest {

    private static KekropComplexType complexType(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropAnnotation codeAnnotation(String value) throws Exception {
        return new KekropAnnotationBuilder(complexType("com.example.Code"))
                .withParameter("value", complexType("java.lang.String"), value)
                .build();
    }

    // Pins MODEL-NODES-3
    @Test
    @DisplayName("A constant built with an annotation exposes it with its String value")
    void constantBuiltWithAnnotationExposesItThroughReadOnlyView() throws Exception {
        KekropEnumConstant constant =
                new KekropEnumConstantBuilder()
                        .withName("ACTIVE")
                        .withAnnotation(codeAnnotation("A"))
                        .build();

        ReadOnlyKekropAnnotationMap map = constant.getAnnotationMap();

        assertThat(map.size()).isEqualTo(1);
        KekropAnnotation annotation = map.get(complexType("com.example.Code"));
        assertThat(annotation).isNotNull();
        var value = annotation.getValues().get("value");
        assertThat(value).isNotNull();
        assertThat(value.getValue()).isEqualTo("A");
    }

    // Pins MODEL-NODES-3
    @Test
    @DisplayName("A constant built without annotations has an empty annotation map")
    void constantBuiltWithoutAnnotationsHasEmptyMap() throws Exception {
        KekropEnumConstant constant = new KekropEnumConstantBuilder().withName("ACTIVE").build();

        assertThat(constant.getAnnotationMap().isEmpty()).isTrue();
    }

    // Pins MODEL-NODES-3, MODEL-SEALING-2
    @Test
    @DisplayName("The annotation map of a built constant is sealed and refuses mutation")
    void annotationMapOfBuiltConstantRefusesMutation() throws Exception {
        KekropEnumConstant constant =
                new KekropEnumConstantBuilder()
                        .withName("ACTIVE")
                        .withAnnotation(codeAnnotation("A"))
                        .build();

        KekropMap<?, ?> map = (KekropMap<?, ?>) constant.getAnnotationMap();

        assertThat(map.isReadOnly()).isTrue();
        assertThatThrownBy(map::clear).isInstanceOf(UnsupportedOperationException.class);
    }
}
