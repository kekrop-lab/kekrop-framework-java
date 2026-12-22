package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.attribute.InnerClassInfo;
import java.lang.classfile.attribute.InnerClassesAttribute;
import java.lang.classfile.attribute.NestHostAttribute;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.Utf8Entry;
import java.lang.constant.ClassDesc;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;

/**
 * Specification for the {@code InnerClasses} self entry of a re-emitted anonymous or local class
 * (BYTECODE-NESTING-6): the original's entry is written as is (no outer class; no name for an anonymous
 * class, the local name for a local class), and an entry naming a nested class the model no longer has stays
 * dropped. The fixtures carry no {@code EnclosingMethod}; the reflection answers of written local and
 * anonymous classes are specified by {@code NestAndEnclosingMethodWriteBackTest}.
 */
class AnonymousAndLocalSelfEntryTest {

    private static final String OUTER = "com/example/Outer";
    private static final String ANONYMOUS = OUTER + "$1";
    private static final String LOCAL = OUTER + "$1Local";
    private static final String GONE = OUTER + "$Gone";

    private final BytecodeMapper mapper = new BytecodeMapper();

    // BYTECODE-NESTING-6
    @Test
    void writeWithOriginalBytes_anonymousClass_keepsSelfEntryWithoutOuterClassAndWithoutName() {
        byte[] original = nestedClass(ANONYMOUS, null);
        KekropClass<?> model = mapper.read(original);

        byte[] written = mapper.write(model, WriteOptions.ofOriginalBytes(original));

        BytecodeAssertions.assertValid(written);
        assertLoads(ANONYMOUS, written);
        Seen self = selfEntry(written, ANONYMOUS);
        assertThat(self.outer()).as("outer class of the self entry").isNull();
        assertThat(self.simple()).as("simple name of the self entry").isNull();
    }

    // BYTECODE-NESTING-6
    @Test
    void writeWithOriginalBytes_localClass_keepsSelfEntryWithoutOuterClassAndWithTheLocalName() {
        byte[] original = nestedClass(LOCAL, "Local");
        KekropClass<?> model = mapper.read(original);

        byte[] written = mapper.write(model, WriteOptions.ofOriginalBytes(original));

        BytecodeAssertions.assertValid(written);
        assertLoads(LOCAL, written);
        Seen self = selfEntry(written, LOCAL);
        assertThat(self.outer()).as("outer class of the self entry").isNull();
        assertThat(self.simple()).as("simple name of the self entry").isEqualTo("Local");
    }

    // BYTECODE-NESTING-6
    @Test
    void writeWithOriginalBytes_entryOfNestedClassTheModelNoLongerHas_staysDropped() {
        byte[] original =
                ClassFile.of()
                        .build(
                                desc(OUTER),
                                cb -> {
                                    cb.withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER);
                                    cb.with(
                                            InnerClassesAttribute.of(
                                                    InnerClassInfo.of(
                                                            desc(GONE),
                                                            Optional.of(desc(OUTER)),
                                                            Optional.of("Gone"),
                                                            ClassFile.ACC_PUBLIC
                                                                    | ClassFile.ACC_STATIC)));
                                });
        KekropPlainClass model =
                new KekropPlainClassBuilder(OUTER.replace('/', '.'))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build();

        byte[] written = mapper.write(model, WriteOptions.ofOriginalBytes(original));

        BytecodeAssertions.assertValid(written);
        assertThat(entries(written)).extracting(Seen::name).doesNotContain(GONE);
    }

    // === fixtures (built with the JDK Class-File API)
    // ===================================================

    private static ClassDesc desc(String internalName) {
        return ClassDesc.ofInternalName(internalName);
    }

    /** A javac-shaped anonymous or local class: NestHost plus a self entry with no outer class. */
    private static byte[] nestedClass(String name, @Nullable String simple) {
        return ClassFile.of()
                .build(
                        desc(name),
                        cb -> {
                            cb.withFlags(ClassFile.ACC_SUPER);
                            cb.with(NestHostAttribute.of(desc(OUTER)));
                            cb.with(
                                    InnerClassesAttribute.of(
                                            InnerClassInfo.of(
                                                    desc(name),
                                                    Optional.empty(),
                                                    Optional.ofNullable(simple),
                                                    0)));
                        });
    }

    private record Seen(String name, String outer, String simple) {}

    private static List<Seen> entries(byte[] bytes) {
        return ClassFile.of()
                .parse(bytes)
                .findAttribute(Attributes.innerClasses())
                .map(a ->
                        a.classes().stream()
                                .map(c ->
                                        new Seen(
                                                c.innerClass().asInternalName(),
                                                c.outerClass()
                                                        .map(ClassEntry::asInternalName)
                                                        .orElse(null),
                                                c.innerName()
                                                        .map(Utf8Entry::stringValue)
                                                        .orElse(null)))
                                .toList())
                .orElse(List.of());
    }

    private static Seen selfEntry(byte[] bytes, String name) {
        List<Seen> selves = entries(bytes).stream().filter(e -> e.name().equals(name)).toList();
        assertThat(selves).as("InnerClasses self entry of " + name).hasSize(1);
        return selves.getFirst();
    }

    private static void assertLoads(String internalName, byte[] bytes) {
        String binaryName = internalName.replace('/', '.');
        ClassLoader loader =
                new ClassLoader(AnonymousAndLocalSelfEntryTest.class.getClassLoader()) {
                    @Override
                    protected Class<?> findClass(String name) throws ClassNotFoundException {
                        if (name.equals(binaryName)) {
                            return defineClass(name, bytes, 0, bytes.length);
                        }
                        throw new ClassNotFoundException(name);
                    }
                };

        Class<?> loaded;
        try {
            loaded = Class.forName(binaryName, false, loader);
        } catch (ClassNotFoundException e) {
            throw new AssertionError("written class does not load", e);
        }

        assertThat(loaded.getName()).isEqualTo(binaryName);
    }
}
