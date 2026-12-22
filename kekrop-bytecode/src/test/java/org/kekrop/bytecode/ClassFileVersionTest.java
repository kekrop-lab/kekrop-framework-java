package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.enum_.KekropEnum;
import org.kekrop.model.ast.class_.enum_.KekropEnumBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.module.descriptor.KekropModuleDescriptorBuilder;
import org.kekrop.model.ast.module.module.KekropModule;
import org.kekrop.model.ast.module.module.KekropModuleBuilder;

/**
 * Specification of the class-file version the writer emits (BYTECODE-VERSION-1): a class re-emitted from its
 * original bytes keeps their major and minor version, whatever the class kind, and a class written without original
 * bytes — one created by a handler — is written at major version 69 (Java 25), minor 0. The model carries no version
 * of its own.
 * <p>
 * Asserted through the <strong>public facade</strong> ({@link BytecodeMapper#write}) directly on the raw bytes
 * (offsets 4..7, the JVMS §4.1 {@code minor_version} and {@code major_version} fields, big-endian {@code u2}).
 * The original classes come from a raw Class-File API builder, independent of the class under test, so a version older than the
 * default can be pinned; the newest version the running JDK can read is covered through the Class-File API itself
 * (it is major 69 on the JDK 25 this module is built with, and a higher major on a newer build JDK).
 */
@DisplayName("a re-emitted class keeps its version and a created class is written at 69")
class ClassFileVersionTest {

    private static final int CREATED_MAJOR_VERSION = 69;

    private final BytecodeMapper mapper = new BytecodeMapper();

    // BYTECODE-VERSION-1
    @Test
    @DisplayName(
            "a plain class written without original bytes is created at major version 69, minor 0")
    void createdPlainClassIsWrittenAtMajorVersion69() {
        KekropPlainClass model =
                new KekropPlainClassBuilder("com.example.Plain")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build();

        byte[] bytes = mapper.write(model);

        assertThat(majorVersion(bytes)).isEqualTo(CREATED_MAJOR_VERSION);
        assertThat(minorVersion(bytes)).isZero();
        BytecodeAssertions.assertValid(bytes);
    }

    // BYTECODE-VERSION-1
    @Test
    @DisplayName(
            "an enum is created at major version 69 too — the rule does not vary by class kind")
    void createdEnumIsWrittenAtMajorVersion69() {
        KekropEnum model =
                new KekropEnumBuilder("com.example.Color")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build();

        byte[] bytes = mapper.write(model);

        assertThat(majorVersion(bytes)).isEqualTo(CREATED_MAJOR_VERSION);
    }

    // BYTECODE-VERSION-1
    @Test
    @DisplayName("a module descriptor is created at major version 69")
    void createdModuleDescriptorIsWrittenAtMajorVersion69() {
        KekropModule model =
                new KekropModuleBuilder()
                        .withName("com.example.app")
                        .withDescriptor(new KekropModuleDescriptorBuilder().build())
                        .build();

        byte[] bytes = mapper.writeModule(model);

        assertThat(majorVersion(bytes)).isEqualTo(CREATED_MAJOR_VERSION);
    }

    // BYTECODE-VERSION-1
    @Test
    @DisplayName("a class re-emitted from a major-69 original stays at 69")
    void reEmittedClassCompiledAtMajorVersion69StaysAt69() {
        byte[] original = emptyClass("Original69", ClassFile.JAVA_25_VERSION);

        byte[] reEmitted = reEmit(original);

        assertThat(majorVersion(original)).isEqualTo(CREATED_MAJOR_VERSION);
        assertThat(majorVersion(reEmitted)).isEqualTo(CREATED_MAJOR_VERSION);
        BytecodeAssertions.assertValid(reEmitted);
    }

    // BYTECODE-VERSION-1
    @Test
    @DisplayName("a class re-emitted from an older original keeps the older major version, not 69")
    void reEmittedClassKeepsTheMajorVersionOfItsOriginal() {
        byte[] original = emptyClass("Original61", ClassFile.JAVA_17_VERSION);

        byte[] reEmitted = reEmit(original);

        assertThat(majorVersion(original)).isEqualTo(ClassFile.JAVA_17_VERSION);
        assertThat(majorVersion(reEmitted)).isEqualTo(ClassFile.JAVA_17_VERSION);
        assertThat(minorVersion(reEmitted)).isZero();
        BytecodeAssertions.assertValid(reEmitted);
    }

    // BYTECODE-VERSION-1
    @Test
    @DisplayName(
            "a class re-emitted from an original at the newest readable version keeps that version")
    void reEmittedClassKeepsTheNewestVersionTheRunningJdkCanRead() {
        // The Class-File API of the running JDK writes the original at its own latest major
        // version: 69 on a JDK
        // 25 build, a higher major on a newer one. Whatever it is, the writer must not pin it down
        // to 69.
        byte[] original =
                ClassFile.of()
                        .build(
                                ClassDesc.ofInternalName("com/example/Newest"),
                                classBuilder -> {
                                    classBuilder.withVersion(
                                            ClassFile.latestMajorVersion(),
                                            ClassFile.latestMinorVersion());
                                    classBuilder.withFlags(ClassFile.ACC_PUBLIC);
                                });

        byte[] reEmitted = reEmit(original);

        assertThat(majorVersion(reEmitted)).isEqualTo(ClassFile.latestMajorVersion());
        assertThat(minorVersion(reEmitted)).isEqualTo(ClassFile.latestMinorVersion());
    }

    /** Reads the original and writes it back with its original bytes, as the engine's write-back does. */
    private byte[] reEmit(byte[] original) {
        KekropClass<?> model = mapper.read(original);
        return mapper.write(model, WriteOptions.ofOriginalBytes(original));
    }

    /** A minimal public class (no members) at the given class-file major version. */
    private static byte[] emptyClass(String simpleName, int majorVersion) {
        return ClassFile.of()
                .build(
                        ClassDesc.ofInternalName("com/example/" + simpleName),
                        classBuilder -> {
                            classBuilder.withVersion(majorVersion, 0);
                            classBuilder.withFlags(ClassFile.ACC_PUBLIC);
                        });
    }

    /** The JVMS {@code minor_version} field: bytes offset 4..5, big-endian {@code u2}. */
    private static int minorVersion(byte[] classBytes) {
        return ((classBytes[4] & 0xFF) << 8) | (classBytes[5] & 0xFF);
    }

    /** The JVMS {@code major_version} field: bytes offset 6..7, big-endian {@code u2}. */
    private static int majorVersion(byte[] classBytes) {
        return ((classBytes[6] & 0xFF) << 8) | (classBytes[7] & 0xFF);
    }
}
