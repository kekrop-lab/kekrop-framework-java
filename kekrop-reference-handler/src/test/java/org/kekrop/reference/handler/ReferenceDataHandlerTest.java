package org.kekrop.reference.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.Annotation;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassSignature;
import java.lang.classfile.attribute.RuntimeInvisibleAnnotationsAttribute;
import java.lang.classfile.attribute.SignatureAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.ServiceLoader;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.engine.EngineException;
import org.kekrop.engine.EngineInput;
import org.kekrop.engine.Handler;
import org.kekrop.engine.HandlerLoader;
import org.kekrop.engine.KekropEngine;
import org.kekrop.reference.ReferenceData;
import org.kekrop.reference.ReferenceRegistration;
import org.kekrop.reference.handler.fixture.AuthPermission;
import org.kekrop.reference.handler.fixture.BillingPermission;
import org.kekrop.reference.handler.fixture.DiamondAuth;
import org.kekrop.reference.handler.fixture.Holder;
import org.kekrop.reference.handler.fixture.Misuse;
import org.kekrop.reference.handler.fixture.Permission;
import org.kekrop.reference.handler.fixture.SpecialAuth;

/**
 * The oracle for {@link ReferenceDataHandler}: the real {@link KekropEngine} is run over
 * REAL javac-compiled fixture enums staged into a scratch classes directory, with the handler discovered
 * through {@link java.util.ServiceLoader} exactly as the plugin does. Nothing is mocked — the model, the
 * write-side compiler and the resource write-back are all the production ones — and every generated class
 * is verified with {@code BytecodeAssertions} and then actually loaded and invoked.
 */
class ReferenceDataHandlerTest {

    private static final String FIXTURE_PACKAGE = "org.kekrop.reference.handler.fixture.";
    private static final String TURN_INTO_AN_ENUM_ADVICE =
            "Turn it into an enum implementing an interface that "
                    + "extends org.kekrop.reference.KekropReference, or remove @ReferenceData.";
    private static final String SERVICES_FILE =
            "META-INF/services/" + ReferenceRegistration.class.getName();

    // Pins REFERENCE-HANDLER-PLACEMENT-1, REFERENCE-HANDLER-PLACEMENT-4
    @Test
    @DisplayName(
            "ServiceLoader finds exactly one handler owning @ReferenceData — ours — and its after() is empty")
    void handlerIsRegisteredForReferenceDataOnly() {
        // Other handlers may share the test class path; the "one annotation, one handler" rule is
        // about
        // who owns THIS annotation.
        List<Handler> owners =
                HandlerLoader.load(getClass().getClassLoader()).stream()
                        .filter(handler -> handler.handles().equals(ReferenceData.class))
                        .toList();

        assertThat(owners)
                .singleElement()
                .isInstanceOfSatisfying(
                        ReferenceDataHandler.class,
                        handler -> assertThat(handler.after()).isEmpty());
    }

    // Pins REFERENCE-HANDLER-GENERATION-1, REFERENCE-HANDLER-GENERATION-2
    @Test
    @DisplayName(
            "an annotated enum gets a public final ReferenceRegistration that is JVM-valid and names the enum")
    void generatesAVerifiedRegistrationForTheEnum(@TempDir Path classesDir) throws Exception {
        stage(classesDir, AuthPermission.class.getName());

        run(classesDir);

        Path generated =
                classesDir.resolve(
                        "org/kekrop/reference/handler/fixture/AuthPermission$KekropReferenceRegistration.class");
        assertThat(generated).exists();
        assertJvmValid(generated);
        try (URLClassLoader loader = isolated(classesDir)) {
            Class<?> registration =
                    loader.loadClass(
                            AuthPermission.class.getName() + "$KekropReferenceRegistration");
            assertThat(Modifier.isPublic(registration.getModifiers())).isTrue();
            assertThat(Modifier.isFinal(registration.getModifiers())).isTrue();
            assertThat(registration.getInterfaces()).containsExactly(ReferenceRegistration.class);
            assertThat(Modifier.isAbstract(registration.getModifiers())).isFalse();
            ReferenceRegistration instance =
                    (ReferenceRegistration) registration.getConstructor().newInstance();
            assertThat(instance.enumClass().getName()).isEqualTo(AuthPermission.class.getName());
        }
    }

    // Pins REFERENCE-HANDLER-SERVICES-1
    @Test
    @DisplayName(
            "the services entry lists every generated registration exactly once, sorted, one per line")
    void writesOneSortedServicesEntryForAllEnums(@TempDir Path classesDir) throws Exception {
        // Staged in reverse alphabetical order on purpose: the file must not depend on scan order.
        stage(classesDir, BillingPermission.class.getName(), AuthPermission.class.getName());

        run(classesDir);

        assertThat(Files.readString(classesDir.resolve(SERVICES_FILE), StandardCharsets.UTF_8))
                .isEqualTo(
                        AuthPermission.class.getName()
                                + "$KekropReferenceRegistration\n"
                                + BillingPermission.class.getName()
                                + "$KekropReferenceRegistration\n");
    }

    // Pins REFERENCE-HANDLER-SERVICES-2
    @Test
    @DisplayName(
            "ServiceLoader, reading the generated services entry, discovers a registration per enum")
    void serviceLoaderDiscoversTheGeneratedRegistrations(@TempDir Path classesDir)
            throws Exception {
        stage(classesDir, AuthPermission.class.getName(), BillingPermission.class.getName());

        run(classesDir);

        try (URLClassLoader loader = isolated(classesDir)) {
            assertThat(discoveredEnumNames(loader))
                    .containsExactlyInAnyOrder(
                            AuthPermission.class.getName(), BillingPermission.class.getName());
        }
    }

    // Pins REFERENCE-HANDLER-GENERATION-3
    @Test
    @DisplayName(
            "a nested enum (binary name with '$') and a package-private enum both register and resolve their class literal")
    void nestedAndPackagePrivateEnumsRegister(@TempDir Path classesDir) throws Exception {
        String hidden = FIXTURE_PACKAGE + "HiddenPermission";
        stage(classesDir, Holder.Nested.class.getName(), hidden);

        run(classesDir);

        try (URLClassLoader loader = isolated(classesDir)) {
            assertThat(discoveredEnumNames(loader))
                    .containsExactlyInAnyOrder(Holder.Nested.class.getName(), hidden);
        }
        assertJvmValid(
                classesDir.resolve(
                        "org/kekrop/reference/handler/fixture/Holder$Nested$KekropReferenceRegistration.class"));
        assertJvmValid(
                classesDir.resolve(
                        "org/kekrop/reference/handler/fixture/HiddenPermission$KekropReferenceRegistration.class"));
    }

    // Pins REFERENCE-HANDLER-HIERARCHY-1
    @Test
    @DisplayName(
            "an interface reaching KekropReference through a sub-interface, or along a diamond, is accepted")
    void hierarchyDepthAndDiamondAreAccepted(@TempDir Path classesDir) throws Exception {
        stage(classesDir, SpecialAuth.class.getName(), DiamondAuth.class.getName());

        run(classesDir);

        try (URLClassLoader loader = isolated(classesDir)) {
            assertThat(discoveredEnumNames(loader))
                    .containsExactlyInAnyOrder(
                            SpecialAuth.class.getName(), DiamondAuth.class.getName());
        }
    }

    // Pins REFERENCE-HANDLER-HIERARCHY-2
    @Test
    @DisplayName(
            "an application interface staged in the build output (not only on the classpath) is resolved too")
    void aStagedInterfaceIsResolvedFromTheBuildOutput(@TempDir Path classesDir) throws Exception {
        stage(classesDir, AuthPermission.class.getName(), Permission.class.getName());

        run(classesDir);

        assertThat(classesDir.resolve(SERVICES_FILE)).exists();
    }

    // Pins REFERENCE-HANDLER-SERVICES-3
    @Test
    @DisplayName(
            "a build with no @ReferenceData class writes neither a registration nor a services file")
    void nothingAnnotatedGeneratesNothing(@TempDir Path classesDir) throws Exception {
        stage(classesDir, Permission.class.getName());

        run(classesDir);

        assertThat(classesDir.resolve("META-INF")).doesNotExist();
    }

    // Pins REFERENCE-HANDLER-SERVICES-4
    @Test
    @DisplayName(
            "a second run over the same output (no clean) succeeds and reproduces the same services entry")
    void aSecondUncleanRunSucceeds(@TempDir Path classesDir) throws Exception {
        stage(classesDir, AuthPermission.class.getName(), BillingPermission.class.getName());

        run(classesDir);
        String first = Files.readString(classesDir.resolve(SERVICES_FILE), StandardCharsets.UTF_8);
        run(classesDir);

        assertThat(Files.readString(classesDir.resolve(SERVICES_FILE), StandardCharsets.UTF_8))
                .isEqualTo(first);
    }

    // Pins REFERENCE-HANDLER-PLACEMENT-2
    @Test
    @DisplayName("@ReferenceData on a class is a build error naming the type and the rule")
    void rejectsAClass(@TempDir Path classesDir) throws Exception {
        assertRejected(
                classesDir,
                Misuse.NotAnEnumClass.class.getName(),
                "@ReferenceData is only valid on an enum",
                "is a class",
                TURN_INTO_AN_ENUM_ADVICE);
    }

    // Pins REFERENCE-HANDLER-PLACEMENT-2
    @Test
    @DisplayName("@ReferenceData on an interface is a build error")
    void rejectsAnInterface(@TempDir Path classesDir) throws Exception {
        assertRejected(
                classesDir,
                Misuse.NotAnEnumInterface.class.getName(),
                "@ReferenceData is only valid on an enum",
                "is an interface",
                TURN_INTO_AN_ENUM_ADVICE);
    }

    // Pins REFERENCE-HANDLER-PLACEMENT-2
    @Test
    @DisplayName("@ReferenceData on an annotation type is a build error")
    void rejectsAnAnnotationType(@TempDir Path classesDir) throws Exception {
        assertRejected(
                classesDir,
                Misuse.NotAnEnumAnnotation.class.getName(),
                "@ReferenceData is only valid on an enum",
                "is an annotation type",
                TURN_INTO_AN_ENUM_ADVICE);
    }

    // Pins REFERENCE-HANDLER-PLACEMENT-2
    @Test
    @DisplayName("@ReferenceData on a record is a build error")
    void rejectsARecord(@TempDir Path classesDir) throws Exception {
        assertRejected(
                classesDir,
                Misuse.NotAnEnumRecord.class.getName(),
                "@ReferenceData is only valid on an enum",
                "is a record",
                TURN_INTO_AN_ENUM_ADVICE);
    }

    // Pins REFERENCE-HANDLER-PLACEMENT-3
    @Test
    @DisplayName("an enum implementing no interface is a build error naming the enum")
    void rejectsAnEnumWithoutAnInterface(@TempDir Path classesDir) throws Exception {
        assertRejected(
                classesDir,
                Misuse.EnumWithoutInterface.class.getName(),
                "implements no interface that extends org.kekrop.reference.KekropReference");
    }

    // Pins REFERENCE-HANDLER-PLACEMENT-3
    @Test
    @DisplayName("an enum whose only interface is unrelated to KekropReference is a build error")
    void rejectsAnEnumWithAnUnrelatedInterface(@TempDir Path classesDir) throws Exception {
        assertRejected(
                classesDir,
                Misuse.EnumWithUnrelatedInterface.class.getName(),
                "implements no interface that extends org.kekrop.reference.KekropReference",
                "java.lang.Runnable");
    }

    // Pins REFERENCE-HANDLER-PLACEMENT-5
    @Test
    @DisplayName(
            "an enum implementing KekropReference itself, with no application interface, is a build error")
    void rejectsAnEnumImplementingOnlyTheBareContract(@TempDir Path classesDir) throws Exception {
        assertRejected(
                classesDir,
                Misuse.EnumBareReference.class.getName(),
                "implements no interface that extends org.kekrop.reference.KekropReference",
                "implementing KekropReference itself is not enough",
                "Declare an application interface such as 'interface Permission extends KekropReference<String>'",
                "because the collection is identified by that interface");
    }

    // Pins REFERENCE-HANDLER-PLACEMENT-7
    @Test
    @DisplayName(
            "one bad @ReferenceData in the build fails the whole run and leaves no partial output behind")
    void aFailedRunWritesNothing(@TempDir Path classesDir) throws Exception {
        stage(
                classesDir,
                AuthPermission.class.getName(),
                Misuse.EnumWithoutInterface.class.getName());

        assertThatThrownBy(() -> run(classesDir)).isInstanceOf(EngineException.class);

        assertThat(classesDir.resolve(SERVICES_FILE)).doesNotExist();
        assertThat(
                        classesDir.resolve(
                                "org/kekrop/reference/handler/fixture/AuthPermission$KekropReferenceRegistration.class"))
                .doesNotExist();
    }

    // Pins REFERENCE-HANDLER-GENERATION-4
    @Test
    @DisplayName(
            "enumClass() returns the raw Class, so the generated class declares exactly one method and no bridge")
    void enumClassHasNoBridgeMethod(@TempDir Path classesDir) throws Exception {
        stage(classesDir, AuthPermission.class.getName());

        run(classesDir);

        try (URLClassLoader loader = isolated(classesDir)) {
            Class<?> registration =
                    loader.loadClass(
                            AuthPermission.class.getName() + "$KekropReferenceRegistration");
            assertThat(registration.getDeclaredMethods())
                    .singleElement()
                    .satisfies(method -> {
                        assertThat(method.getName()).isEqualTo("enumClass");
                        assertThat(method.getReturnType()).isEqualTo(Class.class);
                        assertThat(method.isBridge()).isFalse();
                        assertThat(method.isSynthetic()).isFalse();
                    });
            assertThat(ReferenceRegistration.class.getMethod("enumClass").getReturnType())
                    .isEqualTo(Class.class);
        }
    }

    // Pins REFERENCE-HANDLER-GENERATION-5
    @Test
    @DisplayName("the annotated enum's class file is byte-identical after the run")
    void theAnnotatedEnumIsNeverTouched(@TempDir Path classesDir) throws Exception {
        stage(classesDir, AuthPermission.class.getName(), BillingPermission.class.getName());
        Path authFile =
                classesDir.resolve(AuthPermission.class.getName().replace('.', '/') + ".class");
        Path billingFile =
                classesDir.resolve(BillingPermission.class.getName().replace('.', '/') + ".class");
        byte[] authBefore = Files.readAllBytes(authFile);
        byte[] billingBefore = Files.readAllBytes(billingFile);

        run(classesDir);

        assertThat(Files.readAllBytes(authFile)).isEqualTo(authBefore);
        assertThat(Files.readAllBytes(billingFile)).isEqualTo(billingBefore);
        assertThat(classesDir.resolve(SERVICES_FILE))
                .as("the run did generate its output")
                .exists();
    }

    // Pins REFERENCE-HANDLER-GENERATION-7
    @Test
    @DisplayName("a class already existing under the generated name fails the build")
    void anExistingClassUnderTheGeneratedNameFails(@TempDir Path classesDir) throws Exception {
        stage(classesDir, AuthPermission.class.getName());
        String generated = AuthPermission.class.getName() + "$KekropReferenceRegistration";
        writeClass(classesDir, generated);

        assertThatThrownBy(() -> run(classesDir))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(generated)
                .hasMessageContaining("already exists");
    }

    // Pins REFERENCE-HANDLER-HIERARCHY-4
    @Test
    @DisplayName(
            "an unreadable interface beside a valid reference interface does not hide it: the enum passes")
    void anUnreadableInterfaceDoesNotHideAValidOne(@TempDir Path classesDir) throws Exception {
        // The unreadable interface comes FIRST so a fatal read failure would be hit before the
        // valid one.
        String enumName = SYNTHETIC_PACKAGE + "WithGone";
        writeEnum(classesDir, enumName, GONE_INTERFACE, Permission.class.getName());

        run(classesDir);

        assertThat(Files.readString(classesDir.resolve(SERVICES_FILE), StandardCharsets.UTF_8))
                .isEqualTo(enumName + "$KekropReferenceRegistration\n");
    }

    // Pins REFERENCE-HANDLER-HIERARCHY-4
    @Test
    @DisplayName(
            "with no valid reference interface the error lists the unreadable interface beside the declared ones")
    void withNoValidInterfaceTheErrorListsTheUnreadableOne(@TempDir Path classesDir)
            throws Exception {
        String enumName = SYNTHETIC_PACKAGE + "OnlyGone";
        writeEnum(classesDir, enumName, GONE_INTERFACE);

        assertThatThrownBy(() -> run(classesDir))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining("'" + enumName + "'")
                .hasMessageContaining(
                        "implements no interface that extends org.kekrop.reference.KekropReference")
                .hasMessageContaining("its declared interfaces are [" + GONE_INTERFACE + "]")
                .hasMessageContaining(
                        "could not be read from the build's output or compile classpath: ["
                                + GONE_INTERFACE
                                + "]");
    }

    // Pins REFERENCE-CONTRACT-4
    @Test
    @DisplayName("@ReferenceData carries the KekropTrigger meta-annotation in its class file")
    void referenceDataIsMetaAnnotatedWithKekropTrigger() throws Exception {
        List<String> annotations = new ArrayList<>();
        try (InputStream in = ReferenceData.class.getResourceAsStream("ReferenceData.class")) {
            assertThat(in).isNotNull();
            ClassModel model = ClassFile.of().parse(in.readAllBytes());
            model.findAttribute(Attributes.runtimeVisibleAnnotations())
                    .ifPresent(attribute ->
                            attribute
                                    .annotations()
                                    .forEach(annotation ->
                                            annotations.add(annotation.className().stringValue())));
            model.findAttribute(Attributes.runtimeInvisibleAnnotations())
                    .ifPresent(attribute ->
                            attribute
                                    .annotations()
                                    .forEach(annotation ->
                                            annotations.add(annotation.className().stringValue())));
        }

        assertThat(annotations).contains("Lorg/kekrop/api/KekropTrigger;");
    }

    // === helpers
    // =======================================================================================

    private static final String SYNTHETIC_PACKAGE = "org.kekrop.reference.handler.synthetic.";
    private static final String GONE_INTERFACE = "org.kekrop.reference.handler.synthetic.Gone";

    /** Writes a minimal class file for {@code binaryName} (no members) under {@code classesDir}. */
    private static void writeClass(@NotNull Path classesDir, @NotNull String binaryName)
            throws IOException {
        byte[] bytes =
                ClassFile.of()
                        .build(
                                ClassDesc.of(binaryName),
                                builder ->
                                        builder.withVersion(ClassFile.JAVA_21_VERSION, 0)
                                                .withFlags(
                                                        ClassFile.ACC_PUBLIC
                                                                | ClassFile.ACC_SUPER));
        write(classesDir, binaryName, bytes);
    }

    /**
     * Writes a {@code @ReferenceData} enum class file declaring {@code interfaces} in order — built with the Class-File API
     * so an interface can be named that exists nowhere (neither in the build output nor on the classpath).
     */
    private static void writeEnum(
            @NotNull Path classesDir, @NotNull String binaryName, @NotNull String... interfaces)
            throws IOException {
        String internal = binaryName.replace('.', '/');
        List<ClassDesc> interfaceDescs = Arrays.stream(interfaces).map(ClassDesc::of).toList();
        MethodTypeDesc constructorType =
                MethodTypeDesc.of(
                        ConstantDescs.CD_void, ConstantDescs.CD_String, ConstantDescs.CD_int);
        byte[] bytes =
                ClassFile.of()
                        .build(
                                ClassDesc.of(binaryName),
                                builder -> {
                                    builder.withVersion(ClassFile.JAVA_21_VERSION, 0);
                                    builder.withFlags(
                                            ClassFile.ACC_PUBLIC
                                                    | ClassFile.ACC_FINAL
                                                    | ClassFile.ACC_SUPER
                                                    | ClassFile.ACC_ENUM);
                                    builder.withSuperclass(ConstantDescs.CD_Enum);
                                    builder.withInterfaceSymbols(interfaceDescs);
                                    builder.with(
                                            SignatureAttribute.of(
                                                    ClassSignature.parseFrom(
                                                            "Ljava/lang/Enum<L"
                                                                    + internal
                                                                    + ";>;")));
                                    builder.with(
                                            RuntimeInvisibleAnnotationsAttribute.of(
                                                    Annotation.of(
                                                            ClassDesc.of(
                                                                    ReferenceData.class
                                                                            .getName()))));
                                    builder.withMethodBody(
                                            "<init>",
                                            constructorType,
                                            ClassFile.ACC_PRIVATE,
                                            code ->
                                                    code.aload(0)
                                                            .aload(1)
                                                            .iload(2)
                                                            .invokespecial(
                                                                    ConstantDescs.CD_Enum,
                                                                    "<init>",
                                                                    constructorType)
                                                            .return_());
                                });
        write(classesDir, binaryName, bytes);
    }

    private static void write(
            @NotNull Path classesDir, @NotNull String binaryName, byte @NotNull [] bytes)
            throws IOException {
        Path target = classesDir.resolve(binaryName.replace('.', '/') + ".class");
        Files.createDirectories(target.getParent());
        Files.write(target, bytes);
    }

    private void assertRejected(
            @NotNull Path classesDir, @NotNull String binaryName, @NotNull String... messageParts)
            throws IOException {
        stage(classesDir, binaryName);

        assertThatThrownBy(() -> run(classesDir))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining("'" + binaryName + "'")
                .satisfies(e -> {
                    for (String part : messageParts) {
                        assertThat(e).hasMessageContaining(part);
                    }
                });
    }

    /** Runs the production engine over {@code classesDir}, discovering handlers from the test class path. */
    private void run(@NotNull Path classesDir) {
        new KekropEngine().run(new EngineInput(classesDir, getClass().getClassLoader()));
    }

    /**
     * Copies each named type's compiled {@code .class} (the exact bytes javac produced) into
     * {@code classesDir}, preserving its package directory.
     */
    private void stage(@NotNull Path classesDir, @NotNull String... binaryNames)
            throws IOException {
        for (String binaryName : binaryNames) {
            String resource = binaryName.replace('.', '/') + ".class";
            try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
                assertThat(in).as("compiled fixture " + resource).isNotNull();
                Path target = classesDir.resolve(resource);
                Files.createDirectories(target.getParent());
                Files.copy(in, target);
            }
        }
    }

    /**
     * A loader that prefers the scratch output and falls back to the test class path for everything else.
     * Child-first for what was staged, so an enum and its generated registration share ONE runtime package
     * — as they do in a real application — which a package-private enum's class literal depends on.
     */
    @NotNull
    private URLClassLoader isolated(@NotNull Path classesDir) throws IOException {
        return new URLClassLoader(
                new URL[] {classesDir.toUri().toURL()}, getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve)
                    throws ClassNotFoundException {
                synchronized (getClassLoadingLock(name)) {
                    Class<?> loaded = findLoadedClass(name);
                    if (loaded == null) {
                        try {
                            loaded = findClass(name);
                        } catch (ClassNotFoundException notStaged) {
                            return super.loadClass(name, resolve);
                        }
                    }
                    if (resolve) {
                        resolveClass(loaded);
                    }
                    return loaded;
                }
            }
        };
    }

    /** Binary names of the enums every {@link ReferenceRegistration} {@code ServiceLoader} finds in {@code loader} names. */
    @NotNull
    private static List<String> discoveredEnumNames(@NotNull ClassLoader loader) {
        List<String> named = new ArrayList<>();
        for (ReferenceRegistration registration :
                ServiceLoader.load(ReferenceRegistration.class, loader)) {
            named.add(registration.enumClass().getName());
        }
        return named;
    }

    private static void assertJvmValid(@NotNull Path classFile) throws IOException {
        BytecodeAssertions.assertValid(Files.readAllBytes(classFile));
    }
}
