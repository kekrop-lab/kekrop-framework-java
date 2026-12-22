package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.classfile.Attributes;
import java.lang.classfile.ClassBuilder;
import java.lang.classfile.ClassFile;
import java.lang.classfile.attribute.InnerClassInfo;
import java.lang.classfile.attribute.InnerClassesAttribute;
import java.lang.classfile.attribute.NestHostAttribute;
import java.lang.classfile.attribute.NestMembersAttribute;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.Utf8Entry;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;

/**
 * Specification (BYTECODE-NESTING-2) for the <em>nesting</em> round-trip
 * through the {@link BytecodeMapper} facade: a class's own declared nested classes
 * ({@code getNestedClassMap()}) and its declaring class ({@code getDeclaringClass()}) survive
 * {@code read(write(model))}, and the same construct in raw bytecode is read and re-emitted valid.
 * <p>
 * <strong>The load-bearing rules this suite pins (BYTECODE-NESTING-2).</strong>
 * <ul>
 *   <li><strong>Shallow stubs keyed by qualified name.</strong> A nested class lives in its own
 *       {@code .class} file, so from one outer {@code byte[]} the reader can only populate
 *       header-only {@code KekropClass} stubs (qualified name + access) — not deep models. This is
 *       tractable because {@code KekropClass.equals} is qName-only (BYTECODE-HEADER-1 caveat): a stub with the right
 *       qualified name is model-equal to a deep node. The facade is unchanged (no resolver).</li>
 *   <li><strong>Declared-only round-trip.</strong> javac emits an {@code InnerClasses} entry for every
 *       inner class merely <em>referenced</em> anywhere, not only for the class's own members. Those
 *       referenced-only entries are not reconstructible from the model (which knows only its own
 *       declared nesting + declaring class), so the model-level round-trip covers <strong>only the class's own
 *       declared nested classes and its declaring class</strong>; a write with original bytes carries the
 *       referenced-only entries over from the original (BYTECODE-NESTING-6).</li>
 * </ul>
 * <p>
 * <strong>Name representation.</strong> A nested class's internal name {@code com/example/Outer$Inner}
 * maps to the dotted qualified name {@code com.example.Outer$Inner} ({@code $} is a valid identifier
 * character; {@code TypeMapper} is a pure {@code /}↔{@code .} conversion that leaves {@code $} intact),
 * so the nested map is keyed by that qualified name.
 * <p>
 * <strong>The oracle is asserted by qualified name, per BYTECODE-NESTING-2</strong> — {@code getNestedClassMap()} keys
 * and {@code getDeclaringClass().getQName()} — never the nested stubs' subtype or members (qName-only
 * equality makes those non-load-bearing). The attribute mechanics ({@code InnerClasses} vs
 * {@code NestHost}/{@code NestMembers}) are deliberately left to the implementation: fixtures emit the
 * javac-faithful set and the tests assert the observable model only. Every emitted {@code byte[]} passes
 * the {@link BytecodeAssertions} JVM verifier ({@code AGENTS.md} Part 2 §1).
 * <p>
 * <strong>The referenced-only and no-nesting controls must keep passing</strong> — they guard against
 * over-population.
 */
class ClassNestingRoundTripTest {

    private final BytecodeMapper mapper = new BytecodeMapper();

    // --- read(write(model)): emit a hand-built nesting model, verify the bytes, read it back
    // ---------

    @Nested
    class EmitThenRead {

        // BYTECODE-NESTING-2
        @Test
        void outerWithOneNestedClass_roundTripsTheNestedEntryByQName() {

            KekropPlainClass outer =
                    new KekropPlainClassBuilder("com.example.Outer")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withNestedClass(stub("com.example.Outer$Inner"))
                            .build();

            KekropPlainClass result = (KekropPlainClass) emitReadBack(outer);

            assertThat(result.getNestedClassMap().containsKey("com.example.Outer$Inner")).isTrue();
            assertThat(result.getNestedClassMap().size()).isEqualTo(1);
            KekropClass<?> inner = result.getNestedClassMap().get("com.example.Outer$Inner");
            assertThat(inner).isNotNull();
            assertThat(inner.getQName()).isEqualTo("com.example.Outer$Inner");
        }

        @Test
        void outerWithMultipleNestedClasses_roundTripsAllByQName() {

            KekropPlainClass outer =
                    new KekropPlainClassBuilder("com.example.Outer")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withNestedClass(stub("com.example.Outer$First"))
                            .withNestedClass(stub("com.example.Outer$Second"))
                            .build();

            KekropPlainClass result = (KekropPlainClass) emitReadBack(outer);

            assertThat(result.getNestedClassMap().keySet())
                    .containsExactlyInAnyOrder(
                            "com.example.Outer$First", "com.example.Outer$Second");
        }

        // BYTECODE-NESTING-5
        @Test
        void innerWithDeclaringClass_roundTripsTheDeclaringClassByQName() {

            KekropPlainClass inner =
                    new KekropPlainClassBuilder("com.example.Outer$Inner")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withDeclaringClass(stub("com.example.Outer"))
                            .build();

            KekropPlainClass result = (KekropPlainClass) emitReadBack(inner);

            assertThat(result.getDeclaringClass()).isNotNull();
            assertThat(result.getDeclaringClass().getQName()).isEqualTo("com.example.Outer");
            // The inner class declares no nesting of its own.
            assertThat(result.getNestedClassMap().isEmpty()).isTrue();
        }

        @Test
        void classWithoutNesting_roundTripsWithEmptyNestingAndNoDeclaringClass() {

            // Control: a top-level class with no nesting must not gain a nested entry or a
            // declaring class.
            KekropPlainClass plain =
                    new KekropPlainClassBuilder("com.example.TopLevel")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .build();

            KekropPlainClass result = (KekropPlainClass) emitReadBack(plain);

            assertThat(result.getNestedClassMap().isEmpty()).isTrue();
            assertThat(result.getDeclaringClass()).isNull();
        }

        /** Emits the model, asserts the bytes pass {@link BytecodeAssertions}, then reads them back. */
        private KekropClass<?> emitReadBack(KekropClass<?> model) {
            byte[] bytes = mapper.write(model);
            BytecodeAssertions.assertValid(bytes);
            return mapper.read(bytes);
        }
    }

    // --- write(read(bytes)): read javac-shaped nesting input, verify the model and re-emitted
    // bytes --

    @Nested
    class ReadThenEmit {

        // BYTECODE-NESTING-2, BYTECODE-NESTING-3
        @Test
        void outerWithInnerClassesAndNestMembers_fromRawBytecode_populatesNestedMap() {

            byte[] bytes = outerDeclaringNested("com/example/Outer", "com/example/Outer$Inner");

            KekropPlainClass model = (KekropPlainClass) mapper.read(bytes);

            assertThat(model.getNestedClassMap().containsKey("com.example.Outer$Inner")).isTrue();
            assertThat(model.getNestedClassMap().size()).isEqualTo(1);
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        // BYTECODE-NESTING-2, BYTECODE-NESTING-3
        @Test
        void innerWithNestHost_fromRawBytecode_populatesDeclaringClass() {

            byte[] bytes = innerWithHost("com/example/Outer$Inner", "com/example/Outer");

            KekropPlainClass model = (KekropPlainClass) mapper.read(bytes);

            assertThat(model.getDeclaringClass()).isNotNull();
            assertThat(model.getDeclaringClass().getQName()).isEqualTo("com.example.Outer");
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        // BYTECODE-NESTING-3
        @Test
        void referencedOnlyInnerClass_fromRawBytecode_isNotADeclaredMember() {

            // Devil's advocate: a class that merely REFERENCES an inner class (e.g.
            // java.util.Map.Entry)
            // carries an InnerClasses entry whose outerName is NOT this class. It must NOT be
            // mistaken for
            // a declared member (BYTECODE-NESTING-2, declared-only round-trip), or the model would
            // over-populate.
            byte[] bytes =
                    classReferencingForeignInner(
                            "com/example/Consumer", "java/util/Map$Entry", "java/util/Map");

            KekropPlainClass model = (KekropPlainClass) mapper.read(bytes);

            assertThat(model.getNestedClassMap().isEmpty()).isTrue();
            assertThat(model.getDeclaringClass()).isNull();
            BytecodeAssertions.assertValid(mapper.write(model));
        }
    }

    // --- bytecode-shape guarantees of the write direction
    // --------------------------------------------

    @Nested
    class EmittedBytecodeShape {

        // BYTECODE-NESTING-5
        @Test
        void outerWithNestedClass_emittedBytecode_carriesTheInnerClassesEntry() {

            KekropPlainClass outer =
                    new KekropPlainClassBuilder("com.example.Outer")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withNestedClass(stub("com.example.Outer$Inner"))
                            .build();

            byte[] bytes = mapper.write(outer);

            BytecodeAssertions.assertValid(bytes);
            // Independently of our own reader: the InnerClasses table must carry the member with
            // the
            // internal name, the enclosing class as its outer, and the simple name as its inner
            // name.
            assertThat(innerClassEntriesOf(bytes))
                    .contains("com/example/Outer$Inner,com/example/Outer,Inner");
        }
    }

    // --- the translator holds no state between calls (cross-cutting contract)
    // ------------------------

    @Nested
    class Statelessness {

        @Test
        void sameInstance_readsNestedAndFlatClassesIndependently() {

            byte[] nestedBytes =
                    outerDeclaringNested("com/example/Outer", "com/example/Outer$Inner");
            byte[] flatBytes = flatClass("com/example/Flat");

            KekropPlainClass nested = (KekropPlainClass) mapper.read(nestedBytes);
            KekropPlainClass flat = (KekropPlainClass) mapper.read(flatBytes);

            // No bleed-through: the flat class must not inherit the previous read's nested member.
            assertThat(nested.getNestedClassMap().containsKey("com.example.Outer$Inner")).isTrue();
            assertThat(flat.getNestedClassMap().isEmpty()).isTrue();
        }
    }

    // === fixtures: model builders
    // =====================================================================

    /** A header-only plain-class stub carrying only a qualified name (the shallow nesting node, BYTECODE-NESTING-2). */
    private static KekropPlainClass stub(String qName) {
        return new KekropPlainClassBuilder(qName).withAccessLevel(AccessLevel.PUBLIC).build();
    }

    // === fixtures: raw, javac-shaped bytecode (independent of our own emitter)
    // ========================

    /** An outer class declaring nested members via {@code InnerClasses} + {@code NestMembers} (javac-faithful). */
    private static byte[] outerDeclaringNested(String outerInternal, String... nestedInternal) {
        return build(
                outerInternal,
                clb -> {
                    ClassDesc[] members = new ClassDesc[nestedInternal.length];
                    InnerClassInfo[] infos = new InnerClassInfo[nestedInternal.length];
                    for (int i = 0; i < nestedInternal.length; i++) {
                        members[i] = ClassDesc.ofInternalName(nestedInternal[i]);
                        infos[i] =
                                InnerClassInfo.of(
                                        members[i],
                                        Optional.of(ClassDesc.ofInternalName(outerInternal)),
                                        Optional.of(simpleName(nestedInternal[i])),
                                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC);
                    }
                    if (members.length > 0) {
                        clb.with(NestMembersAttribute.ofSymbols(members));
                        clb.with(InnerClassesAttribute.of(infos));
                    }
                });
    }

    /** An inner class pointing back to its host via {@code NestHost} + a self {@code InnerClasses} entry. */
    private static byte[] innerWithHost(String innerInternal, String hostInternal) {
        return build(
                innerInternal,
                clb -> {
                    clb.with(NestHostAttribute.of(ClassDesc.ofInternalName(hostInternal)));
                    clb.with(
                            InnerClassesAttribute.of(
                                    InnerClassInfo.of(
                                            ClassDesc.ofInternalName(innerInternal),
                                            Optional.of(ClassDesc.ofInternalName(hostInternal)),
                                            Optional.of(simpleName(innerInternal)),
                                            ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC)));
                });
    }

    /** A class that only REFERENCES a foreign inner class — its {@code InnerClasses} outer is not self. */
    private static byte[] classReferencingForeignInner(
            String selfInternal, String foreignInner, String foreignOuter) {
        return build(
                selfInternal,
                clb ->
                        clb.with(
                                InnerClassesAttribute.of(
                                        InnerClassInfo.of(
                                                ClassDesc.ofInternalName(foreignInner),
                                                Optional.of(ClassDesc.ofInternalName(foreignOuter)),
                                                Optional.of(simpleName(foreignInner)),
                                                ClassFile.ACC_PUBLIC
                                                        | ClassFile.ACC_STATIC
                                                        | ClassFile.ACC_INTERFACE
                                                        | ClassFile.ACC_ABSTRACT))));
    }

    /** A header-only class with no nesting at all. */
    private static byte[] flatClass(String internalName) {
        return build(internalName, clb -> {});
    }

    private static byte[] build(
            String internalName, java.util.function.Consumer<ClassBuilder> body) {
        return ClassFile.of()
                .build(
                        ClassDesc.ofInternalName(internalName),
                        clb -> {
                            clb.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            clb.withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER);
                            clb.withSuperclass(ConstantDescs.CD_Object);
                            body.accept(clb);
                        });
    }

    /** The simple name of an internal nested name: the part after the last {@code $}. */
    private static String simpleName(String internalName) {
        return internalName.substring(internalName.lastIndexOf('$') + 1);
    }

    // === helpers
    // ======================================================================================

    /**
     * Captures the {@code InnerClasses} entries with a raw visitor (independent of our reader), each as
     * {@code "name,outerName,innerName"} so a test can assert the exact membership shape.
     */
    private static List<String> innerClassEntriesOf(byte[] bytes) {
        List<String> entries = new ArrayList<>();
        ClassFile.of()
                .parse(bytes)
                .findAttribute(Attributes.innerClasses())
                .ifPresent(attribute -> {
                    for (InnerClassInfo info : attribute.classes()) {
                        entries.add(
                                info.innerClass().asInternalName()
                                        + ","
                                        + info.outerClass()
                                                .map(ClassEntry::asInternalName)
                                                .orElse(null)
                                        + ","
                                        + info.innerName()
                                                .map(Utf8Entry::stringValue)
                                                .orElse(null));
                    }
                });
        return entries;
    }
}
