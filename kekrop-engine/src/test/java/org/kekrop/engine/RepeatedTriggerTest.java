package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;
import static org.kekrop.engine.TriggerTestSupport.copyCompiledClassInto;
import static org.kekrop.engine.TriggerTestSupport.isolatedHandlers;
import static org.kekrop.engine.TriggerTestSupport.noHandlers;

import java.io.IOException;
import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.ClassFile;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.engine.TriggerTestSupport.CapturingLog;
import org.kekrop.engine.fixture.repeated.HiddenTagArrayOnClass;
import org.kekrop.engine.fixture.repeated.HiddenTagArrayOnInterface;
import org.kekrop.engine.fixture.repeated.HiddenTagHandler;
import org.kekrop.engine.fixture.repeated.HiddenTagListHandler;
import org.kekrop.engine.fixture.repeated.HiddenTagOnClass;
import org.kekrop.engine.fixture.repeated.HiddenTagOnInterface;
import org.kekrop.engine.fixture.repeated.LookAlikeOnClass;
import org.kekrop.engine.fixture.repeated.LookAlikeOnInterface;
import org.kekrop.engine.fixture.repeated.PrivateTags;
import org.kekrop.engine.fixture.repeated.RepeatedOnClass;
import org.kekrop.engine.fixture.repeated.RepeatedOnEnum;
import org.kekrop.engine.fixture.repeated.RepeatedOnInterface;
import org.kekrop.engine.fixture.repeated.RepeatedThenSingleOnInterface;
import org.kekrop.engine.fixture.repeated.ShyTagHandler;
import org.kekrop.engine.fixture.repeated.ShyTagListHandler;
import org.kekrop.engine.fixture.repeated.ShyTagOnClass;
import org.kekrop.engine.fixture.repeated.ShyTagOnInterface;
import org.kekrop.engine.fixture.repeated.SingleAndRepeatedOnClass;
import org.kekrop.engine.fixture.repeated.SingleOnClass;
import org.kekrop.engine.fixture.repeated.Tag;
import org.kekrop.engine.fixture.repeated.TagHandler;
import org.kekrop.engine.fixture.repeated.TagListHandler;

/**
 * The black-box oracle for trigger annotations that are repeated, so that javac wraps them in their
 * {@code @Repeatable} container: both the forgotten-handler warning and the failure on a member the model
 * does not represent. Fixtures are real compiled classes, except the one javac cannot produce.
 */
@DisplayName("KekropEngine.run recognizes a repeated trigger annotation through its container")
class RepeatedTriggerTest {

    // --- repeated trigger annotations (the javac container)
    // ------------------------------------------

    // Pins ENGINE-DIAGNOSTIC-2.
    @Test
    @DisplayName("a trigger repeated on one method yields one WARN naming the element annotation")
    void repeatedTriggerYieldsOneWarnNamingTheElement(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        copyCompiledClassInto(classesDir, RepeatedOnClass.class);
        CapturingLog log = new CapturingLog();
        ClassLoader handlers = noHandlers(serviceDir);

        new KekropEngine(log).run(new EngineInput(classesDir, handlers));

        assertThat(log.warns).hasSize(1);
        assertThat(log.warns.getFirst())
                .contains("@" + Tag.class.getName())
                .contains("RepeatedOnClass.class")
                .doesNotContain("$List");
    }

    // Pins ENGINE-DIAGNOSTIC-5.
    @Test
    @DisplayName("a loaded handler of the element annotation silences a repeated trigger")
    void elementHandlerSilencesRepeatedTrigger(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        copyCompiledClassInto(classesDir, RepeatedOnClass.class);
        CapturingLog log = new CapturingLog();
        ClassLoader handlers = isolatedHandlers(serviceDir, TagHandler.class.getName());

        new KekropEngine(log).run(new EngineInput(classesDir, handlers));

        assertThat(log.warns).isEmpty();
    }

    // Pins ENGINE-DIAGNOSTIC-5.
    @Test
    @DisplayName("a loaded handler of the container silences a repeated trigger")
    void containerHandlerSilencesRepeatedTrigger(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        copyCompiledClassInto(classesDir, RepeatedOnClass.class);
        CapturingLog log = new CapturingLog();
        ClassLoader handlers = isolatedHandlers(serviceDir, TagListHandler.class.getName());

        new KekropEngine(log).run(new EngineInput(classesDir, handlers));

        assertThat(log.warns).isEmpty();
    }

    // Pins ENGINE-DIAGNOSTIC-2.
    @Test
    @DisplayName("an array of triggers that is not the @Repeatable container is no trigger")
    void lookAlikeContainerYieldsNoWarn(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        copyCompiledClassInto(classesDir, LookAlikeOnClass.class);
        CapturingLog log = new CapturingLog();
        ClassLoader handlers = noHandlers(serviceDir);

        new KekropEngine(log).run(new EngineInput(classesDir, handlers));

        assertThat(log.warns).isEmpty();
    }

    // Pins ENGINE-DIAGNOSTIC-3.
    @Test
    @DisplayName("the same trigger once and repeated on members of one class yields one WARN")
    void singleAndRepeatedOnOneClassYieldOneWarn(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        copyCompiledClassInto(classesDir, SingleAndRepeatedOnClass.class);
        CapturingLog log = new CapturingLog();
        ClassLoader handlers = noHandlers(serviceDir);

        new KekropEngine(log).run(new EngineInput(classesDir, handlers));

        assertThat(log.warns).hasSize(1);
        assertThat(log.warns.getFirst())
                .contains("@" + Tag.class.getName())
                .doesNotContain("$List");
    }

    // Pins ENGINE-DIAGNOSTIC-3.
    @Test
    @DisplayName("a single use in one class and a repeated use in another yield one WARN")
    void singleAndRepeatedOnTwoClassesYieldOneWarn(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        copyCompiledClassInto(classesDir, SingleOnClass.class);
        copyCompiledClassInto(classesDir, RepeatedOnClass.class);
        CapturingLog log = new CapturingLog();
        ClassLoader handlers = noHandlers(serviceDir);

        new KekropEngine(log).run(new EngineInput(classesDir, handlers));

        assertThat(log.warns).hasSize(1);
        assertThat(log.warns.getFirst())
                .contains("@" + Tag.class.getName())
                .doesNotContain("$List");
    }

    // --- repeatable triggers that are not public
    // ----------------------------------------------------

    private static final String REPEATED = "org.kekrop.engine.fixture.repeated.";

    /** A repeated trigger that is not public: the class using it and the two possible handlers. */
    private record Hidden(
            @NotNull String name,
            @NotNull Class<?> user,
            @NotNull String element,
            @NotNull Class<?> elementHandler,
            @NotNull Class<?> containerHandler) {}

    private static @NotNull List<Hidden> hiddenTriggers() {
        return List.of(
                new Hidden(
                        "package-private",
                        HiddenTagOnClass.class,
                        REPEATED + "HiddenTag",
                        HiddenTagHandler.class,
                        HiddenTagListHandler.class),
                new Hidden(
                        "nested private",
                        PrivateTags.OnClass.class,
                        REPEATED + "PrivateTags$Tag",
                        PrivateTags.TagHandler.class,
                        PrivateTags.ListHandler.class),
                new Hidden(
                        "public with a package-private container",
                        ShyTagOnClass.class,
                        REPEATED + "ShyTag",
                        ShyTagHandler.class,
                        ShyTagListHandler.class));
    }

    // Pins ENGINE-DIAGNOSTIC-2.
    @TestFactory
    @DisplayName("a repeated non-public trigger yields one WARN naming the element annotation")
    Stream<DynamicTest> repeatedNonPublicTriggerYieldsOneWarn(@TempDir Path root) {
        return hiddenTriggers().stream()
                .map(hidden ->
                        dynamicTest(
                                hidden.name(),
                                () -> {
                                    Path work = Files.createDirectory(root.resolve(hidden.name()));
                                    Path classes = Files.createDirectory(work.resolve("classes"));
                                    copyCompiledClassInto(classes, hidden.user());
                                    CapturingLog log = new CapturingLog();
                                    ClassLoader handlers = noHandlers(work);

                                    new KekropEngine(log).run(new EngineInput(classes, handlers));

                                    assertThat(log.warns).hasSize(1);
                                    assertThat(log.warns.getFirst())
                                            .contains("@" + hidden.element() + " ");
                                }));
    }

    // Pins ENGINE-DIAGNOSTIC-5.
    @TestFactory
    @DisplayName("a handler of the element or of the container silences a non-public trigger")
    Stream<DynamicTest> handlersSilenceRepeatedNonPublicTrigger(@TempDir Path root) {
        return hiddenTriggers().stream()
                .flatMap(hidden ->
                        Stream.of(hidden.elementHandler(), hidden.containerHandler())
                                .map(handler ->
                                        dynamicTest(
                                                hidden.name() + ", " + handler.getSimpleName(),
                                                () -> assertSilent(root, hidden.user(), handler))));
    }

    // Pins ENGINE-DIAGNOSTIC-2.
    @TestFactory
    @DisplayName("a non-public array of triggers that is not their container yields no WARN")
    Stream<DynamicTest> nonPublicLookAlikeYieldsNoWarn(@TempDir Path root) {
        return Stream.of(HiddenTagArrayOnClass.class, PrivateTags.LookAlikeOnClass.class)
                .map(user ->
                        dynamicTest(user.getSimpleName(), () -> assertSilent(root, user, null)));
    }

    private void assertSilent(
            @NotNull Path root, @NotNull Class<?> user, @Nullable Class<?> handler)
            throws Exception {
        Path work = Files.createTempDirectory(root, "case");
        Path classes = Files.createDirectory(work.resolve("classes"));
        copyCompiledClassInto(classes, user);
        CapturingLog log = new CapturingLog();
        ClassLoader handlers =
                handler == null ? noHandlers(work) : isolatedHandlers(work, handler.getName());

        new KekropEngine(log).run(new EngineInput(classes, handlers));

        assertThat(log.warns).isEmpty();
    }

    // Pins ENGINE-UNMODELLED-1.
    @Test
    @DisplayName("a repeated trigger on a static interface method fails naming the element")
    void repeatedTriggerOnInterfaceMethodFails(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        copyCompiledClassInto(classesDir, RepeatedOnInterface.class);
        ClassLoader loader = noHandlers(serviceDir);

        assertThatThrownBy(() -> run(classesDir, loader))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining("RepeatedOnInterface.class")
                .hasMessageContaining("'job'")
                .hasMessageContaining("@" + Tag.class.getName())
                .hasMessageNotContaining("$List");
    }

    // Pins ENGINE-UNMODELLED-1.
    @Test
    @DisplayName("a repeated trigger on an enum method fails naming the element")
    void repeatedTriggerOnEnumMethodFails(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        copyCompiledClassInto(classesDir, RepeatedOnEnum.class);
        ClassLoader loader = noHandlers(serviceDir);

        assertThatThrownBy(() -> run(classesDir, loader))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining("RepeatedOnEnum.class")
                .hasMessageContaining("'job'")
                .hasMessageContaining("@" + Tag.class.getName())
                .hasMessageNotContaining("$List");
    }

    // Pins ENGINE-UNMODELLED-1.
    @Test
    @DisplayName("a repeated trigger on a concrete annotation type method fails naming the element")
    void repeatedTriggerOnAnnotationTypeMethodFails(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        stageAnnotationTypeWithRepeatedTrigger(classesDir);
        ClassLoader loader = noHandlers(serviceDir);

        assertThatThrownBy(() -> run(classesDir, loader))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining("RepeatedOnAnnotationType.class")
                .hasMessageContaining("'job'")
                .hasMessageContaining("@" + Tag.class.getName())
                .hasMessageNotContaining("$List");
    }

    // Pins ENGINE-UNMODELLED-1.
    @Test
    @DisplayName("with a repeated and a single use, the first offending member is reported")
    void firstOffendingMemberIsReportedWhenItRepeatsTheTrigger(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        copyCompiledClassInto(classesDir, RepeatedThenSingleOnInterface.class);
        ClassLoader loader = noHandlers(serviceDir);

        assertThatThrownBy(() -> run(classesDir, loader))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining("'twice'")
                .hasMessageContaining("@" + Tag.class.getName())
                .hasMessageNotContaining("$List");
    }

    // Pins ENGINE-UNMODELLED-3.
    @Test
    @DisplayName("an array of triggers that is not the @Repeatable container does not fail the run")
    void lookAlikeContainerIsIgnored(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        copyCompiledClassInto(classesDir, LookAlikeOnInterface.class);
        ClassLoader loader = noHandlers(serviceDir);

        assertThatCode(() -> run(classesDir, loader)).doesNotThrowAnyException();
    }

    // Pins ENGINE-UNMODELLED-1.
    @TestFactory
    @DisplayName("a repeated non-public trigger on an interface method fails naming the element")
    Stream<DynamicTest> repeatedNonPublicTriggerFails(@TempDir Path root) {
        String repeated = "org.kekrop.engine.fixture.repeated.";
        return Stream.of(
                        Map.entry(HiddenTagOnInterface.class, repeated + "HiddenTag"),
                        Map.entry(PrivateTags.OnInterface.class, repeated + "PrivateTags$Tag"),
                        Map.entry(ShyTagOnInterface.class, repeated + "ShyTag"))
                .map(site ->
                        dynamicTest(
                                site.getKey().getSimpleName(),
                                () -> {
                                    Path work = Files.createTempDirectory(root, "case");
                                    Path classes = Files.createDirectory(work.resolve("classes"));
                                    copyCompiledClassInto(classes, site.getKey());
                                    ClassLoader loader = noHandlers(work);

                                    assertThatThrownBy(() -> run(classes, loader))
                                            .isInstanceOf(EngineException.class)
                                            .hasMessageContaining("'job'")
                                            .hasMessageContaining("@" + site.getValue() + ",");
                                }));
    }

    // Pins ENGINE-UNMODELLED-3.
    @TestFactory
    @DisplayName("a non-public array of triggers that is not their container does not fail the run")
    Stream<DynamicTest> nonPublicLookAlikeIsIgnored(@TempDir Path root) {
        return Stream.of(HiddenTagArrayOnInterface.class, PrivateTags.LookAlikeOnInterface.class)
                .map(user ->
                        dynamicTest(
                                user.getSimpleName(),
                                () -> {
                                    Path work = Files.createTempDirectory(root, "case");
                                    Path classes = Files.createDirectory(work.resolve("classes"));
                                    copyCompiledClassInto(classes, user);
                                    ClassLoader loader = noHandlers(work);

                                    assertThatCode(() -> run(classes, loader))
                                            .doesNotThrowAnyException();
                                }));
    }

    // javac forbids a concrete method in an annotation type, so this shape has to be generated.
    private static void stageAnnotationTypeWithRepeatedTrigger(@NotNull Path classesDir)
            throws IOException {
        String name = "org/kekrop/engine/fixture/repeated/RepeatedOnAnnotationType";
        AnnotationValue[] uses = {
            AnnotationValue.ofAnnotation(tagUse("a")), AnnotationValue.ofAnnotation(tagUse("b"))
        };
        Annotation container =
                Annotation.of(
                        Tag.List.class.describeConstable().orElseThrow(),
                        AnnotationElement.of("value", AnnotationValue.ofArray(uses)));
        byte[] bytes =
                ClassFile.of()
                        .build(
                                ClassDesc.ofInternalName(name),
                                type ->
                                        type.withFlags(
                                                        ClassFile.ACC_PUBLIC
                                                                | ClassFile.ACC_INTERFACE
                                                                | ClassFile.ACC_ABSTRACT
                                                                | ClassFile.ACC_ANNOTATION)
                                                .withInterfaceSymbols(
                                                        ClassDesc.of(
                                                                "java.lang.annotation.Annotation"))
                                                .withMethod(
                                                        "job",
                                                        MethodTypeDesc.of(ConstantDescs.CD_void),
                                                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                                                        method ->
                                                                method.with(
                                                                                RuntimeVisibleAnnotationsAttribute
                                                                                        .of(
                                                                                                container))
                                                                        .withCode(
                                                                                CodeBuilder
                                                                                        ::return_)));
        BytecodeAssertions.assertValid(bytes);
        Path target = classesDir.resolve(name + ".class");
        Files.createDirectories(target.getParent());
        Files.write(target, bytes);
    }

    @NotNull
    private static Annotation tagUse(@NotNull String value) {
        return Annotation.of(
                Tag.class.describeConstable().orElseThrow(),
                AnnotationElement.ofString("value", value));
    }

    private static void run(@NotNull Path classesDir, @NotNull ClassLoader loader) {
        new KekropEngine(new CapturingLog()).run(new EngineInput(classesDir, loader));
    }
}
