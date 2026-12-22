package org.kekrop.bytecode.acceptance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import java.io.IOException;
import java.io.StringWriter;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.bytecode.WriteOptions;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.bytecode.write.ExternalCallResolver;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.record.KekropRecord;
import org.kekrop.model.ast.class_.record.KekropRecordBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.this_.ThisExpressionBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.unparsed.UnparsedStatementBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Adversarial acceptance corpus over real {@code javac}-compiled records, complementing
 * {@link MapperAcceptanceHarnessTest}'s own corpus and {@code RecordRoundTripTest}'s hand-built-bytecode
 * structural assertions with shapes neither already covers: interface implementation, varargs/array
 * components, an explicit non-compact canonical constructor, an explicit accessor override, enum-typed and
 * record-typed components, a nested parameterized-type component ({@code Map<K, List<V>>}), a static
 * nested record inside a generic outer class, a private nested record, a package-private top-level record,
 * and a {@code CLASS}-retention (invisible) component annotation. A final dedicated test drives the
 * low-level relocation/remap write API directly to check that a record whose method body has been moved
 * by a handler-style transform (the delegation shape BYTECODE-OPACITY-10 describes as
 * "unaffected" at the engine level) still emits valid, loadable bytecode at the translator
 * level.
 * <p>
 * Each corpus fixture uses the same idempotent-fixpoint oracle as {@link MapperAcceptanceHarnessTest}:
 * {@code bytes1 = write(read(b0), b0)}, {@code bytes2 = write(read(bytes1), bytes1)}, assert
 * {@code bytes1 == bytes2} (byte-exact), both pass {@code BytecodeAssertions}, and the warmed-up class
 * loads and links.
 */
class RecordAdversarialAcceptanceTest {

    private static final String CORPUS_PACKAGE = "org.kekrop.bytecode.acceptance.recordcorpus";

    private record CorpusFixture(
            String displayName, String binaryName, String sourceFileBinaryName, String source) {}

    @TestFactory
    Stream<DynamicTest> everyAdversarialRecordReachesAByteFixpointVerifiesAndLoads() {
        return corpus().stream()
                .map(fixture -> dynamicTest(fixture.displayName(), () -> assertRoundTrip(fixture)));
    }

    private static void assertRoundTrip(CorpusFixture fixture) throws Exception {
        byte[] originalBytes = compile(fixture);
        BytecodeMapper mapper = new BytecodeMapper();

        byte[] bytes1 =
                mapper.write(
                        mapper.read(originalBytes), WriteOptions.ofOriginalBytes(originalBytes));
        byte[] bytes2 = mapper.write(mapper.read(bytes1), WriteOptions.ofOriginalBytes(bytes1));

        assertThat(bytes2)
                .as(
                        "mapper reaches a byte-equal fixpoint after one warm-up round (%s)",
                        fixture.binaryName())
                .isEqualTo(bytes1);
        BytecodeAssertions.assertValid(bytes1);
        BytecodeAssertions.assertValid(bytes2);
        assertThat(catchLoad(fixture.binaryName(), bytes1))
                .as("class loads and links via a custom ClassLoader (%s)", fixture.binaryName())
                .isNull();
    }

    /**
     * A record MODIFIED by a handler-style transform still verifies. Mirrors the
     * delegation shape (BYTECODE-RELOCATION-1, the relocation remap): the record's
     * own explicit {@code doubled()} method's ORIGINAL body is relocated verbatim under
     * {@code doubled$original}, and a freshly generated wrapper named {@code doubled()} is added that
     * calls it and adds one — driven straight through the low-level {@code BytecodeMapper#write(model,
     * originalBytes, opaqueSourceRemap, resolver)} overload, since the engine-level delegation handler
     * itself is recorded as record-unaware (BYTECODE-OPACITY-10).
     */
    @Test
    void aRecordWithARelocatedMethodBody_stillEmitsValidLoadableBytecode() throws Exception {
        String binaryName = CORPUS_PACKAGE + ".Boxed";
        String source =
                """
                package %s;
                public record Boxed(int value) {
                    public int doubled() {
                        return value * 2;
                    }
                }
                """
                        .formatted(CORPUS_PACKAGE);
        byte[] originalBytes =
                compile(new CorpusFixture("boxed-for-relocation", binaryName, binaryName, source));

        BytecodeMapper mapper = new BytecodeMapper();
        KekropRecord model = (KekropRecord) mapper.read(originalBytes);

        KekropPlainMethod original = null;
        for (KekropPlainMethod candidate : model.getDeclaredMethods()) {
            if (candidate.getName().equals("doubled")) {
                original = candidate;
                break;
            }
        }
        assertThat(original).as("the compiled record declares a `doubled()` method").isNotNull();

        KekropClass<?> ownerStandIn =
                new org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder(binaryName).build();
        KekropReturnType intReturn = new KekropReturnTypeBuilder(intType()).build();

        // The relocated helper: same shape as the original `doubled()`, but under a different name
        // and
        // marked opaque — its body is copied verbatim from the source `doubled()I` via the remap
        // below.
        KekropPlainMethod relocated =
                new KekropPlainMethodBuilder("doubled$original", intReturn)
                        .withOwnClass(ownerStandIn)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new UnparsedStatementBuilder().build())
                        .build();

        // The freshly generated wrapper: `public int doubled() { return this.doubled$original() +
        // 1; }`.
        KekropExpression callRelocated =
                new MethodInvocationExpressionBuilder()
                        .withTarget(new ThisExpressionBuilder().build())
                        .withMethod(relocated)
                        .build();
        KekropPlainMethod wrapper =
                new KekropPlainMethodBuilder("doubled", intReturn)
                        .withOwnClass(ownerStandIn)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new org.kekrop.model.ast.expression.binaryoperation
                                                                .BinaryOperationExpressionBuilder()
                                                        .withLeft(callRelocated)
                                                        .withOperator(
                                                                org.kekrop.model.ast.expression
                                                                        .operator.BinaryOperator
                                                                        .PLUS)
                                                        .withRight(
                                                                new org.kekrop.model.ast.expression
                                                                                .literal.int_
                                                                                .IntLiteralExpressionBuilder()
                                                                        .withValue(1)
                                                                        .build())
                                                        .build())
                                        .build())
                        .build();

        KekropRecordBuilder builder = model.createBuilder();
        builder.withoutMethod(original);
        builder.withMethod(relocated);
        builder.withMethod(wrapper);
        KekropRecord modified = builder.build();

        Map<String, String> remap = Map.of("doubled$original()I", "doubled()I");
        byte[] rewritten =
                mapper.write(
                        modified,
                        WriteOptions.ofOriginalBytes(originalBytes)
                                .withOpaqueSourceRemap(remap)
                                .withExternalCallResolver(ExternalCallResolver.FAIL_FAST));

        BytecodeAssertions.assertValid(rewritten);

        Class<?> loaded = new BytesClassLoader().define(binaryName, rewritten);
        Constructor<?> ctor = loaded.getDeclaredConstructor(int.class);
        Object instance = ctor.newInstance(21);

        Method doubledOriginalMethod = loaded.getDeclaredMethod("doubled$original");
        assertThat(doubledOriginalMethod.invoke(instance))
                .as("the relocated body keeps its original behavior")
                .isEqualTo(42);

        Method doubledMethod = loaded.getDeclaredMethod("doubled");
        assertThat(doubledMethod.invoke(instance))
                .as("the generated wrapper delegates to the relocated body and adds one")
                .isEqualTo(43);
    }

    /**
     * A varargs component's canonical constructor carries {@code ACC_VARARGS}
     * (unmodelled, BYTECODE-MODIFIERS-7 GAPS); it must survive the round trip via the opaque-body's
     * {@code OpaqueBodyCopier} OR-back of unmodelled source flags, not merely produce byte-identical
     * (but silently non-varargs) output. Also exercises the accumulation loop over the varargs array
     * for real, post-round-trip.
     */
    @Test
    void aVarargsComponentsConstructor_keepsTheVarargsFlagAndExecutesCorrectly() throws Exception {
        String binaryName = CORPUS_PACKAGE + ".VarargsExec";
        String source =
                """
                package %s;
                public record VarargsExec(int first, int... rest) {
                    public int sum() {
                        int total = first;
                        for (int r : rest) {
                            total += r;
                        }
                        return total;
                    }
                }
                """
                        .formatted(CORPUS_PACKAGE);
        byte[] originalBytes =
                compile(new CorpusFixture("varargs-exec", binaryName, binaryName, source));
        BytecodeMapper mapper = new BytecodeMapper();

        byte[] rewritten =
                mapper.write(
                        mapper.read(originalBytes), WriteOptions.ofOriginalBytes(originalBytes));
        BytecodeAssertions.assertValid(rewritten);

        Class<?> loaded = new BytesClassLoader().define(binaryName, rewritten);
        Constructor<?> ctor = loaded.getDeclaredConstructor(int.class, int[].class);
        assertThat(ctor.isVarArgs())
                .as("the canonical constructor keeps ACC_VARARGS after the round trip")
                .isTrue();

        Object instance = ctor.newInstance(1, new int[] {2, 3, 4});
        Method sum = loaded.getDeclaredMethod("sum");
        assertThat(sum.invoke(instance)).isEqualTo(10);
    }

    /**
     * A compact constructor's defensive copy (a genuine behavioral guard, not merely
     * structural) must survive the round trip: mutating the caller's original array after construction
     * must NOT be observable through the record's accessor once the class has been read and re-emitted.
     */
    @Test
    void aCompactConstructorsDefensiveCopy_survivesTheRoundTripAndExecutesCorrectly()
            throws Exception {
        String binaryName = CORPUS_PACKAGE + ".DefensiveExec";
        String source =
                """
                package %s;
                public record DefensiveExec(int[] values) {
                    public DefensiveExec {
                        values = values.clone();
                    }
                    @Override
                    public int[] values() {
                        return values.clone();
                    }
                }
                """
                        .formatted(CORPUS_PACKAGE);
        byte[] originalBytes =
                compile(new CorpusFixture("defensive-exec", binaryName, binaryName, source));
        BytecodeMapper mapper = new BytecodeMapper();

        byte[] rewritten =
                mapper.write(
                        mapper.read(originalBytes), WriteOptions.ofOriginalBytes(originalBytes));
        BytecodeAssertions.assertValid(rewritten);

        Class<?> loaded = new BytesClassLoader().define(binaryName, rewritten);
        Constructor<?> ctor = loaded.getDeclaredConstructor(int[].class);
        int[] original = new int[] {1, 2, 3};
        Object instance = ctor.newInstance((Object) original);

        // Mutate the caller's array AFTER construction: the compact constructor's defensive clone()
        // must have already copied it, so this must not be observable through the accessor.
        original[0] = 999;

        Method values = loaded.getDeclaredMethod("values");
        assertThat((int[]) values.invoke(instance))
                .as("the defensive copy survives the round trip")
                .containsExactly(1, 2, 3);
    }

    /**
     * The explicit non-compact canonical constructor's reordering/validation logic must
     * actually execute post-round-trip, not merely produce a structurally valid class.
     */
    @Test
    void
            anExplicitNonCompactCanonicalConstructorsReorderingLogic_executesCorrectlyAfterTheRoundTrip()
                    throws Exception {
        String binaryName = CORPUS_PACKAGE + ".OrderedPairExec";
        String source =
                """
                package %s;
                public record OrderedPairExec(int min, int max) {
                    public OrderedPairExec(int min, int max) {
                        if (min > max) {
                            int tmp = min;
                            min = max;
                            max = tmp;
                        }
                        this.min = min;
                        this.max = max;
                    }
                }
                """
                        .formatted(CORPUS_PACKAGE);
        byte[] originalBytes =
                compile(new CorpusFixture("ordered-pair-exec", binaryName, binaryName, source));
        BytecodeMapper mapper = new BytecodeMapper();

        byte[] rewritten =
                mapper.write(
                        mapper.read(originalBytes), WriteOptions.ofOriginalBytes(originalBytes));
        BytecodeAssertions.assertValid(rewritten);

        Class<?> loaded = new BytesClassLoader().define(binaryName, rewritten);
        Constructor<?> ctor = loaded.getDeclaredConstructor(int.class, int.class);
        // Constructed with arguments already out of order: (10, 3) must be swapped to min=3,
        // max=10.
        Object instance = ctor.newInstance(10, 3);

        assertThat(loaded.getDeclaredMethod("min").invoke(instance)).isEqualTo(3);
        assertThat(loaded.getDeclaredMethod("max").invoke(instance)).isEqualTo(10);
    }

    /**
     * A LOCAL record (declared inside a method body, JEP 395 permits this like any other
     * local class) has a compiler-synthesized binary name (e.g. {@code Host$1LocalPoint}) and carries an
     * {@code EnclosingMethod} attribute the model has no field for. This checks that the attribute does
     * not throw or otherwise corrupt a local record's own read/write round trip: the record's own
     * structural members (component, accessor, constructor) round-trip cleanly. The attribute itself is
     * specified by {@code NestAndEnclosingMethodWriteBackTest}.
     */
    @Test
    void aLocalRecordDeclaredInsideAMethodBody_readsAndRoundTripsWithoutError() throws Exception {
        String outerBinaryName = CORPUS_PACKAGE + ".LocalRecordHost";
        String source =
                """
                package %s;
                public class LocalRecordHost {
                    public static int compute(int a, int b) {
                        record LocalPoint(int x, int y) {
                            int sum() {
                                return x + y;
                            }
                        }
                        LocalPoint point = new LocalPoint(a, b);
                        return point.sum();
                    }
                }
                """
                        .formatted(CORPUS_PACKAGE);

        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertThat(compiler)
                .as("system Java compiler (the test JVM must be a JDK, not a JRE)")
                .isNotNull();
        Path outputDir = Files.createTempDirectory("kekrop-local-record-corpus");
        byte[] localRecordBytes;
        try (StandardJavaFileManager fileManager =
                compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            fileManager.setLocation(StandardLocation.CLASS_OUTPUT, List.of(outputDir.toFile()));
            StringWriter diagnostics = new StringWriter();
            JavaFileObject sourceFile = new StringSource(outerBinaryName, source);
            boolean succeeded =
                    compiler.getTask(
                                    diagnostics,
                                    fileManager,
                                    null,
                                    List.of("--release", "25"),
                                    null,
                                    List.of(sourceFile))
                            .call();
            assertThat(succeeded)
                    .as("javac compiled the local-record fixture%n%s", diagnostics)
                    .isTrue();

            Path localRecordFile;
            try (Stream<Path> walk = Files.walk(outputDir)) {
                localRecordFile =
                        walk.filter(p -> p.getFileName().toString().contains("LocalPoint"))
                                .findFirst()
                                .orElseThrow(() ->
                                        new AssertionError(
                                                "javac did not produce a local record class file"));
            }
            localRecordBytes = Files.readAllBytes(localRecordFile);
        } finally {
            deleteRecursively(outputDir);
        }

        BytecodeMapper mapper = new BytecodeMapper();
        byte[] bytes1 =
                mapper.write(
                        mapper.read(localRecordBytes),
                        WriteOptions.ofOriginalBytes(localRecordBytes));
        byte[] bytes2 = mapper.write(mapper.read(bytes1), WriteOptions.ofOriginalBytes(bytes1));

        assertThat(bytes2)
                .as("mapper reaches a byte-equal fixpoint for a local record")
                .isEqualTo(bytes1);
        BytecodeAssertions.assertValid(bytes1);

        String actualBinaryName =
                java.lang.classfile.ClassFile.of()
                        .parse(bytes1)
                        .thisClass()
                        .asInternalName()
                        .replace('/', '.');
        assertThat(catchLoad(actualBinaryName, bytes1))
                .as("the local record loads and links via a custom ClassLoader")
                .isNull();
    }

    // === corpus
    // ======================================================================================

    private static List<CorpusFixture> corpus() {
        return List.of(
                fixture(
                        "record-implements-interface",
                        "Money",
                        """
                        package %s;
                        public record Money(long cents) implements Comparable<Money> {
                            @Override
                            public int compareTo(Money other) {
                                return Long.compare(cents, other.cents);
                            }
                        }
                        """),
                fixture(
                        "record-varargs-component",
                        "VarargsHolder",
                        """
                        package %s;
                        public record VarargsHolder(int first, int... rest) {
                            public int sum() {
                                int total = first;
                                for (int r : rest) {
                                    total += r;
                                }
                                return total;
                            }
                        }
                        """),
                fixture(
                        "record-array-component",
                        "ArrayHolder",
                        """
                        package %s;
                        public record ArrayHolder(int[] data) {
                        }
                        """),
                fixture(
                        "record-full-non-compact-canonical-constructor",
                        "OrderedPair",
                        """
                        package %s;
                        public record OrderedPair(int min, int max) {
                            public OrderedPair(int min, int max) {
                                if (min > max) {
                                    int tmp = min;
                                    min = max;
                                    max = tmp;
                                }
                                this.min = min;
                                this.max = max;
                            }
                        }
                        """),
                fixture(
                        "record-explicit-accessor-override-defensive-copy",
                        "DefensiveArray",
                        """
                        package %s;
                        public record DefensiveArray(int[] values) {
                            public DefensiveArray {
                                values = values.clone();
                            }
                            @Override
                            public int[] values() {
                                return values.clone();
                            }
                        }
                        """),
                fixture(
                        "record-enum-typed-component",
                        "Directional",
                        """
                        package %s;
                        public record Directional(Directional.Compass heading, int distance) {
                            public enum Compass { NORTH, SOUTH, EAST, WEST }
                        }
                        """),
                fixture(
                        "record-record-typed-component",
                        "Line",
                        """
                        package %s;
                        public record Line(Line.Point start, Line.Point end) {
                            public record Point(int x, int y) {
                            }
                        }
                        """),
                fixture(
                        "record-nested-parameterized-generic-component",
                        "Registry",
                        """
                        package %s;
                        import java.util.List;
                        import java.util.Map;
                        public record Registry<K, V>(Map<K, List<V>> data) {
                        }
                        """),
                fixture(
                        "record-class-retention-invisible-component-annotation",
                        "ClassRetentionBox",
                        """
                        package %s;
                        import java.lang.annotation.ElementType;
                        import java.lang.annotation.Retention;
                        import java.lang.annotation.RetentionPolicy;
                        import java.lang.annotation.Target;
                        public record ClassRetentionBox(@ClassRetentionBox.Marker String value) {
                            @Retention(RetentionPolicy.CLASS)
                            @Target(ElementType.RECORD_COMPONENT)
                            @interface Marker {
                            }
                        }
                        """),
                fixture(
                        "record-package-private-top-level",
                        "Hidden",
                        """
                        package %s;
                        record Hidden(int value) {
                        }
                        """),
                nestedFixture(
                        "record-static-nested-inside-generic-outer",
                        "Repository",
                        "Entry",
                        """
                        package %s;
                        public class Repository<T> {
                            public static record Entry(String key, int value) {
                            }
                        }
                        """),
                nestedFixture(
                        "record-private-nested",
                        "Container",
                        "Secret",
                        """
                        package %s;
                        public class Container {
                            private record Secret(String value) {
                            }
                        }
                        """),
                fixture(
                        "record-empty-no-components",
                        "Empty",
                        """
                        package %s;
                        public record Empty() {
                        }
                        """),
                fixture(
                        "record-reference-array-component",
                        "NamesHolder",
                        """
                        package %s;
                        public record NamesHolder(String[] names) {
                        }
                        """),
                fixture(
                        "record-generic-varargs-component",
                        "Bag",
                        """
                        package %s;
                        public record Bag<T>(T... items) {
                            public int count() {
                                return items.length;
                            }
                        }
                        """),
                fixture(
                        "record-annotation-with-array-element-on-component",
                        "TaggedBox",
                        """
                        package %s;
                        import java.lang.annotation.ElementType;
                        import java.lang.annotation.Retention;
                        import java.lang.annotation.RetentionPolicy;
                        import java.lang.annotation.Target;
                        public record TaggedBox(@TaggedBox.Tags({"a", "b"}) String value) {
                            @Retention(RetentionPolicy.RUNTIME)
                            @Target(ElementType.RECORD_COMPONENT)
                            @interface Tags {
                                String[] value();
                            }
                        }
                        """),
                fixture(
                        "record-combined-stress",
                        "Stress",
                        """
                        package %s;
                        public record Stress<T extends Comparable<T>>(T value, int weight)
                                implements Comparable<Stress<T>> {
                            static int counter = bump();
                            private static int bump() {
                                return 1;
                            }
                            public Stress {
                                if (weight < 0) {
                                    throw new IllegalArgumentException("weight must be >= 0");
                                }
                            }
                            @Override
                            public int compareTo(Stress<T> other) {
                                return value.compareTo(other.value);
                            }
                            public int weightedHash() {
                                return value.hashCode() * weight;
                            }
                        }
                        """));
    }

    private static CorpusFixture fixture(
            String displayName, String simpleName, String sourceTemplate) {
        String binaryName = CORPUS_PACKAGE + "." + simpleName;
        return new CorpusFixture(
                displayName, binaryName, binaryName, sourceTemplate.formatted(CORPUS_PACKAGE));
    }

    private static CorpusFixture nestedFixture(
            String displayName,
            String outerSimpleName,
            String nestedSuffix,
            String sourceTemplate) {
        String sourceFileBinaryName = CORPUS_PACKAGE + "." + outerSimpleName;
        String binaryName = sourceFileBinaryName + "$" + nestedSuffix;
        return new CorpusFixture(
                displayName,
                binaryName,
                sourceFileBinaryName,
                sourceTemplate.formatted(CORPUS_PACKAGE));
    }

    // === compile / verify / load helpers (mirrors MapperAcceptanceHarnessTest)
    // ======================

    private static byte[] compile(CorpusFixture fixture) throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertThat(compiler)
                .as("system Java compiler (the test JVM must be a JDK, not a JRE)")
                .isNotNull();

        Path outputDir = Files.createTempDirectory("kekrop-adversarial-record-corpus");
        try (StandardJavaFileManager fileManager =
                compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            fileManager.setLocation(StandardLocation.CLASS_OUTPUT, List.of(outputDir.toFile()));

            StringWriter diagnostics = new StringWriter();
            JavaFileObject sourceFile =
                    new StringSource(fixture.sourceFileBinaryName(), fixture.source());
            boolean succeeded =
                    compiler.getTask(
                                    diagnostics,
                                    fileManager,
                                    null,
                                    List.of("--release", "25"),
                                    null,
                                    List.of(sourceFile))
                            .call();
            assertThat(succeeded)
                    .as("javac compiled fixture %s%n%s", fixture.binaryName(), diagnostics)
                    .isTrue();

            Path classFile = outputDir.resolve(fixture.binaryName().replace('.', '/') + ".class");
            return Files.readAllBytes(classFile);
        } finally {
            deleteRecursively(outputDir);
        }
    }

    /** Returns {@code null} on success, or the thrown exception (for an AssertJ null-check assertion). */
    private static Throwable catchLoad(String binaryName, byte[] bytes) {
        try {
            new BytesClassLoader().defineAndLink(binaryName, bytes);
            return null;
        } catch (Throwable t) {
            return t;
        }
    }

    private static org.kekrop.model.ast.type.KekropType intType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
    }

    private static void deleteRecursively(Path root) {
        if (!Files.exists(root)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder())
                    .forEach(path -> {
                        try {
                            Files.delete(path);
                        } catch (IOException ignored) {
                            // Best-effort: a leftover temp file must not mask the in-flight test
                            // outcome.
                        }
                    });
        } catch (IOException ignored) {
            // Best-effort: walking the tree for cleanup failed; ignore (see method contract).
        }
    }

    private static final class StringSource extends SimpleJavaFileObject {
        private final String source;

        private StringSource(String binaryName, String source) {
            super(
                    URI.create("string:///" + binaryName.replace('.', '/') + Kind.SOURCE.extension),
                    Kind.SOURCE);
            this.source = source;
        }

        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return source;
        }
    }

    private static final class BytesClassLoader extends ClassLoader {
        private void defineAndLink(String binaryName, byte[] bytes) {
            Class<?> defined = defineClass(binaryName, bytes, 0, bytes.length);
            resolveClass(defined);
        }

        private Class<?> define(String binaryName, byte[] bytes) {
            Class<?> defined = defineClass(binaryName, bytes, 0, bytes.length);
            resolveClass(defined);
            return defined;
        }
    }
}
