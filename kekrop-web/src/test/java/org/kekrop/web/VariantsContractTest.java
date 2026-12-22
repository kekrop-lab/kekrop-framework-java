package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Method;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Contract oracle for {@code @Variants} and {@code @Variant}, the tagged-union annotations.
 *
 * <p>Pins {@code WEB-VARIANTS-1}, {@code WEB-VARIANTS-2}.
 */
@DisplayName("@Variants / @Variant contract")
class VariantsContractTest {

    @Variants(by = "type")
    sealed interface Shape permits Circle, Square {}

    @Variant("circle")
    record Circle(int radius) implements Shape {}

    @Variant("set.square")
    record Square(int side) implements Shape {}

    @Test
    @DisplayName("@Variants is TYPE-only, RUNTIME, documented")
    void variantsShape() {
        assertThat(Variants.class.getAnnotation(Target.class).value())
                .containsExactly(ElementType.TYPE);
        assertThat(Variants.class.getAnnotation(Retention.class).value())
                .isEqualTo(RetentionPolicy.RUNTIME);
        assertThat(Variants.class.isAnnotationPresent(Documented.class)).isTrue();
    }

    @Test
    @DisplayName("@Variant is TYPE-only, RUNTIME, documented")
    void variantShape() {
        assertThat(Variant.class.getAnnotation(Target.class).value())
                .containsExactly(ElementType.TYPE);
        assertThat(Variant.class.getAnnotation(Retention.class).value())
                .isEqualTo(RetentionPolicy.RUNTIME);
        assertThat(Variant.class.isAnnotationPresent(Documented.class)).isTrue();
    }

    @Test
    @DisplayName("by() and value() are the only members, mandatory Strings")
    void membersHaveNoDefault() throws NoSuchMethodException {
        Method by = Variants.class.getDeclaredMethod("by");
        Method value = Variant.class.getDeclaredMethod("value");

        assertThat(by.getDefaultValue()).isNull();
        assertThat(by.getReturnType()).isEqualTo(String.class);
        assertThat(value.getDefaultValue()).isNull();
        assertThat(value.getReturnType()).isEqualTo(String.class);
        assertThat(Variants.class.getDeclaredMethods()).hasSize(1);
        assertThat(Variant.class.getDeclaredMethods()).hasSize(1);
    }

    @Test
    @DisplayName("a sample union's annotations are readable reflectively")
    void sampleUnionIsReadable() {
        assertThat(Shape.class.getAnnotation(Variants.class).by()).isEqualTo("type");
        assertThat(Shape.class.isSealed()).isTrue();
        assertThat(Shape.class.getPermittedSubclasses())
                .containsExactly(Circle.class, Square.class);
        assertThat(Circle.class.getAnnotation(Variant.class).value()).isEqualTo("circle");
        assertThat(Square.class.getAnnotation(Variant.class).value()).isEqualTo("set.square");
    }
}
