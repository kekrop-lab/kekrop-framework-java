package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.classfile.ClassBuilder;
import java.lang.classfile.ClassFile;
import java.lang.classfile.attribute.ConstantValueAttribute;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.enum_.KekropEnum;
import org.kekrop.model.ast.class_.enum_.KekropEnumConstant;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.interface_.KekropInterfaceBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * The read path populates {@link KekropEnum#getEnumConstantList()} from the
 * fields {@code ClassModelVisitor} already collects, distinguishing a real constant from the synthetic
 * {@code $VALUES} backing array by the per-field {@code ACC_ENUM} flag — never by matching its
 * compiler-chosen name — and preserving ordinal order. A user-declared {@code static final} field
 * carries no {@code ACC_ENUM} and must surface as ordinary state, never as a constant. See
 * BYTECODE-ENUMS-3 to BYTECODE-ENUMS-5 for the design record (which route is taken to read the
 * flag, and why).
 * <p>
 * <strong>Write-side guard.</strong> {@code ClassEmitter#emitFields} still has no
 * write-side enum/interface field or constant emitter (the {@code KekropPlainClass}
 * {@code withField}-confirmed carrier, BYTECODE-FIELDS-1, is the only one it serves). Without the guard a
 * model carrying fields/constants on either kind silently lost them on write — a structurally valid but
 * semantically wrong class, colliding with this module's "no partial output on failure"
 * decision (BYTECODE-FACADE-3). {@link WriteGuard} below enforces instead: a
 * fail-fast {@code BytecodeException}, never a silent drop, whenever such a model is asked to write data
 * this translator cannot serialise — while a {@link KekropEnum}/{@link KekropInterface} carrying neither
 * still writes exactly as before (the guard is on the DATA, never merely on the class's kind).
 */
class EnumConstantRoundTripTest {

    private static final String ENUM_INTERNAL_NAME = "com/example/Color";
    private static final String ENUM_DESCRIPTOR = "Lcom/example/Color;";
    private static final String ENUM_SUPER = "java/lang/Enum";

    private final BytecodeMapper mapper = new BytecodeMapper();

    @Nested
    class ConstantDetection {

        // BYTECODE-ENUMS-1
        @Test
        void realConstants_areReadInOrdinalOrder() {

            byte[] bytes =
                    rawEnum(cw -> {
                        constantField(cw, "RED");
                        constantField(cw, "GREEN");
                        constantField(cw, "BLUE");
                        valuesField(cw);
                    });

            KekropEnum model = (KekropEnum) mapper.read(bytes);

            assertThat(names(model)).containsExactly("RED", "GREEN", "BLUE");
        }

        // BYTECODE-ENUMS-4
        @Test
        void valuesBackingArray_isNeverReadAsAConstantOrAsAField() {

            byte[] bytes =
                    rawEnum(cw -> {
                        constantField(cw, "RED");
                        valuesField(cw);
                    });

            KekropEnum model = (KekropEnum) mapper.read(bytes);

            assertThat(names(model)).containsExactly("RED");
            assertThat(model.getFieldMap().get("$VALUES")).isNull();
            assertThat(model.getFieldMap().size()).isZero();
        }

        // BYTECODE-ENUMS-1, BYTECODE-ENUMS-4
        @Test
        void userDeclaredStaticFinalField_isReadAsAnOrdinaryFieldNotAConstant() {

            byte[] bytes =
                    rawEnum(cw -> {
                        constantField(cw, "RED");
                        valuesField(cw);
                        // ACC_ENUM absent: ordinary user state, not a constant — must not be
                        // mistaken for one
                        // merely because it is also static final (requirement 3).
                        field(
                                cw,
                                ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC | ClassFile.ACC_FINAL,
                                "DEFAULT_LABEL",
                                "Ljava/lang/String;",
                                "n/a");
                    });

            KekropEnum model = (KekropEnum) mapper.read(bytes);

            assertThat(names(model)).containsExactly("RED");
            KekropClassField field = model.getFieldMap().get("DEFAULT_LABEL");
            assertThat(field).isNotNull();
            assertThat(field.getModifierList().getAccessLevel()).isEqualTo(AccessLevel.PUBLIC);
        }

        // BYTECODE-ENUMS-3
        @Test
        void
                constantWithAClassBody_isStillRecognizedByItsFlagDespiteTheAnonymousSubclassDescriptor() {

            // javac types a constant-with-body field ("SOME_CONSTANT { ... }") as its own anonymous
            // subclass (Color$1), never as the enum type itself — the shape that already bit the
            // earlier
            // isEnum() check. ACC_ENUM is set regardless of the field's descriptor, so flag-based
            // detection must not be fooled by it.
            byte[] bytes =
                    rawEnum(cw -> {
                        field(
                                cw,
                                ClassFile.ACC_PUBLIC
                                        | ClassFile.ACC_STATIC
                                        | ClassFile.ACC_FINAL
                                        | ClassFile.ACC_ENUM,
                                "WITH_BODY",
                                "Lcom/example/Color$1;",
                                null);
                        constantField(cw, "PLAIN");
                        valuesField(cw);
                    });

            KekropEnum model = (KekropEnum) mapper.read(bytes);

            assertThat(names(model)).containsExactly("WITH_BODY", "PLAIN");
        }

        // BYTECODE-ENUMS-1
        @Test
        void enumWithNoConstants_readsAnEmptyConstantList() {

            byte[] bytes = rawEnum(cw -> {});

            KekropEnum model = (KekropEnum) mapper.read(bytes);

            assertThat(model.getEnumConstantList()).isEmpty();
            assertThat(model.getFieldMap().size()).isZero();
        }
    }

    /**
     * A model carrying data {@code ClassEmitter} cannot serialise fails
     * fast with {@link BytecodeException} instead of silently emitting a structurally valid but
     * semantically wrong class (this module's "no partial output on failure" decision). The
     * guard fires on the DATA — a populated field map or enum-constant list — never merely on the
     * class's kind: an enum/interface carrying neither still writes unchanged.
     */
    @Nested
    class WriteGuard {

        // BYTECODE-ENUMS-6, BYTECODE-FACADE-2
        @Test
        void writingAnEnumModelWithConstants_failsFastInsteadOfSilentlyDroppingThem() {

            byte[] bytes =
                    rawEnum(cw -> {
                        constantField(cw, "RED");
                        valuesField(cw);
                    });
            KekropEnum model = (KekropEnum) mapper.read(bytes);
            assertThat(model.getEnumConstantList()).hasSize(1);

            assertThatThrownBy(() -> mapper.write(model))
                    .isInstanceOf(BytecodeException.class)
                    .hasMessageContaining("com.example.Color")
                    .hasMessageContaining("0 field(s)")
                    .hasMessageContaining("1 enum constant(s)");
        }

        // BYTECODE-ENUMS-6
        @Test
        void writingAnEnumModelWithOnlyAnOrdinaryField_alsoFailsFast() {

            // No ACC_ENUM anywhere: the enum-constant list is empty, but the field map is not — the
            // guard must key off EITHER non-empty collection, not just the constant list.
            byte[] bytes =
                    rawEnum(cw ->
                            field(
                                    cw,
                                    ClassFile.ACC_PUBLIC
                                            | ClassFile.ACC_STATIC
                                            | ClassFile.ACC_FINAL,
                                    "DEFAULT_LABEL",
                                    "Ljava/lang/String;",
                                    "n/a"));
            KekropEnum model = (KekropEnum) mapper.read(bytes);
            assertThat(model.getEnumConstantList()).isEmpty();
            assertThat(model.getFieldMap().size()).isEqualTo(1);

            assertThatThrownBy(() -> mapper.write(model)).isInstanceOf(BytecodeException.class);
        }

        // BYTECODE-ENUMS-7
        @Test
        void writingAnEnumModelCarryingNeitherFieldsNorConstants_stillWritesExactlyAsBefore() {

            // The guard is on the DATA, never merely on "the model is an enum" — an enum with no
            // fields
            // and no constants must not be refused.
            byte[] bytes = rawEnum(cw -> {});
            KekropEnum model = (KekropEnum) mapper.read(bytes);
            assertThat(model.getEnumConstantList()).isEmpty();
            assertThat(model.getFieldMap().size()).isZero();

            BytecodeAssertions.assertValid(mapper.write(model));
        }

        // BYTECODE-ENUMS-6
        @Test
        void writingAnInterfaceModelWithFields_failsFast() {

            // KekropInterfaceBuilder has always accepted fields (constants) even though the read
            // side
            // never populates them and the write side has never emitted them — the same latent
            // hazard
            // the enum case makes live, reachable today by anyone hand-building the model.
            KekropClassField constant =
                    new KekropClassFieldBuilder("MAX", prim(SimpleTypeEnum.INT))
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .build();
            KekropInterface model =
                    new KekropInterfaceBuilder("com.example.Limits")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withField(constant)
                            .build();

            assertThatThrownBy(() -> mapper.write(model))
                    .isInstanceOf(BytecodeException.class)
                    .hasMessageContaining("com.example.Limits")
                    .hasMessageContaining("1 field(s)");
        }

        // BYTECODE-ENUMS-7
        @Test
        void writingAnInterfaceModelWithNoFields_stillWritesExactlyAsBefore() {

            KekropInterface model =
                    new KekropInterfaceBuilder("com.example.Marker")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .build();

            BytecodeAssertions.assertValid(mapper.write(model));
        }

        private static KekropType prim(SimpleTypeEnum kind) {
            return new KekropSimpleTypeBuilder().withType(kind).build();
        }
    }

    // === helpers
    // ====================================================================================

    private static List<String> names(KekropEnum model) {
        List<String> names = new ArrayList<>();
        for (KekropEnumConstant constant : model.getEnumConstantList()) {
            names.add(constant.getName());
        }
        return names;
    }

    private static void constantField(ClassBuilder cw, String name) {
        field(
                cw,
                ClassFile.ACC_PUBLIC
                        | ClassFile.ACC_STATIC
                        | ClassFile.ACC_FINAL
                        | ClassFile.ACC_ENUM,
                name,
                ENUM_DESCRIPTOR,
                null);
    }

    private static void valuesField(ClassBuilder cw) {
        field(
                cw,
                ClassFile.ACC_PRIVATE
                        | ClassFile.ACC_STATIC
                        | ClassFile.ACC_FINAL
                        | ClassFile.ACC_SYNTHETIC,
                "$VALUES",
                "[" + ENUM_DESCRIPTOR,
                null);
    }

    /** Declares one raw field; a non-null {@code constant} becomes its {@code ConstantValue}. */
    private static void field(
            ClassBuilder cw, int flags, String name, String descriptor, String constant) {
        cw.withField(
                name,
                ClassDesc.ofDescriptor(descriptor),
                fb -> {
                    fb.withFlags(flags);
                    if (constant != null) {
                        fb.with(ConstantValueAttribute.of(constant));
                    }
                });
    }

    /** A minimal raw enum host — header plus whatever fields {@code body} declares, no methods. */
    private static byte[] rawEnum(Consumer<ClassBuilder> body) {
        return ClassFile.of()
                .build(
                        ClassDesc.ofInternalName(ENUM_INTERNAL_NAME),
                        cw -> {
                            cw.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            cw.withFlags(
                                    ClassFile.ACC_PUBLIC
                                            | ClassFile.ACC_FINAL
                                            | ClassFile.ACC_ENUM
                                            | ClassFile.ACC_SUPER);
                            cw.withSuperclass(ClassDesc.ofInternalName(ENUM_SUPER));
                            body.accept(cw);
                        });
    }
}
