package org.kekrop.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.StringWriter;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

// Pins DATABASE-ANNOTATION-1, DATABASE-ANNOTATION-3, DATABASE-ANNOTATION-6, DATABASE-ANNOTATION-18.
/**
 * Bucket-A contract oracle for {@code @Index}, pinning the contract: the empty
 * {@code @Target({})} (usable only inside {@link Table#indexes}, never as a declaration-level
 * annotation), retention, member set, member types and defaults — including that
 * {@link Index#columns} is mandatory and that {@link Index#where} carries the recorded D10
 * exception.
 *
 * <p>See {@link TableContractTest} for the note on why the {@code CLASS}-retention assertion reads
 * the {@code @Retention}/{@code @Target} meta-annotations rather than a runtime-visible presence
 * check.
 */
@DisplayName("@Index annotation contract")
class IndexContractTest {

    /**
     * A fixture proving, by the module compiling at all, that {@code @Index} IS usable nested inside
     * {@link Table#indexes} — the flip side of {@link #isTargetedAtNoElement}: {@code @Target}
     * placement rules constrain declaration-site annotations only, never a nested annotation-typed
     * member value (adversarial pass).
     */
    @Table(
            indexes =
                    @Index(
                            columns = {"col"},
                            unique = true,
                            where = "col IS NOT NULL"))
    private static final class ProbeEntityWithNestedIndex {}

    @Test
    @DisplayName("is targeted at no element (usable only nested inside @Table.indexes())")
    void isTargetedAtNoElement() {
        Target target = Index.class.getAnnotation(Target.class);

        assertThat(target).as("@Index must declare an explicit @Target").isNotNull();
        assertThat(target.value())
                .as("@Index must not be placeable directly on any program element")
                .isEmpty();
    }

    @Test
    @DisplayName("compiles fine when nested as a value inside @Table.indexes()")
    void isUsableAsANestedAnnotationValueInsideTableIndexes() {
        // The mere presence of ProbeEntityWithNestedIndex above, compiled as part of this module,
        // is the proof: if nesting @Index inside @Table.indexes() failed to compile, this whole
        // module would fail to build (a build failure, not a test failure) — so this assertion only
        // pins
        // that the fixture class is reachable, confirming the compile actually happened.
        assertThat(ProbeEntityWithNestedIndex.class).isNotNull();
    }

    @Test
    @DisplayName(
            "cannot be placed directly on any declaration (compile-time @Target({}) enforcement)")
    void cannotBeUsedAsADeclarationAnnotationAnywhere(@TempDir Path dir) throws Exception {
        assumeTrue(
                ToolProvider.getSystemJavaCompiler() != null,
                "A JDK (system Java compiler) is required to probe the compile-time @Target enforcement");

        Path source = dir.resolve("BadIndexUsage.java");
        Files.writeString(
                source,
                """
                import org.kekrop.database.Index;

                @Index(columns = {"x"})
                class BadIndexUsage {
                }
                """,
                StandardCharsets.UTF_8);
        Path out = dir.resolve("out");
        Files.createDirectories(out);

        String classpath =
                Path.of(Index.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                        .toString();

        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        StringWriter compilerOutput = new StringWriter();
        boolean success;
        try (StandardJavaFileManager fileManager =
                compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
            Iterable<? extends JavaFileObject> compilationUnits =
                    fileManager.getJavaFileObjectsFromPaths(List.of(source));

            success =
                    compiler.getTask(
                                    compilerOutput,
                                    fileManager,
                                    diagnostics,
                                    List.of("-cp", classpath, "-d", out.toString()),
                                    null,
                                    compilationUnits)
                            .call();
        }

        assertThat(success)
                .as(
                        "@Index carries @Target({}), so placing it directly on a class declaration must "
                                + "fail to compile — genuinely inexpressible outside @Table, not merely "
                                + "disallowed by convention")
                .isFalse();
        assertThat(diagnostics.getDiagnostics())
                .as(
                        "the compiler must report the specific annotation-not-applicable error, not some "
                                + "unrelated failure")
                .anySatisfy(d ->
                        assertThat(d.getMessage(null))
                                .contains(
                                        "annotation interface not applicable to this kind of declaration"));
    }

    @Test
    @DisplayName("has CLASS retention (bytecode-visible, no runtime footprint)")
    void hasClassRetention() {
        Retention retention = Index.class.getAnnotation(Retention.class);

        assertThat(retention).as("@Index must declare an explicit @Retention").isNotNull();
        assertThat(retention.value())
                .as("@Index must be retained in bytecode but invisible at runtime")
                .isEqualTo(RetentionPolicy.CLASS);
    }

    @Test
    @DisplayName(
            "declares exactly the members columns/unique/where/method/operatorClass/nullsNotDistinct")
    void declaresExactlyTheContractMembers() {
        assertThat(Index.class.getDeclaredMethods())
                .extracting(Method::getName)
                .containsExactlyInAnyOrder(
                        "columns",
                        "unique",
                        "where",
                        "method",
                        "operatorClass",
                        "nullsNotDistinct");
    }

    @Test
    @DisplayName("method() is an IndexMethod defaulting to BTREE")
    void methodDefaultsToBtree() throws NoSuchMethodException {
        Method method = Index.class.getDeclaredMethod("method");

        assertThat(method.getReturnType()).isEqualTo(IndexMethod.class);
        assertThat(method.getDefaultValue()).isEqualTo(IndexMethod.BTREE);
    }

    @Test
    @DisplayName("operatorClass() is a GinOperatorClass defaulting to JSONB_OPS")
    void operatorClassDefaultsToJsonbOps() throws NoSuchMethodException {
        Method operatorClass = Index.class.getDeclaredMethod("operatorClass");

        assertThat(operatorClass.getReturnType()).isEqualTo(GinOperatorClass.class);
        assertThat(operatorClass.getDefaultValue()).isEqualTo(GinOperatorClass.JSONB_OPS);
    }

    @Test
    @DisplayName(
            "IndexMethod declares exactly BTREE and GIN, and GinOperatorClass exactly JSONB_OPS, "
                    + "JSONB_PATH_OPS and TRGM_OPS")
    void indexMethodAndOperatorClassEnumsAreClosedSets() {
        assertThat(IndexMethod.values()).extracting(Enum::name).containsExactly("BTREE", "GIN");
        assertThat(GinOperatorClass.values())
                .extracting(Enum::name)
                .containsExactly("JSONB_OPS", "JSONB_PATH_OPS", "TRGM_OPS");
    }

    @Test
    @DisplayName("an @Index nested in @Table.indexes() may set method and operatorClass")
    void methodAndOperatorClassAreUsableInANestedIndex() {
        // As with ProbeEntityWithNestedIndex: the fixture compiling is the proof.
        assertThat(ProbeEntityWithGinIndex.class).isNotNull();
    }

    @Table(
            indexes =
                    @Index(
                            columns = {"doc"},
                            method = IndexMethod.GIN,
                            operatorClass = GinOperatorClass.JSONB_PATH_OPS,
                            where = "doc IS NOT NULL"))
    private static final class ProbeEntityWithGinIndex {}

    @Test
    @DisplayName("columns() is a mandatory String[] (no default value)")
    void columnsIsMandatory() throws NoSuchMethodException {
        Method columns = Index.class.getDeclaredMethod("columns");

        assertThat(columns.getReturnType()).isEqualTo(String[].class);
        assertThat(columns.getDefaultValue())
                .as("columns() must have no default: it is mandatory")
                .isNull();
    }

    @Test
    @DisplayName("unique() is a boolean defaulting to false")
    void uniqueDefaultsToFalse() throws NoSuchMethodException {
        Method unique = Index.class.getDeclaredMethod("unique");

        assertThat(unique.getReturnType()).isEqualTo(boolean.class);
        assertThat(unique.getDefaultValue()).isEqualTo(false);
    }

    @Test
    @DisplayName("where() is a String defaulting to \"\" (no predicate)")
    void whereDefaultsToEmptyString() throws NoSuchMethodException {
        Method where = Index.class.getDeclaredMethod("where");

        assertThat(where.getReturnType()).isEqualTo(String.class);
        assertThat(where.getDefaultValue()).isEqualTo("");
    }
}
