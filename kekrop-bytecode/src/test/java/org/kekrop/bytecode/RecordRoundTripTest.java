package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.classfile.Attributes;
import java.lang.classfile.ClassBuilder;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassSignature;
import java.lang.classfile.MethodSignature;
import java.lang.classfile.Signature;
import java.lang.classfile.attribute.RecordAttribute;
import java.lang.classfile.attribute.RecordComponentInfo;
import java.lang.classfile.attribute.SignatureAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.record.KekropRecord;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.recordcomponent.KekropRecordComponent;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.variable.KekropTypeVariable;

/**
 * {@code ClassModelVisitor.buildRecord} populates a {@link KekropRecord} with
 * its record components, backing-field exclusion, a genuinely extra {@code static} field, its
 * constructor(s), its static initializer and its methods — the same opaque-body rules {@code buildPlain}
 * already applies (BYTECODE-OPACITY-1) — and {@code ClassEmitter} re-emits all of it. Complements
 * {@code MapperAcceptanceHarnessTest}'s real-{@code javac} corpus (idempotent fixpoint + validity +
 * loadability) with the field-by-field structural assertions the module's own round-trip oracle calls
 * for (MODEL-EQUALITY-7: {@code KekropClass.equals} is qName-only).
 * <p>
 * The record host here is hand-built raw bytecode (mirroring {@code EnumConstantRoundTripTest}'s
 * {@code rawEnum} convention), not {@code javac} output — the mapper's own read/write contract is the
 * unit under test, independent of exactly which compiler produced the class.
 */
class RecordRoundTripTest {

    private static final String RECORD_INTERNAL_NAME = "com/example/Point";
    private static final String RECORD_SUPER = "java/lang/Record";

    private final BytecodeMapper mapper = new BytecodeMapper();

    @Nested
    class ReadStructure {

        // BYTECODE-RECORDS-1, BYTECODE-RECORDS-2
        @Test
        void recordComponents_areReadWithNameAndType() {

            byte[] bytes =
                    rawRecord(cw -> {
                        component(cw, "x", "I");
                        component(cw, "y", "I");
                        backingField(cw, "x", "I");
                        backingField(cw, "y", "I");
                        canonicalConstructor(cw);
                        accessor(cw, "x", "I");
                        accessor(cw, "y", "I");
                    });

            KekropRecord model = (KekropRecord) mapper.read(bytes);

            assertThat(model.getRecordComponents()).hasSize(2);
            assertThat(model.getRecordComponents().get(0).getName()).isEqualTo("x");
            assertThat(model.getRecordComponents().get(1).getName()).isEqualTo("y");
            for (KekropRecordComponent component : model.getRecordComponents()) {
                assertThat(component.getType()).isEqualTo(intType());
            }
        }

        // BYTECODE-RECORDS-3
        @Test
        void componentBackingFields_areNotDuplicatedIntoTheStaticFieldMap() {

            byte[] bytes =
                    rawRecord(cw -> {
                        component(cw, "x", "I");
                        backingField(cw, "x", "I");
                        canonicalConstructor1(cw);
                        accessor(cw, "x", "I");
                    });

            KekropRecord model = (KekropRecord) mapper.read(bytes);

            assertThat(model.getFieldMap().size()).isEqualTo(1);
            assertThat(model.getFieldMap().get("x")).isNotNull();
            assertThat(model.getStaticFieldMap().isEmpty()).isTrue();
        }

        // BYTECODE-RECORDS-3
        @Test
        void aGenuinelyExtraFieldIsReadAsAStaticField_neverAsAComponent() {

            byte[] bytes =
                    rawRecord(cw -> {
                        component(cw, "x", "I");
                        backingField(cw, "x", "I");
                        canonicalConstructor1(cw);
                        accessor(cw, "x", "I");
                        field(cw, ClassFile.ACC_STATIC, "COUNT", "I");
                    });

            KekropRecord model = (KekropRecord) mapper.read(bytes);

            assertThat(model.getStaticFieldMap().size()).isEqualTo(1);
            KekropClassField staticField = model.getStaticFieldMap().get("COUNT");
            assertThat(staticField).isNotNull();
            assertThat(staticField.getModifierList().contains(KekropModifier.STATIC)).isTrue();
        }

        // BYTECODE-OPACITY-4
        @Test
        void theCanonicalConstructorIsReadWithAnOpaqueBody() {

            byte[] bytes =
                    rawRecord(cw -> {
                        component(cw, "x", "I");
                        backingField(cw, "x", "I");
                        canonicalConstructor1(cw);
                        accessor(cw, "x", "I");
                    });

            KekropRecord model = (KekropRecord) mapper.read(bytes);

            assertThat(model.getConstructorList()).hasSize(1);
            KekropConstructor constructor = model.getConstructorList().get(0);
            assertThat(constructor.getParameterList()).hasSize(1);
        }

        // BYTECODE-RECORDS-1
        @Test
        void theStaticInitializerIsReadWhenPresent() {

            byte[] bytes =
                    rawRecord(cw -> {
                        component(cw, "x", "I");
                        backingField(cw, "x", "I");
                        canonicalConstructor1(cw);
                        accessor(cw, "x", "I");
                        field(cw, ClassFile.ACC_STATIC, "COUNT", "I");
                        staticInitializer(cw);
                    });

            KekropRecord model = (KekropRecord) mapper.read(bytes);

            assertThat(model.getStaticInitializerList()).hasSize(1);
        }

        @Test
        void aRecordWithNoStaticInitializer_readsAnEmptyList() {

            byte[] bytes =
                    rawRecord(cw -> {
                        component(cw, "x", "I");
                        backingField(cw, "x", "I");
                        canonicalConstructor1(cw);
                        accessor(cw, "x", "I");
                    });

            KekropRecord model = (KekropRecord) mapper.read(bytes);

            assertThat(model.getStaticInitializerList()).isEmpty();
        }

        // BYTECODE-RECORDS-1
        @Test
        void accessorAndExplicitMethods_areReadWithOpaqueBodies() {

            byte[] bytes =
                    rawRecord(cw -> {
                        component(cw, "x", "I");
                        backingField(cw, "x", "I");
                        canonicalConstructor1(cw);
                        accessor(cw, "x", "I");
                        explicitMethod(cw);
                    });

            KekropRecord model = (KekropRecord) mapper.read(bytes);

            assertThat(model.getDeclaredMethods()).hasSize(2);
            boolean hasDoubled = false;
            for (KekropPlainMethod method : model.getDeclaredMethods()) {
                if (method.getName().equals("doubled")) {
                    hasDoubled = true;
                    break;
                }
            }
            assertThat(hasDoubled).isTrue();
        }
    }

    @Nested
    class WriteBack {

        // BYTECODE-RECORDS-1, BYTECODE-RECORDS-2, BYTECODE-RECORDS-4
        @Test
        void aFullyPopulatedRecord_reEmitsValidAndLoadableBytecode() {

            byte[] bytes =
                    rawRecord(cw -> {
                        component(cw, "x", "I");
                        component(cw, "y", "I");
                        backingField(cw, "x", "I");
                        backingField(cw, "y", "I");
                        canonicalConstructor(cw);
                        accessor(cw, "x", "I");
                        accessor(cw, "y", "I");
                        field(cw, ClassFile.ACC_STATIC, "COUNT", "I");
                        staticInitializer(cw);
                        explicitMethod(cw);
                    });

            KekropRecord model = (KekropRecord) mapper.read(bytes);
            byte[] rewritten = mapper.write(model, WriteOptions.ofOriginalBytes(bytes));

            BytecodeAssertions.assertValid(rewritten);

            // Re-reading the re-emitted bytes must yield the same structural shape (idempotent
            // re-emit,
            // mirroring the module's own acceptance oracle at this node's own granularity).
            KekropRecord reread = (KekropRecord) mapper.read(rewritten);
            assertThat(reread.getRecordComponents()).hasSize(2);
            assertThat(reread.getStaticFieldMap().size()).isEqualTo(1);
            assertThat(reread.getConstructorList()).hasSize(1);
            assertThat(reread.getStaticInitializerList()).hasSize(1);
        }

        // BYTECODE-RECORDS-1
        @Test
        void aRecordWithNoComponents_isWrittenWithAnEmptyRecordAttribute_soItReadsBackAsARecord() {

            KekropRecord model =
                    new org.kekrop.model.ast.class_.record.KekropRecordBuilder("com.example.Empty")
                            .withAccessLevel(org.kekrop.model.ast.modifier.AccessLevel.PUBLIC)
                            .build();

            byte[] bytes = mapper.write(model);

            BytecodeAssertions.assertValid(bytes);
            // The Record attribute is what marks a record: it is there, with no components, and the
            // class reads
            // back as a record (the old writer omitted the attribute, so Class.isRecord() was
            // false).
            java.lang.classfile.attribute.RecordAttribute attribute =
                    java.lang.classfile.ClassFile.of()
                            .parse(bytes)
                            .findAttribute(java.lang.classfile.Attributes.record())
                            .orElseThrow();
            assertThat(attribute.components()).isEmpty();
            assertThat(mapper.read(bytes)).isInstanceOf(KekropRecord.class);
        }

        // BYTECODE-OPACITY-6
        @Test
        void writingAFromScratchRecordModel_withNoOriginalBytes_failsFastOnItsOpaqueConstructor() {

            // Mirrors the plain-class contract (BYTECODE-OPACITY-5): the plain write(model)
            // overload cannot
            // reconstruct an opaque body, so it must fail fast rather than silently drop it — a
            // record's
            // canonical constructor is opaque exactly like a plain class's, once read from
            // bytecode.
            byte[] bytes =
                    rawRecord(cw -> {
                        component(cw, "x", "I");
                        backingField(cw, "x", "I");
                        canonicalConstructor1(cw);
                        accessor(cw, "x", "I");
                    });
            KekropRecord model = (KekropRecord) mapper.read(bytes);

            assertThatThrownBy(() -> mapper.write(model)).isInstanceOf(BytecodeException.class);
        }
    }

    /**
     * The backing-field/static-field split must never
     * discriminate by name alone (the enum {@code $VALUES} precedent) — every case here is hand-built raw
     * bytecode a real {@code javac} could never produce, exercising exactly the discrimination the review
     * finding named.
     */
    @Nested
    class FieldSplitValidation {

        // BYTECODE-RECORDS-3
        @Test
        void aStaticFieldNamedLikeAComponent_isNeverMisreadAsItsBackingField() {

            // A static field can never be a backing field, regardless of name (decision: "never
            // discriminate by name alone") — but the model's own JLS 8.10.3 name-collision guard
            // (KekropRecordBuilder#withStaticField) then refuses the collision
            // outright rather than silently accepting two same-named fields. Either way, this is
            // never
            // silently misclassified as the component's backing field.
            byte[] bytes =
                    rawRecord(cw -> {
                        component(cw, "x", "I");
                        backingField(cw, "x", "I");
                        canonicalConstructor1(cw);
                        accessor(cw, "x", "I");
                        // A second field, also named "x", but static and of a different descriptor
                        // — legal at the
                        // raw class-file level (uniqueness is by name+descriptor), never producible
                        // by javac from
                        // valid source.
                        field(cw, ClassFile.ACC_STATIC, "x", "Ljava/lang/String;");
                    });

            assertThatThrownBy(() -> mapper.read(bytes))
                    .isInstanceOf(BytecodeException.class)
                    .hasMessageContaining("x");
        }

        // BYTECODE-RECORDS-3
        @Test
        void anInstanceFieldNotMatchingAnyComponent_failsFastRatherThanBeingDropped() {

            byte[] bytes =
                    rawRecord(cw -> {
                        component(cw, "x", "I");
                        backingField(cw, "x", "I");
                        canonicalConstructor1(cw);
                        accessor(cw, "x", "I");
                        // "y" is an instance field with no corresponding component at all.
                        field(cw, ClassFile.ACC_PRIVATE | ClassFile.ACC_FINAL, "y", "I");
                    });

            assertThatThrownBy(() -> mapper.read(bytes))
                    .isInstanceOf(BytecodeException.class)
                    .hasMessageContaining("y")
                    .hasMessageContaining("does not correspond to any record component");
        }

        // BYTECODE-RECORDS-3
        @Test
        void anInstanceFieldMatchingByNameButNotByDescriptor_failsFast() {

            byte[] bytes =
                    rawRecord(cw -> {
                        component(cw, "x", "I");
                        // Same name as the component, but a different descriptor — never a
                        // legitimate backing
                        // field, regardless of the name match.
                        backingField(cw, "x", "Ljava/lang/String;");
                        canonicalConstructor1(cw);
                        accessor(cw, "x", "I");
                    });

            assertThatThrownBy(() -> mapper.read(bytes))
                    .isInstanceOf(BytecodeException.class)
                    .hasMessageContaining("x")
                    .hasMessageContaining("type does not match");
        }

        // BYTECODE-RECORDS-3
        @Test
        void anInstanceFieldMatchingByNameAndDescriptorButNotPrivateFinal_failsFast() {

            byte[] bytes =
                    rawRecord(cw -> {
                        component(cw, "x", "I");
                        // Matches the component by name and descriptor, but is `public final`, not
                        // `private
                        // final` — still not a legitimate backing field.
                        field(cw, ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL, "x", "I");
                        canonicalConstructor1(cw);
                        accessor(cw, "x", "I");
                    });

            assertThatThrownBy(() -> mapper.read(bytes))
                    .isInstanceOf(BytecodeException.class)
                    .hasMessageContaining("x")
                    .hasMessageContaining("private final");
        }

        // BYTECODE-RECORDS-3
        @Test
        void aPrivateButNonFinalInstanceFieldMatchingAComponent_failsFast() {

            byte[] bytes =
                    rawRecord(cw -> {
                        component(cw, "x", "I");
                        // private, but not final.
                        field(cw, ClassFile.ACC_PRIVATE, "x", "I");
                        canonicalConstructor1(cw);
                        accessor(cw, "x", "I");
                    });

            assertThatThrownBy(() -> mapper.read(bytes))
                    .isInstanceOf(BytecodeException.class)
                    .hasMessageContaining("x")
                    .hasMessageContaining("private final");
        }
    }

    /**
     * The record's own type parameters: the class {@code Signature} is read for the formal parameters, a
     * component typed by the record's own type variable resolves against that scope, and the class
     * {@code Signature} is written back (and omitted for a non-generic record).
     */
    @Nested
    class GenericRecord {

        // BYTECODE-RECORDS-5, BYTECODE-RECORDS-6
        @Test
        void
                aGenericRecord_readsItsTypeParameterAndVariableTypedComponent_andWritesTheClassSignatureBack() {

            byte[] bytes = rawGenericRecord();

            KekropRecord model = (KekropRecord) mapper.read(bytes);

            assertThat(model.getTypeParameterList()).hasSize(1);
            assertThat(model.getTypeParameterList().get(0).getName()).isEqualTo("T");
            assertThat(model.getRecordComponents()).hasSize(1);
            KekropType componentType = model.getRecordComponents().get(0).getType();
            assertThat(componentType).isInstanceOf(KekropTypeVariable.class);
            assertThat(((KekropTypeVariable) componentType).getParameter().getName())
                    .isEqualTo("T");

            byte[] rewritten = mapper.write(model, WriteOptions.ofOriginalBytes(bytes));

            BytecodeAssertions.assertValid(rewritten);
            assertThat(classSignatureOf(rewritten))
                    .isEqualTo("<T:Ljava/lang/Object;>Ljava/lang/Record;");
        }

        // BYTECODE-RECORDS-5
        @Test
        void aNonGenericRecord_writesNoClassSignature() {

            byte[] bytes =
                    rawRecord(cw -> {
                        component(cw, "x", "I");
                        backingField(cw, "x", "I");
                        canonicalConstructor1(cw);
                        accessor(cw, "x", "I");
                    });
            KekropRecord model = (KekropRecord) mapper.read(bytes);

            byte[] rewritten = mapper.write(model, WriteOptions.ofOriginalBytes(bytes));

            assertThat(classSignatureOf(rewritten)).isNull();
        }
    }

    // === helpers
    // ====================================================================================

    /** The class-level {@code Signature} attribute of the bytes ({@code null} when absent). */
    private static String classSignatureOf(byte[] bytes) {
        return ClassFile.of()
                .parse(bytes)
                .findAttribute(Attributes.signature())
                .map(attribute -> attribute.signature().stringValue())
                .orElse(null);
    }

    /** The class under construction plus the record components declared so far (one {@code Record} attribute). */
    private static final class RecordHost {
        final ClassBuilder builder;
        final List<RecordComponentInfo> components = new ArrayList<>();

        RecordHost(ClassBuilder builder) {
            this.builder = builder;
        }
    }

    private static final ClassDesc RECORD_SELF = ClassDesc.ofInternalName(RECORD_INTERNAL_NAME);
    private static final ClassDesc RECORD_PARENT = ClassDesc.ofInternalName(RECORD_SUPER);

    /** {@code record Box<T>(T value)}: class Signature, a T-typed component, backing field and accessor. */
    private static byte[] rawGenericRecord() {
        return ClassFile.of()
                .build(
                        RECORD_SELF,
                        clb -> {
                            clb.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            clb.withFlags(
                                    ClassFile.ACC_PUBLIC
                                            | ClassFile.ACC_FINAL
                                            | ClassFile.ACC_SUPER);
                            clb.withSuperclass(RECORD_PARENT);
                            clb.with(
                                    SignatureAttribute.of(
                                            ClassSignature.parseFrom(
                                                    "<T:Ljava/lang/Object;>Ljava/lang/Record;")));
                            clb.with(
                                    RecordAttribute.of(
                                            RecordComponentInfo.of(
                                                    "value",
                                                    ConstantDescs.CD_Object,
                                                    SignatureAttribute.of(
                                                            Signature.parseFrom("TT;")))));
                            clb.withField(
                                    "value",
                                    ConstantDescs.CD_Object,
                                    fb -> {
                                        fb.withFlags(ClassFile.ACC_PRIVATE | ClassFile.ACC_FINAL);
                                        fb.with(SignatureAttribute.of(Signature.parseFrom("TT;")));
                                    });
                            clb.withMethodBody(
                                    "<init>",
                                    MethodTypeDesc.of(
                                            ConstantDescs.CD_void, ConstantDescs.CD_Object),
                                    ClassFile.ACC_PUBLIC,
                                    cob ->
                                            cob.aload(0)
                                                    .invokespecial(
                                                            RECORD_PARENT,
                                                            "<init>",
                                                            ConstantDescs.MTD_void)
                                                    .aload(0)
                                                    .aload(1)
                                                    .putfield(
                                                            RECORD_SELF,
                                                            "value",
                                                            ConstantDescs.CD_Object)
                                                    .return_());
                            clb.withMethod(
                                    "value",
                                    MethodTypeDesc.of(ConstantDescs.CD_Object),
                                    ClassFile.ACC_PUBLIC,
                                    mb -> {
                                        mb.with(
                                                SignatureAttribute.of(
                                                        MethodSignature.parseFrom("()TT;")));
                                        mb.withCode(cob ->
                                                cob.aload(0)
                                                        .getfield(
                                                                RECORD_SELF,
                                                                "value",
                                                                ConstantDescs.CD_Object)
                                                        .areturn());
                                    });
                        });
    }

    private static org.kekrop.model.ast.type.KekropType intType() {
        return new org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder()
                .withType(org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum.INT)
                .build();
    }

    private static void component(RecordHost cw, String name, String descriptor) {
        cw.components.add(RecordComponentInfo.of(name, ClassDesc.ofDescriptor(descriptor)));
    }

    private static void backingField(RecordHost cw, String name, String descriptor) {
        field(cw, ClassFile.ACC_PRIVATE | ClassFile.ACC_FINAL, name, descriptor);
    }

    private static void field(RecordHost cw, int flags, String name, String descriptor) {
        cw.builder.withField(name, ClassDesc.ofDescriptor(descriptor), flags);
    }

    /** A two-component (x, y) canonical constructor {@code (II)V}. */
    private static void canonicalConstructor(RecordHost cw) {
        cw.builder.withMethodBody(
                "<init>",
                MethodTypeDesc.of(
                        ConstantDescs.CD_void, ConstantDescs.CD_int, ConstantDescs.CD_int),
                ClassFile.ACC_PUBLIC,
                cob ->
                        cob.aload(0)
                                .invokespecial(RECORD_PARENT, "<init>", ConstantDescs.MTD_void)
                                .aload(0)
                                .iload(1)
                                .putfield(RECORD_SELF, "x", ConstantDescs.CD_int)
                                .aload(0)
                                .iload(2)
                                .putfield(RECORD_SELF, "y", ConstantDescs.CD_int)
                                .return_());
    }

    /** A one-component (x) canonical constructor {@code (I)V}. */
    private static void canonicalConstructor1(RecordHost cw) {
        cw.builder.withMethodBody(
                "<init>",
                MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_int),
                ClassFile.ACC_PUBLIC,
                cob ->
                        cob.aload(0)
                                .invokespecial(RECORD_PARENT, "<init>", ConstantDescs.MTD_void)
                                .aload(0)
                                .iload(1)
                                .putfield(RECORD_SELF, "x", ConstantDescs.CD_int)
                                .return_());
    }

    private static void accessor(RecordHost cw, String name, String descriptor) {
        cw.builder.withMethodBody(
                name,
                MethodTypeDesc.ofDescriptor("()" + descriptor),
                ClassFile.ACC_PUBLIC,
                cob ->
                        cob.aload(0)
                                .getfield(RECORD_SELF, name, ClassDesc.ofDescriptor(descriptor))
                                .ireturn());
    }

    /** An extra explicit method {@code int doubled()}, unrelated to any component. */
    private static void explicitMethod(RecordHost cw) {
        cw.builder.withMethodBody(
                "doubled",
                MethodTypeDesc.of(ConstantDescs.CD_int),
                ClassFile.ACC_PUBLIC,
                cob ->
                        cob.aload(0)
                                .getfield(RECORD_SELF, "x", ConstantDescs.CD_int)
                                .iconst_2()
                                .imul()
                                .ireturn());
    }

    /** A static initializer setting {@code COUNT = 1} — a non-constant assignment, so it stays opaque. */
    private static void staticInitializer(RecordHost cw) {
        cw.builder.withMethodBody(
                "<clinit>",
                MethodTypeDesc.of(ConstantDescs.CD_void),
                ClassFile.ACC_STATIC,
                cob ->
                        cob.iconst_1()
                                .putstatic(RECORD_SELF, "COUNT", ConstantDescs.CD_int)
                                .return_());
    }

    /** A minimal raw record host — header plus whatever {@code body} declares. */
    private static byte[] rawRecord(Consumer<RecordHost> body) {
        return ClassFile.of()
                .build(
                        RECORD_SELF,
                        clb -> {
                            clb.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            clb.withFlags(
                                    ClassFile.ACC_PUBLIC
                                            | ClassFile.ACC_FINAL
                                            | ClassFile.ACC_SUPER);
                            clb.withSuperclass(RECORD_PARENT);
                            RecordHost host = new RecordHost(clb);
                            body.accept(host);
                            clb.with(RecordAttribute.of(host.components));
                        });
    }
}
