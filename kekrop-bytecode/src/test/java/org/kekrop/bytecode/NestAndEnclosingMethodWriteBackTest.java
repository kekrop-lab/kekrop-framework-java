package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.constantpool.ClassEntry;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;

/**
 * Specification for the nest and the enclosing method of classes written back with their original
 * bytes, over a {@code javac}-compiled outer class with a member class, a class two levels deep, a local
 * class and an anonymous class, loaded together in one class loader.
 */
class NestAndEnclosingMethodWriteBackTest {

    private static final String OUTER = "com.example.Outer";
    private static final String MEMBER = "com.example.Outer$Member";
    private static final String DEEP = "com.example.Outer$Member$Deep";
    private static final String LOCAL = "com.example.Outer$1Local";
    private static final String ANONYMOUS = "com.example.Outer$1";
    private static final List<String> NEST = List.of(OUTER, MEMBER, DEEP, LOCAL, ANONYMOUS);

    private static final String OUTER_SOURCE =
            """
            public class Outer {
                private static int outerStatic = 1;
                private int outerField = 10;
                private Outer() {}
                private String outerMethod() { return "outer"; }

                public static class Member {
                    private static int memberStatic = 3;
                    private int memberField = 2;
                    private Member() {}
                    private String memberMethod() { return "member"; }
                    String reachOut() {
                        Outer o = new Outer();
                        return o.outerMethod() + o.outerField + outerStatic;
                    }

                    public static class Deep {
                        private int deepField = 4;
                        private Deep() {}
                        private String deepMethod() { return "deep"; }
                        String reachOut() {
                            Outer o = new Outer();
                            Member m = new Member();
                            return o.outerMethod() + o.outerField + m.memberMethod() + m.memberField;
                        }
                    }
                }

                public static String call() {
                    class Local {
                        private int localField = 5;
                        private Local() {}
                        private String localMethod() { return "local"; }
                        String reachOut() {
                            Outer o = new Outer();
                            Member m = new Member();
                            return o.outerMethod() + o.outerField + outerStatic + m.memberMethod();
                        }
                    }
                    var anonymous = new Object() {
                        private int anonymousField = 6;
                        private String anonymousMethod() { return "anonymous"; }
                        String reachOut() {
                            Outer o = new Outer();
                            Member m = new Member();
                            return o.outerMethod() + o.outerField + outerStatic + m.memberMethod();
                        }
                    };
                    Member m = new Member();
                    Member.Deep d = new Member.Deep();
                    Local l = new Local();
                    return String.join(
                            "|",
                            m.memberMethod() + m.memberField + Member.memberStatic,
                            d.deepMethod() + d.deepField,
                            l.localMethod() + l.localField,
                            anonymous.anonymousMethod() + anonymous.anonymousField,
                            m.reachOut(),
                            d.reachOut(),
                            l.reachOut(),
                            anonymous.reachOut());
                }
            }
            """;

    private static final String EXPECTED_CALL =
            "member23|deep4|local5|anonymous6|outer101|outer10member2|outer101member|outer101member";

    private final BytecodeMapper mapper = new BytecodeMapper();

    @TempDir Path root;

    private Path compiled;

    @BeforeEach
    void compileTheNest() throws IOException {
        compiled = root.resolve("compiled");
        JavacFixtures.compile(
                compiled,
                Map.of(
                        "Outer",
                        OUTER_SOURCE,
                        "Caller",
                        "public class Caller { public static String call() { return Outer.call(); } }"));
    }

    /** Each class of the nest alone, then all together. */
    private static Stream<List<String>> rewrittenSets() {
        return Stream.concat(NEST.stream().map(List::of), Stream.of(NEST));
    }

    // BYTECODE-NESTING-5
    @TestFactory
    Stream<DynamicTest> privateAccessWithinTheNest_worksBothWaysWhicheverClassesAreWrittenBack() {
        return rewrittenSets()
                .map(names ->
                        DynamicTest.dynamicTest(
                                "rewritten: " + names,
                                () -> {
                                    Path written = rewrite(names);

                                    String result = JavacFixtures.call(written);

                                    assertThat(result).isEqualTo(EXPECTED_CALL);
                                }));
    }

    // BYTECODE-NESTING-5, BYTECODE-GAPS-2
    @Test
    void writeWithOriginalBytes_keepsNestHostAndNestMembers_andAClassWithAHostListsNoMembers()
            throws Exception {
        Path written = rewrite(NEST);

        Map<String, Nest> actual = nestAttributes(written);

        assertThat(actual).isEqualTo(nestAttributes(compiled));
        assertThat(actual.get(OUTER).members()).hasSize(4);
        assertThat(actual.values())
                .filteredOn(n -> n.host() != null)
                .hasSize(4)
                .allSatisfy(n -> assertThat(n.members()).isEmpty());
    }

    // BYTECODE-NESTING-3, BYTECODE-NESTING-6
    @TestFactory
    Stream<DynamicTest> reflectionOverTheNest_answersAsForTheCompiledClasses() {
        return rewrittenSets()
                .map(names ->
                        DynamicTest.dynamicTest(
                                "rewritten: " + names,
                                () -> {
                                    Path written = rewrite(names);

                                    Map<String, String> actual = reflection(written);

                                    assertThat(actual).isEqualTo(reflection(compiled));
                                }));
    }

    // BYTECODE-NESTING-3
    @Test
    void writtenClassTwoLevelsDeep_keepsItsDirectDeclaringClassAndSimpleName() throws Exception {
        Path written = rewrite(NEST);

        try (URLClassLoader loader = loader(written)) {
            Class<?> deep = loader.loadClass(DEEP);

            assertThat(deep.getDeclaringClass()).isEqualTo(loader.loadClass(MEMBER));
            assertThat(deep.getSimpleName()).isEqualTo("Deep");
            assertThat(deep.getNestHost()).isEqualTo(loader.loadClass(OUTER));
        }
    }

    // BYTECODE-NESTING-2, BYTECODE-NESTING-3
    @Test
    void readOfAClassTwoLevelsDeep_takesTheDeclaringClassFromTheSelfEntryNotFromNestHost()
            throws IOException {
        byte[] deep = bytes(compiled, DEEP);

        KekropClass<?> model = mapper.read(deep);

        assertThat(model.getDeclaringClass()).isNotNull();
        assertThat(model.getDeclaringClass().getQName()).isEqualTo(MEMBER);
    }

    // BYTECODE-NESTING-6
    @Test
    void writtenLocalAndAnonymousClasses_keepTheirEnclosingMethod() throws Exception {
        Path written = rewrite(List.of(LOCAL, ANONYMOUS));

        try (URLClassLoader loader = loader(written)) {
            Class<?> local = loader.loadClass(LOCAL);
            Class<?> anonymous = loader.loadClass(ANONYMOUS);

            assertThat(local.isLocalClass()).isTrue();
            assertThat(local.getEnclosingMethod()).isNotNull();
            assertThat(local.getEnclosingMethod().getName()).isEqualTo("call");
            assertThat(anonymous.isAnonymousClass()).isTrue();
            assertThat(anonymous.getEnclosingMethod()).isNotNull();
            assertThat(anonymous.getEnclosingMethod().getName()).isEqualTo("call");
        }
    }

    // BYTECODE-NESTING-5
    @Test
    void writeWithOriginalBytes_ofAHostWithAnAddedNestedClass_addsItsEntryAndNestMember()
            throws IOException {
        byte[] original = bytes(compiled, OUTER);
        KekropPlainClass model =
                new KekropPlainClassBuilder((KekropPlainClass) mapper.read(original))
                        .withNestedClass(stub(OUTER + "$Added"))
                        .build();

        byte[] written = mapper.write(model, WriteOptions.ofOriginalBytes(original));

        BytecodeAssertions.assertValid(written, compiled);
        assertThat(innerClassNames(written))
                .contains("com/example/Outer$Added", "com/example/Outer$Member");
        List<String> expected = new ArrayList<>(nest(original).members());
        expected.add("com/example/Outer$Added");
        assertThat(nest(written).members()).containsExactlyInAnyOrderElementsOf(expected);
    }

    // BYTECODE-NESTING-5
    @Test
    void writeWithOriginalBytes_ofAHostThatHadNoNestedClass_listsTheAddedOneInNestMembers()
            throws IOException {
        byte[] original = bytes(compiled, "com.example.Caller");
        KekropPlainClass model =
                new KekropPlainClassBuilder((KekropPlainClass) mapper.read(original))
                        .withNestedClass(stub("com.example.Caller$Added"))
                        .build();

        byte[] written = mapper.write(model, WriteOptions.ofOriginalBytes(original));

        BytecodeAssertions.assertValid(written, compiled);
        assertThat(innerClassNames(written)).contains("com/example/Caller$Added");
        assertThat(nest(written).members()).containsExactly("com/example/Caller$Added");
    }

    // BYTECODE-NESTING-5
    @Test
    void writeWithOriginalBytes_ofANestedClassWithAnAddedNestedClass_keepsItsHostAndListsNoMembers()
            throws IOException {
        byte[] original = bytes(compiled, MEMBER);
        KekropPlainClass model =
                new KekropPlainClassBuilder((KekropPlainClass) mapper.read(original))
                        .withNestedClass(stub(MEMBER + "$Added"))
                        .build();

        byte[] written = mapper.write(model, WriteOptions.ofOriginalBytes(original));

        BytecodeAssertions.assertValid(written, compiled);
        assertThat(innerClassNames(written)).contains("com/example/Outer$Member$Added");
        assertThat(nest(written)).isEqualTo(new Nest("com/example/Outer", List.of()));
    }

    // BYTECODE-NESTING-5, BYTECODE-NESTING-6
    @Test
    void writeWithOriginalBytes_ofAModelWithoutADirectMember_dropsOnlyThatNestMember()
            throws IOException {
        byte[] original = bytes(compiled, OUTER);
        KekropPlainClass model =
                new KekropPlainClassBuilder(OUTER).withAccessLevel(AccessLevel.PUBLIC).build();

        byte[] written = mapper.write(model, WriteOptions.ofOriginalBytes(original));

        BytecodeAssertions.assertValid(written, compiled);
        assertThat(nest(written).members())
                .containsExactlyInAnyOrder(
                        "com/example/Outer$Member$Deep",
                        "com/example/Outer$1Local",
                        "com/example/Outer$1");
        assertThat(innerClassNames(written)).doesNotContain("com/example/Outer$Member");
    }

    // BYTECODE-NESTING-5
    @Test
    void writeWithoutOriginalBytes_writesNeitherNestHostNorNestMembers() {
        KekropPlainClass model =
                new KekropPlainClassBuilder(OUTER + "$Dollar")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withNestedClass(stub(OUTER + "$Dollar$Inner"))
                        .build();

        byte[] written = mapper.write(model);

        BytecodeAssertions.assertValid(written);
        assertThat(nest(written)).isEqualTo(new Nest(null, List.of()));
    }

    // === helpers
    // ===================================================================================

    private static KekropClass<?> stub(String qName) {
        return new KekropPlainClassBuilder(qName).build();
    }

    /** A copy of the compiled directory in which the named classes are read and written back. */
    @NotNull
    private Path rewrite(@NotNull List<String> names) throws IOException {
        Path target = Files.createTempDirectory(root, "written");
        try (Stream<Path> files = Files.walk(compiled)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                Path copy = target.resolve(compiled.relativize(file).toString());
                Files.createDirectories(copy.getParent());
                Files.copy(file, copy);
            }
        }
        for (String name : names) {
            byte[] original = bytes(compiled, name);
            byte[] written =
                    mapper.write(mapper.read(original), WriteOptions.ofOriginalBytes(original));
            BytecodeAssertions.assertValid(written, compiled);
            Files.write(JavacFixtures.classFile(target, name), written);
        }
        return target;
    }

    private static byte[] bytes(Path dir, String name) throws IOException {
        return Files.readAllBytes(JavacFixtures.classFile(dir, name));
    }

    private static URLClassLoader loader(Path dir) throws IOException {
        return new URLClassLoader(
                new URL[] {dir.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }

    private static Map<String, String> reflection(Path dir) throws Exception {
        Map<String, String> answers = new LinkedHashMap<>();
        try (URLClassLoader loader = loader(dir)) {
            for (String name : NEST) {
                Class<?> type = loader.loadClass(name);
                answers.put(name + " nestHost", type.getNestHost().getName());
                List<String> members = new ArrayList<>();
                for (Class<?> member : type.getNestMembers()) {
                    members.add(member.getName());
                }
                members.sort(null);
                answers.put(name + " nestMembers", members.toString());
                answers.put(name + " declaringClass", String.valueOf(type.getDeclaringClass()));
                answers.put(name + " simpleName", type.getSimpleName());
                answers.put(name + " isLocalClass", String.valueOf(type.isLocalClass()));
                answers.put(name + " isAnonymousClass", String.valueOf(type.isAnonymousClass()));
                answers.put(name + " isMemberClass", String.valueOf(type.isMemberClass()));
                answers.put(name + " enclosingClass", String.valueOf(type.getEnclosingClass()));
                answers.put(name + " enclosingMethod", String.valueOf(type.getEnclosingMethod()));
            }
        }
        return answers;
    }

    private record Nest(String host, List<String> members) {}

    private static Nest nest(byte[] bytes) {
        ClassModel model = ClassFile.of().parse(bytes);
        String host =
                model.findAttribute(Attributes.nestHost())
                        .map(a -> a.nestHost().asInternalName())
                        .orElse(null);
        List<String> members =
                model.findAttribute(Attributes.nestMembers())
                        .map(a ->
                                a.nestMembers().stream()
                                        .map(ClassEntry::asInternalName)
                                        .sorted()
                                        .toList())
                        .orElse(List.of());
        return new Nest(host, members);
    }

    private static Map<String, Nest> nestAttributes(Path dir) throws IOException {
        Map<String, Nest> attributes = new LinkedHashMap<>();
        for (String name : NEST) {
            attributes.put(name, nest(bytes(dir, name)));
        }
        return attributes;
    }

    private static List<String> innerClassNames(byte[] bytes) {
        return ClassFile.of()
                .parse(bytes)
                .findAttribute(Attributes.innerClasses())
                .map(a -> a.classes().stream().map(c -> c.innerClass().asInternalName()).toList())
                .orElse(List.of());
    }
}
