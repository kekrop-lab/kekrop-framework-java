package org.kekrop.database;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// Pins DATABASE-ANNOTATION-1, DATABASE-ANNOTATION-3, DATABASE-ANNOTATION-5.
/**
 * Bucket-A contract oracle for {@code @Attribute}, pinning the contract: target,
 * retention, member set, member types and defaults — including that {@link Attribute#type} is
 * mandatory (no default value at all) and that {@code length}/{@code precision}/{@code scale} default
 * to the {@code -1} "not specified" sentinel.
 *
 * <p>See {@link TableContractTest} for the note on why the {@code CLASS}-retention assertion reads
 * the {@code @Retention}/{@code @Target} meta-annotations rather than a runtime-visible presence
 * check.
 */
@DisplayName("@Attribute annotation contract")
class AttributeContractTest {

    /** A real, genuinely-annotated fixture for {@link #isInvisibleAtRuntimeOnARealAnnotatedField()}. */
    private static final class ProbeEntity {
        @Attribute(type = ColumnType.STRING, notNull = true)
        private final String probeField = "probe";
    }

    @Test
    @DisplayName(
            "is genuinely invisible via runtime reflection on a real @Attribute-annotated field "
                    + "(end-to-end proof, not just the meta-annotation reading)")
    @SuppressWarnings(
            "ReflectionForUnavailableAnnotation") // intentional: probing that a CLASS-retained
    // annotation is unreachable via runtime reflection is the point of this test (adversarial pass)
    void isInvisibleAtRuntimeOnARealAnnotatedField() throws NoSuchFieldException {
        Field probeField = ProbeEntity.class.getDeclaredField("probeField");

        assertThat(probeField.isAnnotationPresent(Attribute.class))
                .as("CLASS retention must make @Attribute invisible to isAnnotationPresent")
                .isFalse();
        assertThat(probeField.getAnnotation(Attribute.class))
                .as("CLASS retention must make @Attribute invisible to getAnnotation")
                .isNull();
        assertThat(probeField.getAnnotations())
                .as(
                        "@Attribute must not appear among the field's runtime-visible annotations at all")
                .extracting(java.lang.annotation.Annotation::annotationType)
                .doesNotContain(Attribute.class);
    }

    @Test
    @DisplayName("is targeted only at FIELD")
    void isTargetedOnlyAtField() {
        Target target = Attribute.class.getAnnotation(Target.class);

        assertThat(target).as("@Attribute must declare an explicit @Target").isNotNull();
        assertThat(target.value())
                .as("@Attribute must be placeable only on a field declaration")
                .containsExactly(ElementType.FIELD);
    }

    @Test
    @DisplayName("has CLASS retention (bytecode-visible, no runtime footprint)")
    void hasClassRetention() {
        Retention retention = Attribute.class.getAnnotation(Retention.class);

        assertThat(retention).as("@Attribute must declare an explicit @Retention").isNotNull();
        assertThat(retention.value())
                .as("@Attribute must be retained in bytecode but invisible at runtime")
                .isEqualTo(RetentionPolicy.CLASS);
    }

    @Test
    @DisplayName(
            "declares exactly the members name/type/length/precision/scale/notNull/references/referencesParameter/collation")
    void declaresExactlyTheContractMembers() {
        assertThat(Attribute.class.getDeclaredMethods())
                .extracting(Method::getName)
                .containsExactlyInAnyOrder(
                        "name",
                        "type",
                        "length",
                        "precision",
                        "scale",
                        "notNull",
                        "references",
                        "referencesParameter",
                        "collation");
    }

    @Test
    @DisplayName("collation() is a String defaulting to \"\" (none declared)")
    void collationDefaultsToEmptyString() throws NoSuchMethodException {
        Method collation = Attribute.class.getDeclaredMethod("collation");

        assertThat(collation.getReturnType()).isEqualTo(String.class);
        assertThat(collation.getDefaultValue()).isEqualTo("");
    }

    @Test
    @DisplayName("name() is a String defaulting to \"\" (derive from the field name)")
    void nameDefaultsToEmptyString() throws NoSuchMethodException {
        Method name = Attribute.class.getDeclaredMethod("name");

        assertThat(name.getReturnType()).isEqualTo(String.class);
        assertThat(name.getDefaultValue()).isEqualTo("");
    }

    @Test
    @DisplayName("type() is a mandatory ColumnType (no default value)")
    void typeIsMandatory() throws NoSuchMethodException {
        Method type = Attribute.class.getDeclaredMethod("type");

        assertThat(type.getReturnType()).isEqualTo(ColumnType.class);
        assertThat(type.getDefaultValue())
                .as("type() must have no default: it is mandatory")
                .isNull();
    }

    @Test
    @DisplayName("length() is an int defaulting to the -1 'not specified' sentinel")
    void lengthDefaultsToSentinel() throws NoSuchMethodException {
        Method length = Attribute.class.getDeclaredMethod("length");

        assertThat(length.getReturnType()).isEqualTo(int.class);
        assertThat(length.getDefaultValue()).isEqualTo(-1);
    }

    @Test
    @DisplayName("precision() is an int defaulting to the -1 'not specified' sentinel")
    void precisionDefaultsToSentinel() throws NoSuchMethodException {
        Method precision = Attribute.class.getDeclaredMethod("precision");

        assertThat(precision.getReturnType()).isEqualTo(int.class);
        assertThat(precision.getDefaultValue()).isEqualTo(-1);
    }

    @Test
    @DisplayName("scale() is an int defaulting to the -1 'not specified' sentinel")
    void scaleDefaultsToSentinel() throws NoSuchMethodException {
        Method scale = Attribute.class.getDeclaredMethod("scale");

        assertThat(scale.getReturnType()).isEqualTo(int.class);
        assertThat(scale.getDefaultValue()).isEqualTo(-1);
    }

    @Test
    @DisplayName("notNull() is a boolean defaulting to false")
    void notNullDefaultsToFalse() throws NoSuchMethodException {
        Method notNull = Attribute.class.getDeclaredMethod("notNull");

        assertThat(notNull.getReturnType()).isEqualTo(boolean.class);
        assertThat(notNull.getDefaultValue()).isEqualTo(false);
    }

    @Test
    @DisplayName("references() is a Class<?> defaulting to void.class (not a reference)")
    void referencesDefaultsToVoidClass() throws NoSuchMethodException {
        Method references = Attribute.class.getDeclaredMethod("references");

        assertThat(references.getReturnType()).isEqualTo(Class.class);
        assertThat(references.getDefaultValue()).isEqualTo(void.class);
    }
}
