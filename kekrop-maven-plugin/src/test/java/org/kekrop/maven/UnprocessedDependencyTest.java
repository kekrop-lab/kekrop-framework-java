package org.kekrop.maven;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;
import static org.kekrop.maven.UnprocessedFixtures.MARKER_PATH;
import static org.kekrop.maven.UnprocessedFixtures.PREFIX;
import static org.kekrop.maven.UnprocessedFixtures.artifact;
import static org.kekrop.maven.UnprocessedFixtures.locationOf;
import static org.kekrop.maven.UnprocessedFixtures.snapshot;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.apache.maven.plugin.MojoExecutionException;
import org.assertj.core.api.Assertions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.database.TableSuperclass;
import org.kekrop.engine.KekropEngine;

/**
 * The check of {@code generate} for dependencies that carry trigger annotations and were never processed
 * by the plugin. Every scenario drives the real Mojo over real jars and output directories. The trigger
 * annotations the fixtures declare have no handler.
 */
@DisplayName("generate: unprocessed dependencies")
class UnprocessedDependencyTest {

    private static final Map<String, String> ANNOTATIONS =
            Map.of(
                    "fx.ann.Marked",
                    """
                    package fx.ann;
                    import java.lang.annotation.*;
                    @org.kekrop.api.KekropTrigger
                    @Retention(RetentionPolicy.CLASS)
                    public @interface Marked {}
                    """,
                    "fx.ann.Loud",
                    """
                    package fx.ann;
                    import java.lang.annotation.*;
                    @org.kekrop.api.KekropTrigger
                    @Retention(RetentionPolicy.RUNTIME)
                    public @interface Loud {}
                    """,
                    "fx.ann.Route",
                    """
                    package fx.ann;
                    import java.lang.annotation.*;
                    @org.kekrop.api.KekropTrigger
                    @Retention(RetentionPolicy.CLASS)
                    @Repeatable(Routes.class)
                    public @interface Route { String value(); }
                    """,
                    "fx.ann.Routes",
                    """
                    package fx.ann;
                    import java.lang.annotation.*;
                    @Retention(RetentionPolicy.CLASS)
                    public @interface Routes { Route[] value(); }
                    """,
                    "fx.ann.Bundle",
                    """
                    package fx.ann;
                    import java.lang.annotation.*;
                    @Retention(RetentionPolicy.CLASS)
                    public @interface Bundle { Route[] value(); }
                    """,
                    "fx.ann.Note",
                    """
                    package fx.ann;
                    import java.lang.annotation.*;
                    @Retention(RetentionPolicy.CLASS)
                    @Repeatable(Notes.class)
                    public @interface Note {}
                    """,
                    "fx.ann.Notes",
                    """
                    package fx.ann;
                    import java.lang.annotation.*;
                    @Retention(RetentionPolicy.CLASS)
                    public @interface Notes { Note[] value(); }
                    """,
                    "fx.ann.Component",
                    """
                    package fx.ann;
                    import java.lang.annotation.*;
                    @org.kekrop.api.KekropTrigger
                    @Retention(RetentionPolicy.CLASS)
                    @Target(ElementType.RECORD_COMPONENT)
                    public @interface Component {}
                    """);

    private UnprocessedFixtures fixtures;

    private Path annotations;

    @BeforeEach
    void compileAnnotations(@TempDir @NotNull Path directory) throws IOException {
        fixtures = new UnprocessedFixtures(directory);
        annotations = fixtures.jar(fixtures.compile("annotations", ANNOTATIONS));
    }

    // Pins MAVEN-PLUGIN-UNPROCESSED-3
    // Pins MAVEN-PLUGIN-UNPROCESSED-5
    @Test
    @DisplayName(
            "a forgotten jar fails the build naming coordinates, class, annotation and the fix")
    void forgottenJarFails() throws IOException {
        Path forgotten = fixtures.jar(annotated("colors", "@fx.ann.Marked public enum Color {}"));
        var module = moduleWith(forgotten);
        Files.createDirectories(module.classes());

        Throwable thrown = catchThrowable(module::generate);

        assertThat(thrown)
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageStartingWith(PREFIX)
                .hasMessageContaining("fx.group:forgotten:1.2.3")
                .hasMessageContaining("fx.lib.Color")
                .hasMessageContaining("fx.ann.Marked")
                .hasMessageContaining("generate")
                .hasMessageContaining("kekrop-maven-plugin");
    }

    // Pins MAVEN-PLUGIN-UNPROCESSED-3
    @Test
    @DisplayName("a forgotten reactor output directory fails the build like a jar")
    void forgottenOutputDirectoryFails() throws IOException {
        Path forgotten = annotated("colors", "@fx.ann.Marked public enum Color {}");
        var module = moduleWith(forgotten);
        Files.createDirectories(module.classes());

        Throwable thrown = catchThrowable(module::generate);

        assertThat(thrown)
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageStartingWith(PREFIX)
                .hasMessageContaining("fx.group:forgotten:1.2.3")
                .hasMessageContaining("fx.lib.Color");
    }

    // Pins MAVEN-PLUGIN-UNPROCESSED-4
    @TestFactory
    @DisplayName("a trigger annotation at any declaration site is a finding")
    Stream<DynamicTest> everyDeclarationSiteIsFound() {
        return Stream.of(
                        site("field", "public class Color { @fx.ann.Marked int shade; }", "Marked"),
                        site(
                                "method",
                                "public class Color { @fx.ann.Marked void paint() {} }",
                                "Marked"),
                        site(
                                "parameter",
                                "public class Color { void paint(@fx.ann.Marked int shade) {} }",
                                "Marked"),
                        site(
                                "record component",
                                "public record Color(@fx.ann.Component int shade) {}",
                                "Component"),
                        site("runtime visible", "@fx.ann.Loud public class Color {}", "Loud"))
                .map(site ->
                        dynamicTest(
                                site.name(),
                                () -> {
                                    Path dependency =
                                            annotated(
                                                    site.name().replace(' ', '-'),
                                                    site.declaration());
                                    var module = moduleWith(fixtures.jar(dependency));
                                    Files.createDirectories(module.classes());

                                    Throwable thrown = catchThrowable(module::generate);

                                    assertThat(thrown)
                                            .isInstanceOf(MojoExecutionException.class)
                                            .hasMessageStartingWith(PREFIX)
                                            .hasMessageContaining("fx.lib.Color")
                                            .hasMessageContaining("fx.ann." + site.annotation());
                                }));
    }

    // Pins MAVEN-PLUGIN-UNPROCESSED-4
    @Test
    @DisplayName("a @TableSuperclass donor is a finding like a @Table entity")
    void tableSuperclassDonorIsFound() throws IOException {
        Path database = locationOf(TableSuperclass.class);
        Path donor =
                fixtures.jar(
                        fixtures.compile(
                                "donor",
                                Map.of(
                                        "fx.lib.Donor",
                                        "package fx.lib; @org.kekrop.database.TableSuperclass "
                                                + "public abstract class Donor {}"),
                                database));
        var module =
                fixtures.module(
                        artifact("forgotten", donor, "compile"),
                        artifact("database", database, "compile"));
        Files.createDirectories(module.classes());

        Throwable thrown = catchThrowable(module::generate);

        assertThat(thrown)
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageStartingWith(PREFIX)
                .hasMessageContaining("fx.lib.Donor")
                .hasMessageContaining("org.kekrop.database.TableSuperclass");
    }

    // Pins MAVEN-PLUGIN-UNPROCESSED-5
    @Test
    @DisplayName("two forgotten dependencies appear in one message")
    void twoForgottenDependenciesShareOneMessage() throws IOException {
        Path first = fixtures.jar(annotated("first", "@fx.ann.Marked public class Color {}"));
        Path second =
                fixtures.jar(
                        fixtures.compile(
                                "second",
                                Map.of(
                                        "fx.other.Shape",
                                        "package fx.other; @fx.ann.Loud public class Shape {}"),
                                annotations));
        var module =
                fixtures.module(
                        artifact("annotations", annotations, "compile"),
                        artifact("first", first, "compile"),
                        artifact("second", second, "provided"));
        Files.createDirectories(module.classes());

        Throwable thrown = catchThrowable(module::generate);

        assertThat(thrown)
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageStartingWith(PREFIX)
                .hasMessageContaining("fx.group:first:1.2.3")
                .hasMessageContaining("fx.lib.Color")
                .hasMessageContaining("fx.group:second:1.2.3")
                .hasMessageContaining("fx.other.Shape");
    }

    // Pins MAVEN-PLUGIN-UNPROCESSED-6
    @Test
    @DisplayName("a failed check restores nothing and writes nothing")
    void failedCheckLeavesTheOutputUntouched() throws IOException {
        Path forgotten = fixtures.jar(annotated("colors", "@fx.ann.Marked public class Color {}"));
        var module = moduleWith(forgotten);
        Path output = Files.createDirectories(module.classes());
        Path classFile = output.resolve("Woven.class");
        Path state = module.build().resolve("kekrop");
        Path pristine = state.resolve("pristine");
        Path index = state.resolve("pristine-index.properties");
        Files.writeString(classFile, "compiled", StandardCharsets.UTF_8);
        Map<String, String> before = PristineStore.beforeGenerate(output, pristine, index);
        Files.writeString(classFile, "woven by an earlier run", StandardCharsets.UTF_8);
        PristineStore.afterGenerate(output, pristine, index, before);
        Map<String, byte[]> outputBefore = snapshot(output);
        Map<String, byte[]> stateBefore = snapshot(state);

        Throwable thrown = catchThrowable(module::generate);

        assertThat(thrown)
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageStartingWith(PREFIX);
        assertThat(snapshot(output)).usingRecursiveComparison().isEqualTo(outputBefore);
        assertThat(snapshot(state)).usingRecursiveComparison().isEqualTo(stateBefore);
    }

    // Pins MAVEN-PLUGIN-UNPROCESSED-6
    // Pins MAVEN-PLUGIN-GENERATE-8
    @Test
    @DisplayName("a module without an output directory is checked too and gets none")
    void moduleWithoutOutputDirectoryIsChecked() throws IOException {
        Path forgotten = fixtures.jar(annotated("colors", "@fx.ann.Marked public class Color {}"));
        var module = moduleWith(forgotten);

        Throwable thrown = catchThrowable(module::generate);

        assertThat(thrown)
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageStartingWith(PREFIX)
                .hasMessageContaining("fx.lib.Color");
        assertThat(module.classes()).doesNotExist();
    }

    // Pins MAVEN-PLUGIN-GENERATE-8
    @Test
    @DisplayName("a module without an output directory and with sound dependencies succeeds")
    void moduleWithoutOutputDirectorySucceeds() {
        var module = fixtures.module(artifact("annotations", annotations, "compile"));

        assertThatCode(module::generate).doesNotThrowAnyException();

        assertThat(module.classes()).doesNotExist();
    }

    // Pins MAVEN-PLUGIN-UNPROCESSED-9
    @Test
    @DisplayName("an unmarked registrar jar with triggers gets this check's error only")
    void forgottenEntityModuleGetsThisErrorOnly() throws IOException {
        Path classes = annotated("entities", "@fx.ann.Marked public class Color {}");
        Path services = Files.createDirectories(classes.resolve("META-INF/services"));
        Files.writeString(
                services.resolve("org.kekrop.database.core.metadata.KekropEntityRegistrar"),
                "fx.lib.Registrar\n",
                StandardCharsets.UTF_8);
        var module = moduleWith(fixtures.jar(classes));
        Files.createDirectories(module.classes());

        Throwable thrown = catchThrowable(module::generate);

        assertThat(thrown)
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageStartingWith(PREFIX)
                .hasNoCause();
    }

    // Pins MAVEN-PLUGIN-UNPROCESSED-3
    @Test
    @DisplayName("a dependency that holds the marker is skipped, jar or directory")
    void markedDependencyIsSkipped() throws IOException {
        Path classes = annotated("colors", "@fx.ann.Marked public class Color {}");
        Path marker = classes.resolve(MARKER_PATH);
        Files.createDirectories(marker.getParent());
        Files.writeString(marker, "processed=true\n", StandardCharsets.UTF_8);
        var jarModule = moduleWith(fixtures.jar(classes));
        Files.createDirectories(jarModule.classes());
        var directoryModule = moduleWith(classes);

        assertThatCode(jarModule::generate).doesNotThrowAnyException();
        assertThatCode(directoryModule::generate).doesNotThrowAnyException();
    }

    // Pins MAVEN-PLUGIN-UNPROCESSED-3
    @Test
    @DisplayName("the module's own annotated output is never a finding")
    void ownOutputIsNeverAFinding() throws IOException {
        var module = fixtures.module(artifact("annotations", annotations, "compile"));
        Path own = annotated("own", "@fx.ann.Marked public class Color {}");
        Path output = Files.createDirectories(module.classes().resolve("fx/lib"));
        Files.copy(own.resolve("fx/lib/Color.class"), output.resolve("Color.class"));

        assertThatCode(module::generate).doesNotThrowAnyException();
    }

    // Pins MAVEN-PLUGIN-UNPROCESSED-4
    // Pins MAVEN-PLUGIN-UNPROCESSED-7
    @Test
    @DisplayName("declared-only triggers, absent annotation types and third-party jars pass")
    void dependenciesWithoutTriggersPass() throws IOException {
        Path orphan = fixtures.jar(annotated("orphan", "@fx.ann.Marked public class Color {}"));
        // No annotations jar on this classpath, so fx.ann.Marked is an absent type.
        var absentType = fixtures.module(artifact("orphan", orphan, "compile"));
        Files.createDirectories(absentType.classes());
        var thirdParty =
                fixtures.module(
                        artifact("annotations", annotations, "compile"),
                        artifact("assertj", locationOf(Assertions.class), "compile"),
                        artifact("engine", locationOf(KekropEngine.class), "compile"));

        assertThatCode(absentType::generate).doesNotThrowAnyException();
        assertThatCode(thirdParty::generate).doesNotThrowAnyException();
    }

    // Pins MAVEN-PLUGIN-UNPROCESSED-7
    @Test
    @DisplayName("unreadable classes and annotation types pass and are not logged")
    void unreadableClassesPassSilently() throws IOException, MojoExecutionException {
        Path classes = annotated("broken", "public class Color {}");
        byte[] future = Files.readAllBytes(classes.resolve("fx/lib/Color.class"));
        future[6] = 0;
        future[7] = (byte) 200;
        Files.write(classes.resolve("fx/lib/FromTheFuture.class"), future);
        Files.writeString(classes.resolve("fx/lib/Garbage.class"), "not a class");
        Path user = annotated("user", "@fx.ann.Marked public class Color {}");
        Path brokenType = fixtures.compile("unreadable-type", ANNOTATIONS);
        Files.writeString(brokenType.resolve("fx/ann/Marked.class"), "not a class");
        var module =
                fixtures.module(
                        artifact("annotations", annotations, "compile"),
                        artifact("broken", fixtures.jar(classes), "compile"));
        Files.createDirectories(module.classes());
        var unreadableType =
                fixtures.module(
                        artifact("unreadable-type", brokenType, "compile"),
                        artifact("user", fixtures.jar(user), "compile"));

        List<String> log = module.generate();

        assertThat(log)
                .noneMatch(line -> line.contains("FromTheFuture") || line.contains("Garbage"))
                .noneMatch(line -> line.contains("broken"));
        assertThatCode(unreadableType::generate).doesNotThrowAnyException();
    }

    // Pins MAVEN-PLUGIN-UNPROCESSED-7
    @Test
    @DisplayName("an unreadable class does not hide a triggered class beside it")
    void unreadableClassDoesNotHideAFinding() throws IOException {
        Path classes = annotated("mixed", "@fx.ann.Marked public class Color {}");
        Files.writeString(classes.resolve("fx/lib/Aaa.class"), "not a class");
        Files.writeString(classes.resolve("fx/lib/Zzz.class"), "not a class");
        var module = moduleWith(fixtures.jar(classes));
        Files.createDirectories(module.classes());

        Throwable thrown = catchThrowable(module::generate);

        assertThat(thrown)
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageStartingWith(PREFIX)
                .hasMessageContaining("fx.lib.Color");
    }

    // Pins MAVEN-PLUGIN-UNPROCESSED-7
    @Test
    @DisplayName("a jar entry that cannot be read does not hide a triggered class after it")
    void unreadableJarEntryDoesNotHideAFinding() throws IOException {
        Path classes = annotated("damaged", "@fx.ann.Marked public class Color {}");
        var module = moduleWith(jarWithDamagedFirstEntry(classes));
        Files.createDirectories(module.classes());

        Throwable thrown = catchThrowable(module::generate);

        assertThat(thrown)
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageStartingWith(PREFIX)
                .hasMessageContaining("fx.lib.Color");
    }

    // Pins MAVEN-PLUGIN-UNPROCESSED-7
    @Test
    @DisplayName(
            "a jar entry that cannot be read passes and is not logged without triggered classes")
    void unreadableJarEntryPassesSilently() throws IOException, MojoExecutionException {
        Path classes = annotated("damaged", "public class Color {}");
        var module = moduleWith(jarWithDamagedFirstEntry(classes));
        Files.createDirectories(module.classes());

        List<String> log = module.generate();

        assertThat(log).noneMatch(line -> line.contains("Aaa") || line.contains("damaged"));
    }

    /**
     * A jar of the directory's classes preceded by {@code fx/lib/Aaa.class}, whose compressed data is
     * damaged so that reading it throws.
     */
    @NotNull
    private Path jarWithDamagedFirstEntry(@NotNull Path classes) throws IOException {
        Path jar = classes.resolveSibling("damaged.jar");
        String damaged = "fx/lib/Aaa.class";
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new ZipEntry(damaged));
            out.write(Files.readAllBytes(classes.resolve("fx/lib/Color.class")));
            out.closeEntry();
            for (Map.Entry<String, byte[]> file : snapshot(classes).entrySet()) {
                out.putNextEntry(new ZipEntry(file.getKey()));
                out.write(file.getValue());
                out.closeEntry();
            }
        }
        byte[] bytes = Files.readAllBytes(jar);
        // The first local file header: 30 fixed bytes, the name, the extra field, then the data.
        // 0x07 opens a deflate block of the reserved type.
        ByteBuffer header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        bytes[30 + header.getShort(26) + header.getShort(28)] = 0x07;
        Files.write(jar, bytes);

        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry first = zip.entries().nextElement();
            assertThat(first.getName()).isEqualTo(damaged);
            assertThatThrownBy(
                            () -> {
                                try (InputStream in = zip.getInputStream(first)) {
                                    in.readAllBytes();
                                }
                            })
                    .isInstanceOf(IOException.class);
        }
        return jar;
    }

    // Pins MAVEN-PLUGIN-UNPROCESSED-4
    @TestFactory
    @DisplayName("a repeated trigger annotation is a finding naming the element annotation")
    Stream<DynamicTest> repeatedTriggerIsFound() {
        String twice = "@fx.ann.Route(\"/a\") @fx.ann.Route(\"/b\") ";
        return Stream.of(
                        site("method", "public class Color { " + twice + "void find() {} }", ""),
                        site("field", "public class Color { " + twice + "int shade; }", ""),
                        site("class", twice + "public class Color {}", ""))
                .map(site ->
                        dynamicTest(
                                site.name(),
                                () -> {
                                    Path dependency =
                                            annotated(
                                                    "repeated-" + site.name(), site.declaration());
                                    var module = moduleWith(fixtures.jar(dependency));
                                    Files.createDirectories(module.classes());

                                    Throwable thrown = catchThrowable(module::generate);

                                    assertThat(thrown)
                                            .isInstanceOf(MojoExecutionException.class)
                                            .hasMessageStartingWith(PREFIX)
                                            .hasMessageContaining("fx.lib.Color")
                                            .hasMessageContaining("@fx.ann.Route")
                                            .message()
                                            .doesNotContain("fx.ann.Routes");
                                }));
    }

    // Pins MAVEN-PLUGIN-UNPROCESSED-4
    @Test
    @DisplayName("a repeated annotation that is no trigger passes")
    void repeatedPlainAnnotationPasses() throws IOException {
        Path dependency =
                annotated(
                        "plain-repeat",
                        "public class Color { @fx.ann.Note @fx.ann.Note void find() {} }");
        var module = moduleWith(fixtures.jar(dependency));
        Files.createDirectories(module.classes());

        assertThatCode(module::generate).doesNotThrowAnyException();
    }

    // Pins MAVEN-PLUGIN-UNPROCESSED-4
    @Test
    @DisplayName("an array of triggers in an annotation that is not their container passes")
    void arrayOfTriggersOutsideTheContainerPasses() throws IOException {
        Path dependency =
                annotated(
                        "bundle",
                        "public class Color { @fx.ann.Bundle(@fx.ann.Route(\"/a\")) void find() {} }");
        var module = moduleWith(fixtures.jar(dependency));
        Files.createDirectories(module.classes());

        assertThatCode(module::generate).doesNotThrowAnyException();
    }

    // Pins MAVEN-PLUGIN-UNPROCESSED-4
    @TestFactory
    @DisplayName("a repeated non-public trigger is a finding naming the element annotation")
    Stream<DynamicTest> repeatedNonPublicTriggerIsFound() {
        return Stream.of(
                        hidden("package-private", "", "", "fx.lib.Tag"),
                        hidden("public-trigger", "public ", "", "fx.lib.Tag"),
                        nestedPrivate())
                .map(site ->
                        dynamicTest(
                                site.name(),
                                () -> {
                                    Path dependency =
                                            fixtures.compile(
                                                    site.name(), site.sources(), annotations);
                                    var module = moduleWith(fixtures.jar(dependency));
                                    Files.createDirectories(module.classes());

                                    Throwable thrown = catchThrowable(module::generate);

                                    assertThat(thrown)
                                            .isInstanceOf(MojoExecutionException.class)
                                            .hasMessageStartingWith(PREFIX)
                                            .hasMessageContaining("fx.lib.Color")
                                            .hasMessageContaining("@" + site.element() + ")");
                                }));
    }

    // Pins MAVEN-PLUGIN-UNPROCESSED-4
    @Test
    @DisplayName("a non-public array of triggers that is not their container passes")
    void nonPublicArrayOfTriggersOutsideTheContainerPasses() throws IOException {
        Map<String, String> sources = new HashMap<>(hidden("x", "", "", "fx.lib.Tag").sources());
        sources.put(
                "fx.lib.Bag",
                "package fx.lib; " + CLASS_RETENTION + " @interface Bag { Tag[] value(); }");
        sources.put(
                "fx.lib.Color",
                "package fx.lib; public class Color { @Bag(@Tag(\"a\")) void find() {} }");
        var module = moduleWith(fixtures.jar(fixtures.compile("hidden-bag", sources, annotations)));
        Files.createDirectories(module.classes());

        assertThatCode(module::generate).doesNotThrowAnyException();
    }

    private static final String CLASS_RETENTION =
            "@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.CLASS)";

    /** A trigger and its container of the given visibility, repeated on one method of Color. */
    private static @NotNull Hidden hidden(
            @NotNull String name,
            @NotNull String triggerVisibility,
            @NotNull String containerVisibility,
            @NotNull String element) {
        return new Hidden(
                name,
                Map.of(
                        "fx.lib.Tag",
                        "package fx.lib; @org.kekrop.api.KekropTrigger "
                                + CLASS_RETENTION
                                + " @java.lang.annotation.Repeatable(Tags.class) "
                                + triggerVisibility
                                + "@interface Tag { String value(); }",
                        "fx.lib.Tags",
                        "package fx.lib; "
                                + CLASS_RETENTION
                                + " "
                                + containerVisibility
                                + "@interface Tags { Tag[] value(); }",
                        "fx.lib.Color",
                        "package fx.lib; public class Color "
                                + "{ @Tag(\"a\") @Tag(\"b\") void find() {} }"),
                element);
    }

    private static @NotNull Hidden nestedPrivate() {
        return new Hidden(
                "nested-private",
                Map.of(
                        "fx.lib.Color",
                        "package fx.lib; public class Color { "
                                + "@org.kekrop.api.KekropTrigger "
                                + CLASS_RETENTION
                                + " @java.lang.annotation.Repeatable(Tags.class) "
                                + "private @interface Tag { String value(); } "
                                + CLASS_RETENTION
                                + " private @interface Tags { Tag[] value(); } "
                                + "@Tag(\"a\") @Tag(\"b\") void find() {} }"),
                "fx.lib.Color$Tag");
    }

    private record Hidden(
            @NotNull String name, @NotNull Map<String, String> sources, @NotNull String element) {}

    /** A directory holding {@code fx.lib.Color} with the given declaration. */
    @NotNull
    private Path annotated(@NotNull String name, @NotNull String declaration) throws IOException {
        return fixtures.compile(
                name, Map.of("fx.lib.Color", "package fx.lib; " + declaration), annotations);
    }

    private UnprocessedFixtures.@NotNull Module moduleWith(@NotNull Path dependency) {
        return fixtures.module(
                artifact("annotations", annotations, "compile"),
                artifact("forgotten", dependency, "compile"));
    }

    private static @NotNull Site site(
            @NotNull String name, @NotNull String declaration, @NotNull String annotation) {
        return new Site(name, declaration, annotation);
    }

    private record Site(
            @NotNull String name, @NotNull String declaration, @NotNull String annotation) {}
}
