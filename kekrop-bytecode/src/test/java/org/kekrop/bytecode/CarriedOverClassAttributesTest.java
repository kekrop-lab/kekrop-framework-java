package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.classfile.Attributes;
import java.lang.classfile.ClassBuilder;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.attribute.InnerClassInfo;
import java.lang.classfile.attribute.InnerClassesAttribute;
import java.lang.classfile.attribute.NestMembersAttribute;
import java.lang.classfile.attribute.SourceDebugExtensionAttribute;
import java.lang.classfile.attribute.SourceFileAttribute;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.Utf8Entry;
import java.lang.constant.ClassDesc;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;

/**
 * Specification for the class-level attributes a write with original bytes carries over as they are
 * (BYTECODE-GAPS-2: {@code SourceFile}, {@code SourceDebugExtension}; BYTECODE-NESTING-5:
 * {@code NestMembers}; BYTECODE-NESTING-6: the {@code InnerClasses} entries of nested classes the class
 * only references), and for the ones it must never invent.
 */
class CarriedOverClassAttributesTest {

    private static final String OUTER = "com/example/Outer";
    private static final String OUTER_Q = "com.example.Outer";
    private static final String MAP_ENTRY = "java/util/Map$Entry";
    private static final int MAP_ENTRY_ACCESS =
            ClassFile.ACC_PUBLIC
                    | ClassFile.ACC_STATIC
                    | ClassFile.ACC_INTERFACE
                    | ClassFile.ACC_ABSTRACT;
    private static final int PUBLIC_STATIC = ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC;
    private static final String DEBUG_EXTENSION =
            "SMAP\nOuter.java\nJava\n*S Java\n*F\n+ 1 Outer.java\nOuter\n*E\n";

    private final BytecodeMapper mapper = new BytecodeMapper();

    // BYTECODE-GAPS-2
    @Test
    void writeWithOriginalBytes_carriesSourceFileAndSourceDebugExtensionOver() {
        byte[] original =
                outerWith(cb -> {
                    cb.with(SourceFileAttribute.of("Outer.java"));
                    cb.with(
                            SourceDebugExtensionAttribute.of(
                                    DEBUG_EXTENSION.getBytes(StandardCharsets.UTF_8)));
                });
        KekropClass<?> model = mapper.read(original);

        byte[] written = mapper.write(model, WriteOptions.ofOriginalBytes(original));

        BytecodeAssertions.assertValid(written);
        Seen seen = inspect(written);
        assertThat(seen.source).isEqualTo("Outer.java");
        assertThat(seen.debug).isEqualTo(DEBUG_EXTENSION);
    }

    // BYTECODE-GAPS-2
    @Test
    void writeWithoutOriginalBytes_hasNoSourceFileAndNoSourceDebugExtension() {
        byte[] original =
                outerWith(cb -> {
                    cb.with(SourceFileAttribute.of("Outer.java"));
                    cb.with(
                            SourceDebugExtensionAttribute.of(
                                    DEBUG_EXTENSION.getBytes(StandardCharsets.UTF_8)));
                });
        KekropClass<?> model = mapper.read(original);

        byte[] written = mapper.write(model);

        BytecodeAssertions.assertValid(written);
        Seen seen = inspect(written);
        assertThat(seen.source).isNull();
        assertThat(seen.debug).isNull();
    }

    // BYTECODE-GAPS-2, BYTECODE-NESTING-5
    @Test
    void writeWithOriginalBytes_keepsTheNestMemberTheModelStillDeclares() {
        byte[] original =
                outerWith(cb -> {
                    cb.with(NestMembersAttribute.ofSymbols(desc(OUTER + "$Gone")));
                    cb.with(
                            InnerClassesAttribute.of(
                                    inner(OUTER + "$Gone", OUTER, "Gone", PUBLIC_STATIC)));
                });
        KekropClass<?> model = mapper.read(original);

        byte[] written = mapper.write(model, WriteOptions.ofOriginalBytes(original));

        BytecodeAssertions.assertValid(written);
        assertThat(inspect(written).nestMembers).containsExactly(OUTER + "$Gone");
    }

    // BYTECODE-NESTING-6
    @Test
    void writeWithOriginalBytes_carriesReferencedOnlyInnerClassOver() {
        byte[] original =
                outerWith(cb ->
                        cb.with(
                                InnerClassesAttribute.of(
                                        inner(
                                                MAP_ENTRY,
                                                "java/util/Map",
                                                "Entry",
                                                MAP_ENTRY_ACCESS))));
        KekropClass<?> model = mapper.read(original);

        byte[] written = mapper.write(model, WriteOptions.ofOriginalBytes(original));

        BytecodeAssertions.assertValid(written);
        List<Inner> entries = inspect(written).inners;
        assertThat(entries).extracting(Inner::name).containsExactly(MAP_ENTRY);
        assertThat(entries.getFirst().outer()).isEqualTo("java/util/Map");
        assertThat(entries.getFirst().simple()).isEqualTo("Entry");
        assertThat(entries.getFirst().access() & ClassFile.ACC_INTERFACE).isNotZero();
    }

    // BYTECODE-NESTING-6
    @Test
    void writeWithOriginalBytes_mergesReferencedEntriesWithTheModelsOwnWithoutDuplicates() {
        byte[] original =
                outerWith(cb ->
                        cb.with(
                                InnerClassesAttribute.of(
                                        inner(OUTER + "$Inner", OUTER, "Inner", PUBLIC_STATIC),
                                        inner(
                                                MAP_ENTRY,
                                                "java/util/Map",
                                                "Entry",
                                                MAP_ENTRY_ACCESS))));
        KekropClass<?> model = mapper.read(original);

        byte[] written = mapper.write(model, WriteOptions.ofOriginalBytes(original));

        BytecodeAssertions.assertValid(written);
        assertThat(inspect(written).inners)
                .extracting(Inner::name)
                .containsExactlyInAnyOrder(OUTER + "$Inner", MAP_ENTRY);
    }

    // BYTECODE-NESTING-6
    @Test
    void writeWithOriginalBytes_whereBothDescribeTheSameNestedClass_theModelsEntryWins() {
        byte[] original =
                outerWith(cb ->
                        cb.with(
                                InnerClassesAttribute.of(
                                        inner(OUTER + "$Inner", OUTER, "Inner", PUBLIC_STATIC))));
        KekropPlainClass model =
                new KekropPlainClassBuilder(OUTER_Q)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withNestedClass(
                                new KekropPlainClassBuilder(OUTER_Q + "$Inner")
                                        .withAccessLevel(AccessLevel.PRIVATE)
                                        .build())
                        .build();

        byte[] written = mapper.write(model, WriteOptions.ofOriginalBytes(original));

        BytecodeAssertions.assertValid(written);
        List<Inner> entries = inspect(written).inners;
        assertThat(entries).hasSize(1);
        assertThat(entries.getFirst().name()).isEqualTo(OUTER + "$Inner");
        assertThat(entries.getFirst().access() & ClassFile.ACC_PRIVATE).isNotZero();
        assertThat(entries.getFirst().access() & ClassFile.ACC_PUBLIC).isZero();
    }

    // BYTECODE-NESTING-6
    @Test
    void writeWithoutOriginalBytes_hasNoReferencedOnlyInnerClassEntry() {
        byte[] original =
                outerWith(cb ->
                        cb.with(
                                InnerClassesAttribute.of(
                                        inner(
                                                MAP_ENTRY,
                                                "java/util/Map",
                                                "Entry",
                                                MAP_ENTRY_ACCESS))));
        KekropClass<?> model = mapper.read(original);

        byte[] written = mapper.write(model);

        BytecodeAssertions.assertValid(written);
        assertThat(inspect(written).inners).isEmpty();
    }

    // === fixtures (built with the JDK Class-File API)
    // ===================================================

    private static ClassDesc desc(String internalName) {
        return ClassDesc.ofInternalName(internalName);
    }

    private static InnerClassInfo inner(String name, String outer, String simple, int access) {
        return InnerClassInfo.of(desc(name), Optional.of(desc(outer)), Optional.of(simple), access);
    }

    private static byte[] outerWith(Consumer<ClassBuilder> extras) {
        return ClassFile.of()
                .build(
                        desc(OUTER),
                        cb -> {
                            cb.withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER);
                            extras.accept(cb);
                        });
    }

    private record Inner(String name, String outer, String simple, int access) {}

    private static final class Seen {
        String source;
        String debug;
        List<Inner> inners = List.of();
        List<String> nestMembers = List.of();
    }

    private static Seen inspect(byte[] bytes) {
        ClassModel model = ClassFile.of().parse(bytes);
        Seen seen = new Seen();
        model.findAttribute(Attributes.sourceFile())
                .ifPresent(a -> seen.source = a.sourceFile().stringValue());
        model.findAttribute(Attributes.sourceDebugExtension())
                .ifPresent(a -> seen.debug = new String(a.contents(), StandardCharsets.UTF_8));
        model.findAttribute(Attributes.innerClasses())
                .ifPresent(a ->
                        seen.inners =
                                a.classes().stream()
                                        .map(c ->
                                                new Inner(
                                                        c.innerClass().asInternalName(),
                                                        c.outerClass()
                                                                .map(ClassEntry::asInternalName)
                                                                .orElse(null),
                                                        c.innerName()
                                                                .map(Utf8Entry::stringValue)
                                                                .orElse(null),
                                                        c.flagsMask()))
                                        .toList());
        model.findAttribute(Attributes.nestMembers())
                .ifPresent(a ->
                        seen.nestMembers =
                                a.nestMembers().stream().map(ClassEntry::asInternalName).toList());
        return seen;
    }
}
