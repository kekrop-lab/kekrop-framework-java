package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.Utf8Entry;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.engine.e4.AddAlphaHandler;
import org.kekrop.engine.fixture.nest.AddNestmatesHandler;
import org.kekrop.engine.fixture.nest.AddToClasspathOnlyHostHandler;
import org.kekrop.engine.fixture.nest.AnonymousProducerHandler;
import org.kekrop.engine.fixture.nest.NameAddedNestmateHandler;
import org.kekrop.engine.fixture.nest.RemoveDoomedHandler;
import org.kekrop.engine.fixture.nest.SealMemberHandler;
import org.kekrop.engine.relocate.RelocateBodyToHelperHandler;

/**
 * Specification for the nest and the enclosing method after an engine run: the classes a run creates
 * join a nest, the classes it rewrites keep theirs, and an enclosing method is never left dangling.
 */
class KekropEngineNestWriteBackTest {

    private static final String PACKAGE = "org.kekrop.engine.fixture.nest.";
    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();

    @TempDir Path classesDir;

    @TempDir Path serviceDir;

    @BeforeEach
    void stageTheSupertypeOfTheGeneratedAnonymousClasses() throws IOException {
        compile("org.kekrop.engine.gap3a.IntProducer");
    }

    // ENGINE-CREATION-3, BYTECODE-NESTING-5, ENGINE-TRACKING-2
    @Test
    void createdNestedClass_joinsTheNestOfAClassHostNoHandlerChanged() throws Exception {
        assertHostGainsTheNestMemberOnly("ClassHost");
    }

    // ENGINE-CREATION-3, ENGINE-TRACKING-2
    @Test
    void createdNestedClass_joinsTheNestOfAnInterfaceHostNoHandlerChanged() throws Exception {
        assertHostGainsTheNestMemberOnly("InterfaceHost");
    }

    // ENGINE-CREATION-3, ENGINE-TRACKING-2
    @Test
    void createdNestedClass_joinsTheNestOfAnEnumHostNoHandlerChanged() throws Exception {
        assertHostGainsTheNestMemberOnly("EnumHost");
    }

    // ENGINE-CREATION-3, ENGINE-TRACKING-2
    @Test
    void createdNestedClass_joinsTheNestOfARecordHostNoHandlerChanged() throws Exception {
        assertHostGainsTheNestMemberOnly("RecordHost");
    }

    // ENGINE-CREATION-3
    @Test
    void hostsThatGainedANestMember_stillRunTheirOwnCode() throws Exception {
        stageHosts();

        run(AddNestmatesHandler.class);

        assertThat(call(PACKAGE + "ClassHost", "visible")).isEqualTo(7);
        assertThat(call(PACKAGE + "InterfaceHost", "visible")).isEqualTo(21);
        assertThat(call(PACKAGE + "EnumHost", "visible")).isEqualTo(2);
        assertThat(call(PACKAGE + "RecordHost", "visible")).isEqualTo(31);
    }

    // ENGINE-CREATION-3, BYTECODE-NESTING-5
    @Test
    void createdNestedClass_usesAPrivateStaticMethodOfItsHost() throws Exception {
        stageHosts();

        run(AddNestmatesHandler.class);

        assertThat(call(PACKAGE + "ClassHost$Added", "read")).isEqualTo(7);
    }

    // ENGINE-CREATION-3
    @Test
    void createdClassDeclaringANestedClass_joinsTheNestOfTheTopLevelClass() throws Exception {
        stageHosts();

        run(AddNestmatesHandler.class);

        try (URLClassLoader loader = loader()) {
            Class<?> top = loader.loadClass(PACKAGE + "ClassHost");
            Class<?> added = loader.loadClass(PACKAGE + "ClassHost$Member$Added");
            assertThat(added.getNestHost().getName()).isEqualTo(top.getName());
            assertThat(names(top.getNestMembers())).contains(added.getName());
        }
    }

    // ENGINE-CREATION-3
    @Test
    void createdNestedClass_answersItsSimpleNameAndDeclaringClassOnEveryKindOfHost()
            throws Exception {
        stageHosts();

        run(AddNestmatesHandler.class);

        for (String kind : List.of("ClassHost", "InterfaceHost", "EnumHost", "RecordHost")) {
            assertNamedMemberOf(PACKAGE + kind + "$Added", PACKAGE + kind);
        }
    }

    // ENGINE-CREATION-3, ENGINE-TRACKING-2
    @Test
    void createdClassDeclaringANestedClass_answersItsSimpleNameAndDeclaringClass()
            throws Exception {
        stageHosts();

        run(AddNestmatesHandler.class);

        assertNamedMemberOf(PACKAGE + "ClassHost$Member$Added", PACKAGE + "ClassHost$Member");
    }

    // ENGINE-CREATION-3, ENGINE-TRACKING-2
    @Test
    void createdClassDeclaringANestedClass_hasAgreeingEntriesInEveryClassThatNamesIt()
            throws Exception {
        stageHosts();

        run(AddNestmatesHandler.class);

        assertAgreeingEntries(
                PACKAGE + "ClassHost$Member$Added",
                PACKAGE + "ClassHost$Member",
                PACKAGE + "ClassHost");
    }

    // ENGINE-CREATION-3
    @Test
    void classOutsideTheNestThatNamesTheCreatedClass_holdsAnAgreeingEntry() throws Exception {
        stageHosts();

        run(NameAddedNestmateHandler.class);

        verifyWrittenClasses();
        assertThat(call(PACKAGE + "AddedNestmateTrigger", "callAdded")).isEqualTo(1);
        assertAgreeingEntries(
                PACKAGE + "ClassHost$Member$Added",
                PACKAGE + "AddedNestmateTrigger",
                PACKAGE + "ClassHost$Member",
                PACKAGE + "ClassHost");
    }

    // ENGINE-CREATION-3
    @Test
    void secondRunOverTheSameOutput_listsTheCreatedClassOnce() throws Exception {
        stageHosts();
        run(AddNestmatesHandler.class);

        run(AddNestmatesHandler.class);

        assertThat(nestMembers(PACKAGE + "ClassHost"))
                .containsOnlyOnce("org/kekrop/engine/fixture/nest/ClassHost$Added")
                .contains("org/kekrop/engine/fixture/nest/ClassHost$Member");
    }

    // ENGINE-CREATION-3
    @Test
    void hostTheRunCannotWrite_failsTheBuildNamingIt() throws Exception {
        compile(PACKAGE + "AddedNestmateTrigger");

        assertThatThrownBy(() -> run(AddToClasspathOnlyHostHandler.class))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(PACKAGE + "ClasspathOnlyHost");
    }

    // ENGINE-DESUGAR-2, ENGINE-DESUGAR-3, ENGINE-CREATION-3
    @Test
    void desugaredAnonymousClass_joinsTheNestOfItsOuterClass() throws Exception {
        compile(PACKAGE + "DesugarHost");

        run(AnonymousProducerHandler.class);

        assertSatelliteJoinsTheNest(PACKAGE + "DesugarHost", PACKAGE + "DesugarHost");
    }

    // ENGINE-DESUGAR-2, ENGINE-DESUGAR-3, ENGINE-CREATION-3
    @Test
    void desugaredAnonymousClassOfANestedOuterClass_joinsTheNestOfTheTopLevelClass()
            throws Exception {
        compile(PACKAGE + "NestedDesugarHost", PACKAGE + "NestedDesugarHost$Member");

        run(AnonymousProducerHandler.class);

        assertSatelliteJoinsTheNest(
                PACKAGE + "NestedDesugarHost$Member", PACKAGE + "NestedDesugarHost");
    }

    // ENGINE-DESUGAR-2, ENGINE-DESUGAR-3, ENGINE-CREATION-3
    @Test
    void desugaredAnonymousClassOfAClassTwoLevelsDeep_joinsTheNestOfTheTopLevelClass()
            throws Exception {
        compile(
                PACKAGE + "DeepDesugarHost",
                PACKAGE + "DeepDesugarHost$Member",
                PACKAGE + "DeepDesugarHost$Member$Deep");

        run(AnonymousProducerHandler.class);

        assertSatelliteJoinsTheNest(
                PACKAGE + "DeepDesugarHost$Member$Deep", PACKAGE + "DeepDesugarHost");
    }

    // ENGINE-RELOCATION-2
    @Test
    void relocatedBodyWithLocalAndAnonymousClasses_keepsPrivateAccessBothWays() throws Exception {
        stageRelocationTarget();

        run(RelocateBodyToHelperHandler.class);

        verifyWrittenClasses();
        try (URLClassLoader loader = loader()) {
            Class<?> target = loader.loadClass(PACKAGE + "RelocatedNestTarget");
            Object instance = target.getDeclaredConstructor().newInstance();
            assertThat(target.getMethod("m").invoke(instance)).isEqualTo(120);
        }
    }

    // ENGINE-RELOCATION-2, BYTECODE-NESTING-6
    @Test
    void localAndAnonymousClassesOfARelocatedBody_nameTheWrapperAsTheirEnclosingMethod()
            throws Exception {
        stageRelocationTarget();

        run(RelocateBodyToHelperHandler.class);

        try (URLClassLoader loader = loader()) {
            for (String nested : List.of("$1Local", "$1")) {
                Class<?> type = loader.loadClass(PACKAGE + "RelocatedNestTarget" + nested);
                assertThat(type.getEnclosingMethod()).as(nested).isNotNull();
                assertThat(type.getEnclosingMethod().getName()).as(nested).isEqualTo("m");
            }
        }
    }

    // BYTECODE-NESTING-6, ENGINE-TRACKING-2
    @Test
    void enclosingMethodAHandlerRemoved_leavesTheEnclosingClassWithoutAMethodPart()
            throws Exception {
        stageDanglingTarget();

        run(RemoveDoomedHandler.class);

        verifyWrittenClasses();
        try (URLClassLoader loader = loader()) {
            Class<?> target = loader.loadClass(PACKAGE + "DanglingTarget");
            Class<?> local = loader.loadClass(PACKAGE + "DanglingTarget$1Local");
            Class<?> anonymous = loader.loadClass(PACKAGE + "DanglingTarget$1");
            assertThat(local.getEnclosingMethod()).isNull();
            assertThat(local.getEnclosingClass()).isEqualTo(target);
            assertThat(local.isLocalClass()).isTrue();
            assertThat(anonymous.getEnclosingMethod()).isNull();
            assertThat(anonymous.getEnclosingClass()).isEqualTo(target);
            assertThat(anonymous.isAnonymousClass()).isTrue();
        }
    }

    // BYTECODE-NESTING-6
    @Test
    void enclosingMethodThatStillExists_isKept() throws Exception {
        stageDanglingTarget();

        run(RemoveDoomedHandler.class);

        try (URLClassLoader loader = loader()) {
            Class<?> kept = loader.loadClass(PACKAGE + "DanglingTarget$1Kept");
            assertThat(kept.getEnclosingMethod()).isNotNull();
            assertThat(kept.getEnclosingMethod().getName()).isEqualTo("survivor");
        }
    }

    // BYTECODE-NESTING-5
    @Test
    void runThatRewritesOnlyTheHost_keepsPrivateAccessBothWays() throws Exception {
        assertPairWorksAfterARun("HostRewritten");
    }

    // BYTECODE-NESTING-5
    @Test
    void runThatRewritesOnlyTheMember_keepsPrivateAccessBothWays() throws Exception {
        assertPairWorksAfterARun("MemberRewritten");
    }

    // BYTECODE-NESTING-5
    @Test
    void hostWrittenByARunWithItsMemberRecompiled_keepsPrivateAccessBothWays() throws Exception {
        stagePair("HostRewritten");
        run(AddAlphaHandler.class);

        compile(PACKAGE + "HostRewritten$Member");

        assertThat(call(PACKAGE + "HostRewritten", "call")).isEqualTo(3);
    }

    // BYTECODE-NESTING-5
    @Test
    void memberWrittenByARunWithItsHostRecompiled_keepsPrivateAccessBothWays() throws Exception {
        stagePair("MemberRewritten");
        run(AddAlphaHandler.class);

        compile(PACKAGE + "MemberRewritten");

        assertThat(call(PACKAGE + "MemberRewritten", "call")).isEqualTo(3);
    }

    // BYTECODE-NESTING-5
    @Test
    void modifierAHandlerAddsToAMember_isFollowedByTheEntryOfAHostWrittenInTheSameRun()
            throws Exception {
        stagePair("HostRewritten");

        run(SealMemberHandler.class);

        verifyWrittenClasses();
        String member = PACKAGE + "HostRewritten$Member";
        assertThat(entriesOf(member, member))
                .singleElement()
                .asString()
                .endsWith(
                        " " + (ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC | ClassFile.ACC_FINAL));
        assertThat(entriesOf(PACKAGE + "HostRewritten", member))
                .isEqualTo(entriesOf(member, member));
    }

    // === assertions
    // ================================================================================

    private void assertHostGainsTheNestMemberOnly(String kind) throws Exception {
        stageHosts();
        byte[] original = bytes(PACKAGE + kind);

        run(AddNestmatesHandler.class);

        verifyWrittenClasses();
        try (URLClassLoader loader = loader()) {
            Class<?> host = loader.loadClass(PACKAGE + kind);
            Class<?> added = loader.loadClass(PACKAGE + kind + "$Added");
            assertThat(added.getNestHost().getName()).isEqualTo(host.getName());
            assertThat(names(host.getNestMembers())).contains(added.getName());
        }
        byte[] written = bytes(PACKAGE + kind);
        assertThat(members(written)).isEqualTo(members(original));
        assertThat(classAttributesBesidesNest(written))
                .isEqualTo(classAttributesBesidesNest(original));
        assertThat(innerClasses(written)).containsAll(innerClasses(original));
    }

    private void assertSatelliteJoinsTheNest(String outerName, String topName) throws Exception {
        verifyWrittenClasses();
        String satelliteName;
        try (URLClassLoader loader = loader()) {
            Object produced = loader.loadClass(outerName).getMethod("make").invoke(null);
            Class<?> satellite = produced.getClass();
            satelliteName = satellite.getName();
            assertThat(satellite.getMethod("produce").invoke(produced))
                    .isEqualTo(AnonymousProducerHandler.PRODUCED);
            assertThat(satellite.getNestHost().getName()).isEqualTo(topName);
            assertThat(names(loader.loadClass(topName).getNestMembers())).contains(satelliteName);
        }
        assertThat(nestMembers(satelliteName)).isEmpty();
        assertNamedMemberOf(satelliteName, outerName);
        assertAgreeingEntries(satelliteName, outerName, topName);
    }

    private void assertNamedMemberOf(String memberName, String declaringName) throws Exception {
        try (URLClassLoader loader = loader()) {
            Class<?> member = loader.loadClass(memberName);
            assertThat(member.getSimpleName())
                    .isEqualTo(memberName.substring(memberName.lastIndexOf('$') + 1));
            assertThat(member.getDeclaringClass()).isNotNull();
            assertThat(member.getDeclaringClass().getName()).isEqualTo(declaringName);
        }
    }

    /**
     * The created class and each of {@code namingClasses} hold one and the same {@code InnerClasses}
     * entry of the created class.
     */
    private void assertAgreeingEntries(String createdName, String... namingClasses)
            throws IOException {
        List<String> own = entriesOf(createdName, createdName);
        assertThat(own).as("self entry of " + createdName).hasSize(1);
        for (String naming : namingClasses) {
            assertThat(entriesOf(naming, createdName))
                    .as("entry of " + createdName + " in " + naming)
                    .isEqualTo(own);
        }
    }

    private List<String> entriesOf(String holder, String inner) throws IOException {
        String innerName = inner.replace('.', '/');
        return innerClasses(bytes(holder)).stream()
                .filter(entry -> entry.startsWith(innerName + " "))
                .toList();
    }

    private static List<String> innerClasses(byte[] bytes) {
        return ClassFile.of()
                .parse(bytes)
                .findAttribute(Attributes.innerClasses())
                .map(a ->
                        a.classes().stream()
                                .map(c ->
                                        c.innerClass().asInternalName()
                                                + " "
                                                + c.outerClass()
                                                        .map(ClassEntry::asInternalName)
                                                        .orElse("-")
                                                + " "
                                                + c.innerName()
                                                        .map(Utf8Entry::stringValue)
                                                        .orElse("-")
                                                + " "
                                                + c.flagsMask())
                                .toList())
                .orElse(List.of());
    }

    private void assertPairWorksAfterARun(String pair) throws Exception {
        stagePair(pair);

        run(AddAlphaHandler.class);

        verifyWrittenClasses();
        assertThat(call(PACKAGE + pair, "call")).isEqualTo(3);
    }

    private static List<String> names(Class<?>[] types) {
        return Stream.of(types).map(Class::getName).toList();
    }

    // === fixtures
    // ==================================================================================

    private void stageHosts() throws IOException {
        compile(
                PACKAGE + "AddedNestmateTrigger",
                PACKAGE + "ClassHost",
                PACKAGE + "ClassHost$Member",
                PACKAGE + "InterfaceHost",
                PACKAGE + "InterfaceHost$1",
                PACKAGE + "EnumHost",
                PACKAGE + "RecordHost");
    }

    private void stageRelocationTarget() throws IOException {
        compile(
                PACKAGE + "RelocatedNestTarget",
                PACKAGE + "RelocatedNestTarget$1Local",
                PACKAGE + "RelocatedNestTarget$1");
    }

    private void stageDanglingTarget() throws IOException {
        compile(
                PACKAGE + "DanglingTarget",
                PACKAGE + "DanglingTarget$1Local",
                PACKAGE + "DanglingTarget$1",
                PACKAGE + "DanglingTarget$1Kept");
    }

    private void stagePair(String pair) throws IOException {
        compile(PACKAGE + pair, PACKAGE + pair + "$Member");
    }

    /** Puts the compiler's class files of the named classes into the output directory. */
    private void compile(String... names) throws IOException {
        for (String name : names) {
            String resource = name.replace('.', '/') + ".class";
            Path target = classesDir.resolve(resource);
            Files.createDirectories(target.getParent());
            try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
                assertThat(in).as("compiled .class of " + name).isNotNull();
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    private void run(Class<?> handler) throws IOException {
        Path serviceFile = serviceDir.resolve("handler-registration");
        Files.write(serviceFile, List.of(handler.getName()));
        URL serviceUrl = serviceFile.toUri().toURL();
        ClassLoader loader =
                new ClassLoader(getClass().getClassLoader()) {
                    @Override
                    public Enumeration<URL> getResources(String name) throws IOException {
                        if (HANDLER_SERVICE.equals(name)) {
                            return Collections.enumeration(Collections.singletonList(serviceUrl));
                        }
                        return super.getResources(name);
                    }
                };
        new KekropEngine().run(new EngineInput(classesDir, loader));
    }

    private void verifyWrittenClasses() throws IOException {
        try (Stream<Path> files = Files.walk(classesDir)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".class")).toList()) {
                BytecodeAssertions.assertValid(Files.readAllBytes(file), classesDir);
            }
        }
    }

    @NotNull
    private URLClassLoader loader() throws IOException {
        return new URLClassLoader(
                new URL[] {classesDir.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }

    private Object call(String className, String method) throws Exception {
        try (URLClassLoader loader = loader()) {
            return loader.loadClass(className).getMethod(method).invoke(null);
        }
    }

    private byte[] bytes(String className) throws IOException {
        return Files.readAllBytes(classesDir.resolve(className.replace('.', '/') + ".class"));
    }

    private List<String> nestMembers(String className) throws IOException {
        return ClassFile.of()
                .parse(bytes(className))
                .findAttribute(Attributes.nestMembers())
                .map(a -> a.nestMembers().stream().map(ClassEntry::asInternalName).toList())
                .orElse(List.of());
    }

    /** Every method with its flags and the length of its body, and every field with its flags. */
    private static List<String> members(byte[] bytes) {
        ClassModel model = ClassFile.of().parse(bytes);
        List<String> members = new ArrayList<>();
        model.methods()
                .forEach(m ->
                        members.add(
                                m.methodName().stringValue()
                                        + m.methodType().stringValue()
                                        + " "
                                        + m.flags().flagsMask()
                                        + " "
                                        + m.code().map(c -> c.elementList().size()).orElse(0)));
        model.fields()
                .forEach(f ->
                        members.add(
                                f.fieldName().stringValue()
                                        + " "
                                        + f.fieldType().stringValue()
                                        + " "
                                        + f.flags().flagsMask()));
        return members;
    }

    private static List<String> classAttributesBesidesNest(byte[] bytes) {
        return ClassFile.of().parse(bytes).attributes().stream()
                .map(a -> a.attributeName().stringValue())
                .filter(name ->
                        !name.equals("NestMembers")
                                && !name.equals("InnerClasses")
                                && !name.equals("BootstrapMethods"))
                .sorted()
                .toList();
    }
}
