package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.ClassFile;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;

/**
 * Specification of {@link RepeatableProbe#containerName(byte[])} (BYTECODE-PROBES-10). The fixtures are
 * the class files javac produced for the types nested below, so {@code @Repeatable} is encoded exactly as
 * a user's compiler encodes it.
 */
class RepeatableProbeTest {

    private static final String THIS = "org.kekrop.bytecode.RepeatableProbeTest";

    private final RepeatableProbe probe = new RepeatableProbe();

    @Retention(RetentionPolicy.RUNTIME)
    @Repeatable(PublicTags.class)
    public @interface PublicTag {}

    @Retention(RetentionPolicy.RUNTIME)
    public @interface PublicTags {
        PublicTag[] value();
    }

    @Repeatable(PackageTags.class)
    @interface PackageTag {}

    @interface PackageTags {
        PackageTag[] value();
    }

    @Repeatable(PrivateTags.class)
    private @interface PrivateTag {}

    private @interface PrivateTags {
        PrivateTag[] value();
    }

    @Repeatable(Holder.Tags.class)
    @interface DeeplyContained {}

    // Never instantiated: it only nests a container, so that its binary name has two levels.
    @SuppressWarnings("unused")
    static final class Holder {
        @interface Tags {
            DeeplyContained[] value();
        }
    }

    @Retention(RetentionPolicy.RUNTIME)
    @interface Single {}

    @Single
    static final class PlainClass {}

    @Single
    interface PlainInterface {}

    @Single
    enum PlainEnum {
        ONE
    }

    // BYTECODE-PROBES-10
    @Test
    void publicRepeatableAnnotation_returnsItsContainerName() {
        byte[] classBytes = bytesOf(PublicTag.class);

        String container = probe.containerName(classBytes);

        assertThat(container).isEqualTo(THIS + "$PublicTags");
    }

    // BYTECODE-PROBES-10
    @Test
    void packagePrivateRepeatableAnnotation_returnsItsContainerName() {
        byte[] classBytes = bytesOf(PackageTag.class);

        String container = probe.containerName(classBytes);

        assertThat(container).isEqualTo(THIS + "$PackageTags");
    }

    // BYTECODE-PROBES-10
    @Test
    void privateRepeatableAnnotation_returnsItsContainerName() {
        byte[] classBytes = bytesOf(PrivateTag.class);

        String container = probe.containerName(classBytes);

        assertThat(container).isEqualTo(THIS + "$PrivateTags");
    }

    // BYTECODE-PROBES-10
    @Test
    void containerNestedInAnotherClass_isNamedByItsBinaryName() {
        byte[] classBytes = bytesOf(DeeplyContained.class);

        String container = probe.containerName(classBytes);

        assertThat(container).isEqualTo(THIS + "$Holder$Tags");
    }

    // BYTECODE-PROBES-10
    @Test
    void containerThatExistsNowhere_isNamedWithoutLoadingIt() {
        byte[] classBytes = annotationRepeatableThrough("com.example.absent.Tags");

        String container = probe.containerName(classBytes);

        assertThat(container).isEqualTo("com.example.absent.Tags");
    }

    // BYTECODE-PROBES-10
    @Test
    void annotationWithoutRepeatable_returnsNothing() {
        byte[] classBytes = bytesOf(Single.class);

        String container = probe.containerName(classBytes);

        assertThat(container).isNull();
    }

    // BYTECODE-PROBES-10
    @Test
    void containerAnnotationItself_returnsNothing() {
        byte[] classBytes = bytesOf(PublicTags.class);

        String container = probe.containerName(classBytes);

        assertThat(container).isNull();
    }

    // BYTECODE-PROBES-10
    @Test
    void plainClass_returnsNothing() {
        byte[] classBytes = bytesOf(PlainClass.class);

        String container = probe.containerName(classBytes);

        assertThat(container).isNull();
    }

    // BYTECODE-PROBES-10
    @Test
    void plainInterface_returnsNothing() {
        byte[] classBytes = bytesOf(PlainInterface.class);

        String container = probe.containerName(classBytes);

        assertThat(container).isNull();
    }

    // BYTECODE-PROBES-10
    @Test
    void plainEnum_returnsNothing() {
        byte[] classBytes = bytesOf(PlainEnum.class);

        String container = probe.containerName(classBytes);

        assertThat(container).isNull();
    }

    // BYTECODE-PROBES-10
    @Test
    void malformedBytes_throwBytecodeException() {
        byte[] garbage = {(byte) 0xCA, (byte) 0xFE, 0x00, 0x01};

        assertThatThrownBy(() -> probe.containerName(garbage))
                .isInstanceOf(BytecodeException.class);
    }

    // BYTECODE-PROBES-10
    @Test
    void repeatableWithStringValue_throwsBytecodeException() {
        byte[] classBytes =
                annotationWithRepeatable(
                        AnnotationElement.of(
                                "value", AnnotationValue.ofString("com.example.absent.Tags")));

        assertThatThrownBy(() -> probe.containerName(classBytes))
                .isInstanceOf(BytecodeException.class);
    }

    // BYTECODE-PROBES-10
    @Test
    void repeatableWithoutValue_throwsBytecodeException() {
        byte[] classBytes = annotationWithRepeatable();

        assertThatThrownBy(() -> probe.containerName(classBytes))
                .isInstanceOf(BytecodeException.class);
    }

    private static byte[] bytesOf(Class<?> type) {
        String resource = "/" + type.getName().replace('.', '/') + ".class";
        try (InputStream in = type.getResourceAsStream(resource)) {
            return Objects.requireNonNull(in, resource).readAllBytes();
        } catch (IOException e) {
            throw new AssertionError("Cannot read " + resource, e);
        }
    }

    /** An annotation type whose {@code @Repeatable} names a class that no class path holds. */
    private static byte[] annotationRepeatableThrough(String containerName) {
        byte[] bytes =
                annotationWithRepeatable(
                        AnnotationElement.of(
                                "value", AnnotationValue.ofClass(ClassDesc.of(containerName))));
        BytecodeAssertions.assertValid(bytes);
        return bytes;
    }

    /** An annotation type whose {@code @Repeatable} carries exactly the given elements. */
    private static byte[] annotationWithRepeatable(AnnotationElement... elements) {
        return ClassFile.of()
                .build(
                        ClassDesc.of("com.example.absent.Tag"),
                        cw -> {
                            cw.withFlags(
                                    ClassFile.ACC_ANNOTATION
                                            | ClassFile.ACC_INTERFACE
                                            | ClassFile.ACC_ABSTRACT);
                            cw.withSuperclass(ConstantDescs.CD_Object);
                            cw.withInterfaceSymbols(
                                    ClassDesc.of("java.lang.annotation.Annotation"));
                            cw.with(
                                    RuntimeVisibleAnnotationsAttribute.of(
                                            Annotation.of(
                                                    ClassDesc.of(Repeatable.class.getName()),
                                                    elements)));
                        });
    }
}
