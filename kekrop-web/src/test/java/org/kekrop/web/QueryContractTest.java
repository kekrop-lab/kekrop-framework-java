package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Method;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A contract oracle for {@code @Query}.
 *
 * <p>Pins {@code WEB-GROUP-2}.
 */
@DisplayName("@Query contract")
class QueryContractTest {

    @Test
    @DisplayName("is targeted only at METHOD")
    void isTargetedOnlyAtMethod() {
        Target target = Query.class.getAnnotation(Target.class);

        assertThat(target).isNotNull();
        assertThat(target.value()).containsExactly(ElementType.METHOD);
    }

    @Test
    @DisplayName("has CLASS retention")
    void hasClassRetention() {
        Retention retention = Query.class.getAnnotation(Retention.class);

        assertThat(retention).isNotNull();
        assertThat(retention.value()).isEqualTo(RetentionPolicy.CLASS);
    }

    @Test
    @DisplayName("value() defaults to \"\"")
    void valueDefaultsToEmpty() throws NoSuchMethodException {
        Method value = Query.class.getDeclaredMethod("value");

        assertThat(value.getDefaultValue()).isEqualTo("");
    }

    @Test
    @DisplayName("def() defaults to the NO_DEFAULT sentinel")
    void defDefaultsToSentinel() throws NoSuchMethodException {
        Method def = Query.class.getDeclaredMethod("def");

        assertThat(def.getDefaultValue()).isEqualTo(Query.NO_DEFAULT);
    }

    @Test
    @DisplayName("NO_DEFAULT is distinct from an actual empty-string default")
    void sentinelIsDistinctFromEmptyString() {
        assertThat(Query.NO_DEFAULT).isNotEmpty();
    }

    @Test
    @DisplayName("NO_DEFAULT is exactly the NUL character sentinel and def() is a String member")
    void sentinelIsTheNulCharacterAndDefIsAString() throws NoSuchMethodException {
        assertThat(Query.NO_DEFAULT).isEqualTo("\u0000");
        assertThat(Query.NO_DEFAULT).isNotEqualTo("");
        assertThat(Query.class.getDeclaredMethod("def").getReturnType()).isEqualTo(String.class);
        assertThat(Query.class.getDeclaredMethods())
                .extracting(Method::getName)
                .containsExactlyInAnyOrder("value", "def");
    }
}
