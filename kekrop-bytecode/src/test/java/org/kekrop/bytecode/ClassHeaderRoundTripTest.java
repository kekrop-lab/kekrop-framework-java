package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.attribute.RecordAttribute;
import java.lang.classfile.attribute.RecordComponentInfo;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.annotation.KekropAnnotationClass;
import org.kekrop.model.ast.class_.annotation.KekropAnnotationClassBuilder;
import org.kekrop.model.ast.class_.enum_.KekropEnum;
import org.kekrop.model.ast.class_.enum_.KekropEnumBuilder;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.interface_.KekropInterfaceBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.class_.record.KekropRecord;
import org.kekrop.model.ast.class_.record.KekropRecordBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

/**
 * Specification for the empty-class header round-trip through the {@link BytecodeMapper}
 * facade: the five {@link KekropClass} kinds (plain / interface / enum / annotation / record), their
 * name, {@code superName}, interfaces and modifiers — and nothing else (members, generics, nesting
 * and modules are out of scope and ignored). See the header contract in
 * BYTECODE-HEADER-1 to BYTECODE-HEADER-7 and BYTECODE-MODIFIERS-5.
 * <p>
 * The acceptance oracle is the one fixed by the contract:
 * <ul>
 *   <li><strong>Field-by-field</strong>, never {@code KekropClass.equals} — which compares the
 *       qualified name alone and is a near-vacuous oracle for a header. Each test asserts the
 *       concrete subtype, {@code qName}, access level, modifier set and (per kind) {@code superName}
 *       / interfaces.</li>
 *   <li>Every emitted {@code byte[]} passes the {@link BytecodeAssertions} JVM verifier before it is trusted
 *       ({@code AGENTS.md} Part 2 §1) — the verification is the test's job, not {@code emit}'s.</li>
 *   <li>Both directions are exercised: {@code read(write(model))} is field-equal to a hand-built
 *       model, and {@code write(read(bytes))} of javac-shaped input verifies clean.</li>
 * </ul>
 * Tests target the public facade only; {@code ClassModelVisitor} / {@code ClassEmitter} are internal.
 */
class ClassHeaderRoundTripTest {

    private static final String OBJECT = "java/lang/Object";

    private final BytecodeMapper mapper = new BytecodeMapper();

    // --- read(write(model)): emit a hand-built model, verify the bytes, read them back by field
    // ---

    @Nested
    class EmitThenRead {

        // BYTECODE-HEADER-3
        @Test
        void plainClass_packagePrivateWithNoSuperclass_roundTripsByField() {

            KekropPlainClass model =
                    new KekropPlainClassBuilder("com.example.Plain")
                            .withAccessLevel(AccessLevel.PACKAGE_PRIVATE)
                            .build();

            KekropPlainClass result = (KekropPlainClass) emitReadBack(model);

            assertThat(result.getQName()).isEqualTo("com.example.Plain");
            assertThat(result.getModifierList().getAccessLevel())
                    .isEqualTo(AccessLevel.PACKAGE_PRIVATE);
            assertThat(result.getModifierList()).isEmpty();
            // An absent (java.lang.Object) superclass is carried as null, never as the Object type.
            assertThat(result.getSuperClassType()).isNull();
            assertThat(result.getInterfaceList()).isEmpty();
        }

        // BYTECODE-HEADER-2, BYTECODE-HEADER-3
        @Test
        void plainClass_publicAbstractWithSuperclassAndInterfaces_roundTripsByField() {

            KekropPlainClass model =
                    new KekropPlainClassBuilder("com.example.Service")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withModifier(KekropModifier.ABSTRACT)
                            .withSuperClass(type("com.example.Base"))
                            .withInterface(type("com.example.Runnable"))
                            .withInterface(type("com.example.Closeable"))
                            .build();

            KekropPlainClass result = (KekropPlainClass) emitReadBack(model);

            assertThat(result.getQName()).isEqualTo("com.example.Service");
            assertThat(result.getModifierList().getAccessLevel()).isEqualTo(AccessLevel.PUBLIC);
            assertThat(result.getModifierList()).containsExactly(KekropModifier.ABSTRACT);
            assertThat(result.getSuperClassType()).isEqualTo(type("com.example.Base"));
            assertThat(result.getInterfaceList())
                    .containsExactly(type("com.example.Runnable"), type("com.example.Closeable"));
        }

        // BYTECODE-HEADER-4
        @Test
        void interface_publicExtendingAnotherInterface_dropsImpliedAbstractAndRoundTrips() {

            KekropInterface model =
                    new KekropInterfaceBuilder("com.example.Repository")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withInterface(type("com.example.Base"))
                            .build();

            KekropInterface result = (KekropInterface) emitReadBack(model);

            assertThat(result.getQName()).isEqualTo("com.example.Repository");
            assertThat(result.getModifierList().getAccessLevel()).isEqualTo(AccessLevel.PUBLIC);
            // ACC_ABSTRACT is implied by the interface kind: it must NOT surface as a modifier.
            assertThat(result.getModifierList()).isEmpty();
            assertThat(result.getInterfaceList()).containsExactly(type("com.example.Base"));
        }

        // BYTECODE-HEADER-4
        @Test
        void enum_publicImplementingInterface_dropsImpliedFinalAndRoundTrips() {

            KekropEnum model =
                    new KekropEnumBuilder("com.example.Color")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withInterface(type("com.example.Named"))
                            .build();

            KekropEnum result = (KekropEnum) emitReadBack(model);

            assertThat(result.getQName()).isEqualTo("com.example.Color");
            assertThat(result.getModifierList().getAccessLevel()).isEqualTo(AccessLevel.PUBLIC);
            // ACC_FINAL is implied by a constant-body-free enum; the model forbids FINAL, so it
            // must
            // be dropped on read or the rebuilt model would not match the original
            // (BYTECODE-MODIFIERS-5).
            assertThat(result.getModifierList()).isEmpty();
            assertThat(result.getInterfaceList()).containsExactly(type("com.example.Named"));
        }

        // BYTECODE-HEADER-5
        @Test
        void annotation_public_dropsImpliedAbstractAndAnnotationInterfaceAndRoundTrips() {

            KekropAnnotationClass model =
                    new KekropAnnotationClassBuilder("com.example.Marker")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .build();

            KekropAnnotationClass result = (KekropAnnotationClass) emitReadBack(model);

            assertThat(result.getQName()).isEqualTo("com.example.Marker");
            assertThat(result.getModifierList().getAccessLevel()).isEqualTo(AccessLevel.PUBLIC);
            // Both the implied ACC_ABSTRACT and the implicit java/lang/annotation/Annotation
            // super-interface are kind artifacts that must not leak into the model
            // (BYTECODE-MODIFIERS-5).
            assertThat(result.getModifierList()).isEmpty();
        }

        // BYTECODE-HEADER-4
        @Test
        void record_public_keepsFinalAndRoundTripsAsRecord() {

            KekropRecord model =
                    new KekropRecordBuilder("com.example.Point")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withInterface(type("com.example.Shape"))
                            .build();

            KekropClass<?> readBack = emitReadBack(model);

            // The crux for records: the emitted bytes must be recognised as a record on read-back,
            // not as a plain class (a record is marked by its Record attribute, not by an access
            // bit).
            assertThat(readBack).isInstanceOf(KekropRecord.class);
            KekropRecord result = (KekropRecord) readBack;
            assertThat(result.getQName()).isEqualTo("com.example.Point");
            assertThat(result.getModifierList().getAccessLevel()).isEqualTo(AccessLevel.PUBLIC);
            // Records are implicitly final and the model carries FINAL, so it is kept
            // (BYTECODE-MODIFIERS-5).
            assertThat(result.getModifierList()).containsExactly(KekropModifier.FINAL);
            assertThat(result.getInterfaceList()).containsExactly(type("com.example.Shape"));
        }

        /** Emits the model, asserts the bytes pass {@link BytecodeAssertions}, then reads them back. */
        private KekropClass<?> emitReadBack(KekropClass<?> model) {
            byte[] bytes = mapper.write(model);
            BytecodeAssertions.assertValid(bytes);
            return mapper.read(bytes);
        }
    }

    // --- write(read(bytes)): read javac-shaped input, verify the model and the re-emitted bytes
    // ---

    @Nested
    class ReadThenEmit {

        // BYTECODE-HEADER-1, BYTECODE-HEADER-2, BYTECODE-HEADER-3
        @Test
        void plain_withAccSuperAndObjectSuperclass_dropsSuperFlagAndMapsObjectToNull() {

            // javac sets ACC_SUPER on virtually every class; it must never become a modifier, and
            // the
            // explicit java/lang/Object superclass must collapse to null
            // (BYTECODE-HEADER-1/BYTECODE-MODIFIERS-2).
            byte[] bytes =
                    rawClass(
                            ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER,
                            "com/example/Plain",
                            OBJECT);

            KekropPlainClass model = (KekropPlainClass) mapper.read(bytes);

            assertThat(model.getQName()).isEqualTo("com.example.Plain");
            assertThat(model.getModifierList().getAccessLevel()).isEqualTo(AccessLevel.PUBLIC);
            assertThat(model.getModifierList()).isEmpty();
            assertThat(model.getSuperClassType()).isNull();
            assertThat(model.getInterfaceList()).isEmpty();
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        // BYTECODE-HEADER-1, BYTECODE-MODIFIERS-6
        @Test
        void interface_dropsImpliedAbstractFlag() {

            byte[] bytes =
                    rawClass(
                            ClassFile.ACC_PUBLIC | ClassFile.ACC_INTERFACE | ClassFile.ACC_ABSTRACT,
                            "com/example/Repository",
                            OBJECT,
                            "com/example/Base");

            KekropInterface model = (KekropInterface) mapper.read(bytes);

            assertThat(model.getQName()).isEqualTo("com.example.Repository");
            assertThat(model.getModifierList().getAccessLevel()).isEqualTo(AccessLevel.PUBLIC);
            assertThat(model.getModifierList()).isEmpty();
            assertThat(model.getInterfaceList()).containsExactly(type("com.example.Base"));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        // BYTECODE-HEADER-1, BYTECODE-MODIFIERS-6
        @Test
        void enum_dropsImpliedFinalFlag() {

            byte[] bytes =
                    rawClass(
                            ClassFile.ACC_PUBLIC
                                    | ClassFile.ACC_FINAL
                                    | ClassFile.ACC_ENUM
                                    | ClassFile.ACC_SUPER,
                            "com/example/Color",
                            "java/lang/Enum");

            KekropEnum model = (KekropEnum) mapper.read(bytes);

            assertThat(model.getQName()).isEqualTo("com.example.Color");
            assertThat(model.getModifierList().getAccessLevel()).isEqualTo(AccessLevel.PUBLIC);
            assertThat(model.getModifierList()).isEmpty();
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        // BYTECODE-HEADER-1, BYTECODE-HEADER-5, BYTECODE-MODIFIERS-6
        @Test
        void annotation_dropsImpliedAbstractAndAnnotationInterface() {

            byte[] bytes =
                    rawClass(
                            ClassFile.ACC_PUBLIC
                                    | ClassFile.ACC_ANNOTATION
                                    | ClassFile.ACC_INTERFACE
                                    | ClassFile.ACC_ABSTRACT,
                            "com/example/Marker",
                            OBJECT,
                            "java/lang/annotation/Annotation");

            KekropAnnotationClass model = (KekropAnnotationClass) mapper.read(bytes);

            assertThat(model.getQName()).isEqualTo("com.example.Marker");
            assertThat(model.getModifierList().getAccessLevel()).isEqualTo(AccessLevel.PUBLIC);
            assertThat(model.getModifierList()).isEmpty();
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        // BYTECODE-HEADER-1, BYTECODE-MODIFIERS-6
        @Test
        void record_keepsFinalFlag() {

            // A record carries the Record attribute (here via a component); the header round-trip
            // ignores the
            // component but the class must still be recognised as a record and keep FINAL.
            byte[] bytes =
                    ClassFile.of()
                            .build(
                                    ClassDesc.ofInternalName("com/example/Point"),
                                    clb -> {
                                        clb.withVersion(ClassFile.JAVA_21_VERSION, 0);
                                        clb.withFlags(
                                                ClassFile.ACC_PUBLIC
                                                        | ClassFile.ACC_FINAL
                                                        | ClassFile.ACC_SUPER);
                                        clb.withSuperclass(
                                                ClassDesc.ofInternalName("java/lang/Record"));
                                        clb.with(
                                                RecordAttribute.of(
                                                        RecordComponentInfo.of(
                                                                "x", ConstantDescs.CD_int)));
                                    });

            KekropRecord model = (KekropRecord) mapper.read(bytes);

            assertThat(model.getQName()).isEqualTo("com.example.Point");
            assertThat(model.getModifierList().getAccessLevel()).isEqualTo(AccessLevel.PUBLIC);
            assertThat(model.getModifierList()).containsExactly(KekropModifier.FINAL);
            BytecodeAssertions.assertValid(mapper.write(model));
        }
    }

    // --- bytecode-shape guarantees of the write direction ---

    @Nested
    class EmittedBytecodeShape {

        // BYTECODE-VERSION-1
        @Test
        void emittedClass_targetsJava25() {

            KekropPlainClass model =
                    new KekropPlainClassBuilder("com.example.Plain")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .build();

            byte[] bytes = mapper.write(model);

            // The model carries no class-file version, so the writer pins a fixed target
            // (BYTECODE-VERSION-1).
            assertThat(classVersion(bytes)).isEqualTo(ClassFile.JAVA_25_VERSION);
        }

        // BYTECODE-HEADER-3, BYTECODE-HEADER-4, BYTECODE-HEADER-5, BYTECODE-HEADER-6
        @Test
        void emittedHeader_perKind_carriesKindFlagsImpliedSuperclassAndImpliedInterfaces() {

            Header plain =
                    headerOf(
                            mapper.write(
                                    new KekropPlainClassBuilder("com.example.Plain")
                                            .withAccessLevel(AccessLevel.PUBLIC)
                                            .build()));
            Header plainWithInterface =
                    headerOf(
                            mapper.write(
                                    new KekropPlainClassBuilder("com.example.Impl")
                                            .withAccessLevel(AccessLevel.PUBLIC)
                                            .withInterface(type("com.example.Named"))
                                            .build()));
            Header iface =
                    headerOf(
                            mapper.write(
                                    new KekropInterfaceBuilder("com.example.Repository")
                                            .withAccessLevel(AccessLevel.PUBLIC)
                                            .withInterface(type("com.example.Base"))
                                            .build()));
            Header annotation =
                    headerOf(
                            mapper.write(
                                    new KekropAnnotationClassBuilder("com.example.Marker")
                                            .withAccessLevel(AccessLevel.PUBLIC)
                                            .build()));
            Header enumeration =
                    headerOf(
                            mapper.write(
                                    new KekropEnumBuilder("com.example.Color")
                                            .withAccessLevel(AccessLevel.PUBLIC)
                                            .withInterface(type("com.example.Named"))
                                            .build()));
            Header record =
                    headerOf(
                            mapper.write(
                                    new KekropRecordBuilder("com.example.Point")
                                            .withAccessLevel(AccessLevel.PUBLIC)
                                            .withInterface(type("com.example.Shape"))
                                            .build()));

            // The internal name is the slash form of the model's dotted name, and a null superclass
            // is
            // written as java/lang/Object; a plain class gets no kind flag beyond its own
            // modifiers.
            assertThat(plain.name()).isEqualTo("com/example/Plain");
            assertThat(plain.superName()).isEqualTo(OBJECT);
            assertThat(plain.access() & ~ClassFile.ACC_SUPER).isEqualTo(ClassFile.ACC_PUBLIC);
            assertThat(plainWithInterface.interfaces()).containsExactly("com/example/Named");

            // The implied superclass is re-derived from the kind, and the kind flags are OR-ed on
            // top of the
            // modifier flags.
            assertThat(iface.superName()).isEqualTo(OBJECT);
            assertThat(iface.interfaces()).containsExactly("com/example/Base");
            assertThat(iface.access() & ~ClassFile.ACC_SUPER)
                    .isEqualTo(
                            ClassFile.ACC_PUBLIC
                                    | ClassFile.ACC_INTERFACE
                                    | ClassFile.ACC_ABSTRACT);

            assertThat(annotation.superName()).isEqualTo(OBJECT);
            assertThat(annotation.interfaces()).containsExactly("java/lang/annotation/Annotation");
            assertThat(annotation.access() & ~ClassFile.ACC_SUPER)
                    .isEqualTo(
                            ClassFile.ACC_PUBLIC
                                    | ClassFile.ACC_ANNOTATION
                                    | ClassFile.ACC_INTERFACE
                                    | ClassFile.ACC_ABSTRACT);

            assertThat(enumeration.superName()).isEqualTo("java/lang/Enum");
            assertThat(enumeration.interfaces()).containsExactly("com/example/Named");
            assertThat(enumeration.access() & ~ClassFile.ACC_SUPER)
                    .isEqualTo(ClassFile.ACC_PUBLIC | ClassFile.ACC_ENUM | ClassFile.ACC_FINAL);

            assertThat(record.superName()).isEqualTo("java/lang/Record");
            assertThat(record.interfaces()).containsExactly("com/example/Shape");
            assertThat(record.access() & ~ClassFile.ACC_SUPER)
                    .isEqualTo(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL);
            // A record is marked by its Record attribute, not by an access bit.
            assertThat(record.hasRecordAttribute()).isTrue();
        }
    }

    // --- failure modes: the facade's single failure type and no-partial-output contract ---

    @Nested
    class FailureModes {

        // BYTECODE-HEADER-7
        @Test
        void nonPublicInterface_read_throwsBytecodeException() {

            // The model requires an interface to be PUBLIC, so a package-private one cannot be
            // represented; read must surface this as the facade's single failure type
            // (BYTECODE-MODIFIERS-5).
            byte[] bytes =
                    rawClass(
                            ClassFile.ACC_INTERFACE | ClassFile.ACC_ABSTRACT,
                            "com/example/PackagePrivate",
                            OBJECT);

            assertThatThrownBy(() -> mapper.read(bytes)).isInstanceOf(BytecodeException.class);
        }

        // BYTECODE-HEADER-7
        @Test
        void nonPublicAnnotation_read_throwsBytecodeException() {

            byte[] bytes =
                    rawClass(
                            ClassFile.ACC_ANNOTATION
                                    | ClassFile.ACC_INTERFACE
                                    | ClassFile.ACC_ABSTRACT,
                            "com/example/PackagePrivate",
                            OBJECT,
                            "java/lang/annotation/Annotation");

            assertThatThrownBy(() -> mapper.read(bytes)).isInstanceOf(BytecodeException.class);
        }

        // BYTECODE-FACADE-2
        @Test
        void malformedBytes_read_throwsBytecodeException() {

            // Garbage that is not a class file is "malformed input"; the facade contract says it
            // must
            // throw BytecodeException, not leak a raw JDK exception.
            byte[] garbage = {(byte) 0xCA, (byte) 0xFE, 0x00, 0x01};

            assertThatThrownBy(() -> mapper.read(garbage)).isInstanceOf(BytecodeException.class);
        }
    }

    // --- the translator holds no state between calls (cross-cutting contract) ---

    @Nested
    class Statelessness {

        // BYTECODE-FACADE-4
        @Test
        void sameInstance_handlesDifferentKindsIndependently() {

            KekropInterface first =
                    (KekropInterface)
                            mapper.read(
                                    rawClass(
                                            ClassFile.ACC_PUBLIC
                                                    | ClassFile.ACC_INTERFACE
                                                    | ClassFile.ACC_ABSTRACT,
                                            "com/example/First",
                                            OBJECT));
            KekropEnum second =
                    (KekropEnum)
                            mapper.read(
                                    rawClass(
                                            ClassFile.ACC_PUBLIC
                                                    | ClassFile.ACC_ENUM
                                                    | ClassFile.ACC_FINAL
                                                    | ClassFile.ACC_SUPER,
                                            "com/example/Second",
                                            "java/lang/Enum"));

            // The second read must not be polluted by the first (no carried-over
            // name/kind/modifiers).
            assertThat(first.getQName()).isEqualTo("com.example.First");
            assertThat(second.getQName()).isEqualTo("com.example.Second");
            assertThat(second.getModifierList()).isEmpty();
        }
    }

    // --- helpers ---

    private static KekropComplexType type(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    /** Builds a header-only class with the raw Class-File API, independent of our own {@code ClassEmitter}. */
    private static byte[] rawClass(
            int access, String internalName, String superName, String... interfaces) {
        return ClassFile.of()
                .build(
                        ClassDesc.ofInternalName(internalName),
                        clb -> {
                            clb.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            clb.withFlags(access);
                            clb.withSuperclass(ClassDesc.ofInternalName(superName));
                            List<ClassDesc> implemented = new ArrayList<>();
                            for (String name : interfaces) {
                                implemented.add(ClassDesc.ofInternalName(name));
                            }
                            clb.withInterfaceSymbols(implemented);
                        });
    }

    /** The header fields of an emitted class as the raw Class-File API reader sees them. */
    private record Header(
            int access,
            String name,
            String superName,
            List<String> interfaces,
            boolean hasRecordAttribute) {}

    /** Reads the header (access, name, superclass, interfaces) the writer stamped into the bytes. */
    private static Header headerOf(byte[] bytes) {
        ClassModel model = ClassFile.of().parse(bytes);
        return new Header(
                model.flags().flagsMask(),
                model.thisClass().asInternalName(),
                model.superclass().map(ClassEntry::asInternalName).orElse(null),
                model.interfaces().stream().map(ClassEntry::asInternalName).toList(),
                model.findAttribute(Attributes.record()).isPresent());
    }

    /** Reads the class-file version the writer stamped into the bytes. */
    private static int classVersion(byte[] bytes) {
        return ClassFile.of().parse(bytes).majorVersion();
    }
}
