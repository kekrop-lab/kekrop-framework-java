package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.attribute.PermittedSubclassesAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.interface_.KekropInterfaceBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

/**
 * Specification (BYTECODE-SEALING-2) for the <em>sealed type</em>
 * round-trip through the {@link BytecodeMapper} facade: a sealed class's {@code PermittedSubclasses}
 * attribute and its derived {@code SEALED} modifier survive {@code read(write(model))}, and the same
 * construct in raw bytecode is read and re-emitted valid.
 * <p>
 * <strong>The rules this suite pins (BYTECODE-SEALING-2).</strong>
 * <ul>
 *   <li><strong>{@code SEALED} is a derived modifier.</strong> Neither {@code SEALED} nor
 *       {@code NON_SEALED} has an {@code access} bit. In bytecode a sealed type is marked ONLY by the
 *       presence of the {@code PermittedSubclasses} attribute, so on read {@code SEALED} is added iff
 *       that attribute is present (and the permitted list is populated). The two are coupled, mirroring
 *       {@code KekropClassBuilder.validate()} which rejects {@code SEALED} with an empty list and a
 *       non-empty list without {@code SEALED}.</li>
 *   <li><strong>{@code NON_SEALED} is dropped on read.</strong> A {@code non-sealed} type carries no
 *       bytecode marker at all (byte-identical to a plain class), so it is not reconstructible and a
 *       model carrying it round-trips to an empty modifier set — an accepted source-only loss.</li>
 * </ul>
 * <p>
 * <strong>Carriers: plain class and interface.</strong> BYTECODE-SEALING-2 names {@code KekropPlainClass} and
 * {@code KekropInterface} as carriers, and both are exercised here. A sealed interface
 * ({@code sealed interface X permits ...}) is the canonical use of sealed types; representing it required
 * widening {@code KekropInterfaceBuilder} to admit {@code SEALED}/{@code NON_SEALED} (its per-kind
 * whitelist had allowed only {@code ABSTRACT}/{@code STRICTFP}), with the sealed/permitted coupling still
 * owned by the base {@code KekropClassBuilder.validate()}. Enum / annotation / record cannot be sealed and
 * carry no permits.
 * <p>
 * <strong>The oracle is asserted field-by-field, per BYTECODE-SEALING-2.</strong> {@code getPermittedSubclassList()}
 * (a {@code List<KekropComplexType>}, compared by {@code KekropComplexType.equals}) and the presence of
 * {@code SEALED} in {@code getModifierList()}; the class header otherwise stays field-by-field
 * ({@code KekropClass.equals} is qName-only — header-test caveat). Every emitted {@code byte[]} passes the JDK verifier through
 * {@link BytecodeAssertions} ({@code AGENTS.md} Part 2 §1).
 * <p>
 * <strong>Sealed-type support is implemented.</strong> {@code ClassModelVisitor} reads the {@code PermittedSubclasses}
 * attribute's names and derives {@code SEALED} in the plain/interface build paths, and {@code ClassEmitter}
 * emits the {@code PermittedSubclasses} attribute on write, so this suite passes.
 */
class ClassPermittedSubclassRoundTripTest {

    private final BytecodeMapper mapper = new BytecodeMapper();

    // --- read(write(model)): emit a hand-built sealed model, verify the bytes, read it back
    // ----------

    @Nested
    class EmitThenRead {

        // BYTECODE-SEALING-4
        @Test
        void sealedPlainClass_withSinglePermittedSubclass_roundTrips() {

            KekropPlainClass model =
                    new KekropPlainClassBuilder("com.example.Shape")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withModifier(KekropModifier.SEALED)
                            .withPermittedSubclass(type("com.example.Circle"))
                            .build();

            KekropPlainClass result = (KekropPlainClass) emitReadBack(model);

            assertThat(result.getModifierList().getAccessLevel()).isEqualTo(AccessLevel.PUBLIC);
            // SEALED has no access bit; it must be derived back from the PermittedSubclasses
            // attribute.
            assertThat(result.getModifierList()).containsExactly(KekropModifier.SEALED);
            assertThat(result.getPermittedSubclassList())
                    .containsExactly(type("com.example.Circle"));
        }

        @Test
        void sealedPlainClass_withMultiplePermittedSubclasses_roundTripsInOrder() {

            KekropPlainClass model =
                    new KekropPlainClassBuilder("com.example.Shape")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withModifier(KekropModifier.SEALED)
                            .withPermittedSubclass(type("com.example.Circle"))
                            .withPermittedSubclass(type("com.example.Square"))
                            .withPermittedSubclass(type("com.example.Triangle"))
                            .build();

            KekropPlainClass result = (KekropPlainClass) emitReadBack(model);

            assertThat(result.getModifierList()).containsExactly(KekropModifier.SEALED);
            assertThat(result.getPermittedSubclassList())
                    .containsExactly(
                            type("com.example.Circle"),
                            type("com.example.Square"),
                            type("com.example.Triangle"));
        }

        @Test
        void sealedPlainClass_withSuperclassAndInterface_keepsHeaderAndPermittedSubclasses() {

            KekropPlainClass model =
                    new KekropPlainClassBuilder("com.example.Expr")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withModifier(KekropModifier.ABSTRACT)
                            .withModifier(KekropModifier.SEALED)
                            .withSuperClass(type("com.example.Node"))
                            .withInterface(type("com.example.Visitable"))
                            .withPermittedSubclass(type("com.example.Literal"))
                            .build();

            KekropPlainClass result = (KekropPlainClass) emitReadBack(model);

            // The sealing must not perturb the rest of the header (BYTECODE-SEALING-2 is additive
            // to
            // BYTECODE-HEADER-1/BYTECODE-MODIFIERS-1).
            assertThat(result.getSuperClassType()).isEqualTo(type("com.example.Node"));
            assertThat(result.getInterfaceList()).containsExactly(type("com.example.Visitable"));
            assertThat(result.getModifierList())
                    .containsExactlyInAnyOrder(KekropModifier.ABSTRACT, KekropModifier.SEALED);
            assertThat(result.getPermittedSubclassList())
                    .containsExactly(type("com.example.Literal"));
        }

        // BYTECODE-SEALING-3
        @Test
        void nonSealedPlainClass_dropsNonSealedModifier() {

            // NON_SEALED has no bytecode marker (BYTECODE-SEALING-2): a model carrying it
            // round-trips to an
            // empty modifier set, and no PermittedSubclasses attribute is produced.
            KekropPlainClass model =
                    new KekropPlainClassBuilder("com.example.Leaf")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withModifier(KekropModifier.NON_SEALED)
                            .build();

            KekropPlainClass result = (KekropPlainClass) emitReadBack(model);

            assertThat(result.getModifierList()).doesNotContain(KekropModifier.NON_SEALED);
            assertThat(result.getModifierList()).isEmpty();
            assertThat(result.getPermittedSubclassList()).isEmpty();
        }

        @Test
        void plainClassWithoutSealing_yieldsNoSealedModifierAndNoPermittedSubclasses() {

            // Control: a non-sealed class must NOT spuriously gain SEALED or permitted subclasses.
            KekropPlainClass model =
                    new KekropPlainClassBuilder("com.example.Plain")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .build();

            KekropPlainClass result = (KekropPlainClass) emitReadBack(model);

            assertThat(result.getModifierList()).doesNotContain(KekropModifier.SEALED);
            assertThat(result.getPermittedSubclassList()).isEmpty();
        }

        // BYTECODE-SEALING-4
        @Test
        void sealedInterface_withPermittedSubclasses_roundTrips() {

            KekropInterface model =
                    new KekropInterfaceBuilder("com.example.Shape")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withModifier(KekropModifier.SEALED)
                            .withPermittedSubclass(type("com.example.Circle"))
                            .withPermittedSubclass(type("com.example.Square"))
                            .build();

            KekropInterface result = (KekropInterface) emitReadBack(model);

            // The implied ACC_ABSTRACT of the interface kind is dropped (BYTECODE-MODIFIERS-5);
            // SEALED is the
            // only surviving modifier and is derived from the PermittedSubclasses attribute
            // (BYTECODE-SEALING-2).
            assertThat(result.getModifierList()).containsExactly(KekropModifier.SEALED);
            assertThat(result.getPermittedSubclassList())
                    .containsExactly(type("com.example.Circle"), type("com.example.Square"));
        }

        /** Emits the model, asserts the bytes pass {@link BytecodeAssertions}, then reads them back. */
        private KekropClass<?> emitReadBack(KekropClass<?> model) {
            byte[] bytes = mapper.write(model);
            BytecodeAssertions.assertValid(bytes);
            return mapper.read(bytes);
        }
    }

    // --- write(read(bytes)): read javac-shaped sealed input, verify the model and re-emitted bytes
    // ---

    @Nested
    class ReadThenEmit {

        @Test
        void permittedSubclasses_fromRawBytecode_deriveSealedModifier() {

            byte[] bytes = sealedClass("com/example/Shape", "com/example/Circle");

            KekropPlainClass model = (KekropPlainClass) mapper.read(bytes);

            // The PermittedSubclasses attribute is the sole bytecode source of SEALED
            // (BYTECODE-SEALING-2).
            assertThat(model.getModifierList()).contains(KekropModifier.SEALED);
            assertThat(model.getPermittedSubclassList())
                    .containsExactly(type("com.example.Circle"));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void permittedSubclasses_multiple_fromRawBytecode_preserveOrder() {

            byte[] bytes =
                    sealedClass(
                            "com/example/Shape",
                            "com/example/Circle",
                            "com/example/Square",
                            "com/example/Triangle");

            KekropPlainClass model = (KekropPlainClass) mapper.read(bytes);

            assertThat(model.getModifierList()).contains(KekropModifier.SEALED);
            assertThat(model.getPermittedSubclassList())
                    .containsExactly(
                            type("com.example.Circle"),
                            type("com.example.Square"),
                            type("com.example.Triangle"));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void permittedSubclasses_onInterface_fromRawBytecode_deriveSealedModifier() {

            byte[] bytes =
                    sealedInterface(
                            "com/example/Shape", "com/example/Circle", "com/example/Square");

            KekropInterface model = (KekropInterface) mapper.read(bytes);

            assertThat(model.getModifierList()).contains(KekropModifier.SEALED);
            assertThat(model.getPermittedSubclassList())
                    .containsExactly(type("com.example.Circle"), type("com.example.Square"));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void classWithoutPermittedSubclasses_fromRawBytecode_hasNoSealedModifier() {

            // Control on the read side: absence of the attribute must yield no SEALED modifier.
            byte[] bytes = plainClass("com/example/Plain");

            KekropPlainClass model = (KekropPlainClass) mapper.read(bytes);

            assertThat(model.getModifierList()).doesNotContain(KekropModifier.SEALED);
            assertThat(model.getPermittedSubclassList()).isEmpty();
            BytecodeAssertions.assertValid(mapper.write(model));
        }
    }

    // --- bytecode-shape guarantees of the write direction
    // --------------------------------------------

    @Nested
    class EmittedBytecodeShape {

        // BYTECODE-SEALING-1, BYTECODE-SEALING-4
        @Test
        void sealedClass_emittedBytecode_isNotFinalAndCarriesPermittedSubclasses() {

            KekropPlainClass model =
                    new KekropPlainClassBuilder("com.example.Shape")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withModifier(KekropModifier.SEALED)
                            .withPermittedSubclass(type("com.example.Circle"))
                            .withPermittedSubclass(type("com.example.Square"))
                            .build();

            byte[] bytes = mapper.write(model);

            BytecodeAssertions.assertValid(bytes);
            // A sealed type MUST NOT be final (ClassFile.verify would reject the combination), and
            // the
            // permitted names must be present in the attribute independently of our own reader.
            assertThat(isFinal(bytes)).as("sealed class must not be ACC_FINAL").isFalse();
            assertThat(permittedSubclassesOf(bytes))
                    .containsExactly("com/example/Circle", "com/example/Square");
        }
    }

    // --- the translator holds no state between calls (cross-cutting contract)
    // ------------------------

    @Nested
    class Statelessness {

        @Test
        void sameInstance_readsSealedAndPlainClassesIndependently() {

            byte[] sealedBytes = sealedClass("com/example/Shape", "com/example/Circle");
            byte[] plainBytes = plainClass("com/example/Plain");

            KekropPlainClass sealed = (KekropPlainClass) mapper.read(sealedBytes);
            KekropPlainClass plain = (KekropPlainClass) mapper.read(plainBytes);

            // No bleed-through: the plain class must not inherit the previous read's sealing.
            assertThat(sealed.getPermittedSubclassList())
                    .containsExactly(type("com.example.Circle"));
            assertThat(plain.getModifierList()).doesNotContain(KekropModifier.SEALED);
            assertThat(plain.getPermittedSubclassList()).isEmpty();
        }
    }

    // === fixtures: model builders
    // =====================================================================

    private static KekropComplexType type(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    // === fixtures: raw, javac-shaped bytecode (independent of our own emitter)
    // ========================

    /** A header-only sealed class carrying a {@code PermittedSubclasses} attribute (never final). */
    private static byte[] sealedClass(String internalName, String... permittedSubclasses) {
        return header(
                internalName, ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER, permittedSubclasses);
    }

    /** A header-only sealed interface carrying a {@code PermittedSubclasses} attribute. */
    private static byte[] sealedInterface(String internalName, String... permittedSubclasses) {
        return header(
                internalName,
                ClassFile.ACC_PUBLIC | ClassFile.ACC_INTERFACE | ClassFile.ACC_ABSTRACT,
                permittedSubclasses);
    }

    /** A header-only ordinary (non-sealed) class. */
    private static byte[] plainClass(String internalName) {
        return header(internalName, ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER);
    }

    private static byte[] header(String internalName, int flags, String... permittedSubclasses) {
        return ClassFile.of()
                .build(
                        ClassDesc.ofInternalName(internalName),
                        clb -> {
                            clb.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            clb.withFlags(flags);
                            clb.withSuperclass(ConstantDescs.CD_Object);
                            if (permittedSubclasses.length > 0) {
                                List<ClassDesc> permitted = new ArrayList<>();
                                for (String name : permittedSubclasses) {
                                    permitted.add(ClassDesc.ofInternalName(name));
                                }
                                clb.with(PermittedSubclassesAttribute.ofSymbols(permitted));
                            }
                        });
    }

    // === helpers
    // ======================================================================================

    /** Reads back the {@code PermittedSubclasses} names with the Class-File API, independent of our reader. */
    private static List<String> permittedSubclassesOf(byte[] bytes) {
        List<String> permitted = new ArrayList<>();
        ClassFile.of()
                .parse(bytes)
                .findAttribute(Attributes.permittedSubclasses())
                .ifPresent(attribute ->
                        attribute
                                .permittedSubclasses()
                                .forEach(entry -> permitted.add(entry.asInternalName())));
        return permitted;
    }

    /** Reads the {@code ACC_FINAL} flag the writer stamped into the bytes. */
    private static boolean isFinal(byte[] bytes) {
        return (ClassFile.of().parse(bytes).flags().flagsMask() & ClassFile.ACC_FINAL) != 0;
    }
}
