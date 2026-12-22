package org.kekrop.bytecode.acceptance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import java.io.IOException;
import java.io.StringWriter;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.bytecode.WriteOptions;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;

/**
 * Acceptance harness for the {@link BytecodeMapper} over a curated corpus of real, javac-compiled
 * classes (BYTECODE-TESTING-4, BYTECODE-OPACITY-8).
 * <p>
 * Each corpus fixture is a small, self-contained {@code .java} source compiled <em>at test time</em>
 * by the platform {@link JavaCompiler} ({@link ToolProvider#getSystemJavaCompiler()} — a standard-JDK
 * facility, no added dependency), targeting {@code --release 25} so the compiled bytecode matches the
 * mapper's pinned {@code V25} write target. The produced {@code .class} bytes are the input
 * {@code b0}. The corpus is curated to the currently supported structural mapper surface: plain
 * classes with bodies (read back as opaque {@code UnparsedStatement} bodies), an abstract class,
 * generics, lambdas/switch inside opaque bodies, interfaces, an enum, a record, an annotation type,
 * a generic supertype, and shallow nesting.
 * <p>
 * <strong>The oracle (per fixture).</strong> The mapper reaches a byte-exact fixpoint after one
 * warm-up round, so:
 * <ol>
 *   <li>{@code bytes1 = write(read(b0), b0)} — the warm-up; {@code b0} is javac output and may carry
 *       attributes the mapper drops, so it is not byte-compared.</li>
 *   <li>{@code bytes2 = write(read(bytes1), bytes1)} — a second canonical re-emit.</li>
 *   <li>Assert {@code bytes1} is <strong>byte-equal</strong> to {@code bytes2} (idempotent re-emit).
 *       Model equality is deliberately NOT used: {@code KekropClass.equals} compares {@code qName}
 *       alone and is near-vacuous here (MODEL-EQUALITY-7).</li>
 *   <li>Assert {@code BytecodeAssertions} verifies both {@code bytes1} and {@code bytes2}.</li>
 *   <li>Assert the class loads (and links/verifies) via a custom {@link ClassLoader}.</li>
 * </ol>
 * The write path is the opaque overload {@link BytecodeMapper#write(KekropClass, org.kekrop.bytecode.WriteOptions)}: the
 * fixtures have method bodies, so {@code read} marks them with opaque nodes and the plain
 * {@code write(model)} would fail fast by design (BYTECODE-OPACITY-1). Using the
 * overload uniformly (the writer is built over the original class bytes) is also what makes
 * the re-emit deterministic and idempotent and lets invokedynamic/{@code BootstrapMethods} survive a
 * verbatim opaque-body copy through the shared constant pool.
 * <p>
 * <strong>What this harness does and does NOT prove.</strong> A passing run pins fixpoint stability,
 * JVM-validity ({@code BytecodeAssertions}) and loadability — <em>not</em> round-trip completeness
 * against the ORIGINAL. By construction the idempotent check cannot catch a structural element dropped
 * identically on every re-emit: if a first pass lost, say, an interface, then {@code read(bytes1)} is
 * already without it and {@code bytes2} omits it too, so {@code bytes1 == bytes2} still holds.
 * Structural fidelity to the original is the job of the per-step round-trip tests (asserted
 * field-by-field), which this harness complements rather than replaces.
 * <p>
 * Each fixture is reported as an independent {@link DynamicTest} ({@link TestFactory}), so one failing
 * fixture neither hides nor blocks the others.
 */
class MapperAcceptanceHarnessTest {

    /**
     * A corpus fixture: a display name, the binary name of the type actually read/round-tripped, the
     * binary name of the PUBLIC top-level type the source file must be named after ({@code javac}'s own
     * file-name rule — equal to {@code binaryName} for an ordinary top-level fixture, and the outer
     * type's own name for a {@link #nestedFixture} whose {@code binaryName} names a nested member
     * instead), its Java source, and whether the write side is expected to REFUSE it outright rather than round-trip it — a fixture whose model, once read, carries data
     * {@code ClassEmitter} cannot serialise (currently: an enum's real constants) fails fast with
     * {@link BytecodeException} instead of silently emitting a structurally valid but wrong class (this
     * module's "no partial output on failure" decision); such a fixture's own dynamic test
     * asserts that refusal instead of the ordinary fixpoint/validity/loadability oracle, since there is
     * nothing left to round-trip.
     */
    private record CorpusFixture(
            String displayName,
            String binaryName,
            String sourceFileBinaryName,
            String source,
            boolean refusedOnWrite) {}

    private static final String CORPUS_PACKAGE = "org.kekrop.bytecode.acceptance.corpus";

    @TestFactory
    Stream<DynamicTest> everyCorpusClassReachesAByteFixpointVerifiesAndLoads() {
        return corpus().stream()
                .map(fixture -> dynamicTest(fixture.displayName(), () -> assertRoundTrip(fixture)));
    }

    /**
     * Compiles the fixture, runs the idempotent re-emit oracle, verifies both re-emissions with
     * {@code BytecodeAssertions}, and loads the warmed-up class to force linking/verification. A
     * {@link CorpusFixture#refusedOnWrite()} fixture instead asserts the write side refuses it outright
     * — there is nothing left to round-trip once the write is refused.
     */
    private static void assertRoundTrip(CorpusFixture fixture) throws Exception {
        // Arrange: the javac-compiled class bytes are the input to the round-trip.
        byte[] originalBytes = compile(fixture);
        BytecodeMapper mapper = new BytecodeMapper();

        if (fixture.refusedOnWrite()) {
            KekropClass<?> model = mapper.read(originalBytes);
            assertThatThrownBy(
                            () -> mapper.write(model, WriteOptions.ofOriginalBytes(originalBytes)))
                    .as(
                            "write refuses a model carrying data this translator cannot serialise (%s)",
                            fixture.binaryName())
                    .isInstanceOf(BytecodeException.class);
            return;
        }

        // Act: one warm-up re-emit (b0 -> bytes1), then a second canonical re-emit (bytes1 ->
        // bytes2).
        byte[] bytes1 =
                mapper.write(
                        mapper.read(originalBytes), WriteOptions.ofOriginalBytes(originalBytes));
        byte[] bytes2 = mapper.write(mapper.read(bytes1), WriteOptions.ofOriginalBytes(bytes1));

        // Assert (idempotence): the mapper is at a byte-exact fixpoint after the warm-up round.
        assertThat(bytes2)
                .as(
                        "mapper reaches a byte-equal fixpoint after one warm-up round (%s)",
                        fixture.binaryName())
                .isEqualTo(bytes1);

        // Assert (bytecode validity): both re-emissions pass the BytecodeAssertions JVM verifier.
        BytecodeAssertions.assertValid(bytes1);
        BytecodeAssertions.assertValid(bytes2);

        // Assert (classload): the warmed-up class loads, links and verifies without error.
        assertThatCode(() -> load(fixture.binaryName(), bytes1))
                .as("class loads and links via a custom ClassLoader (%s)", fixture.binaryName())
                .doesNotThrowAnyException();
    }

    /**
     * Compiles a single fixture source with the platform {@link JavaCompiler} to a temporary output
     * directory and returns the bytes of its top-level {@code .class} file. Compiles against
     * {@code --release 25} so the class-file version matches the mapper's pinned {@code V25}.
     */
    private static byte[] compile(CorpusFixture fixture) throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertThat(compiler)
                .as("system Java compiler (the test JVM must be a JDK, not a JRE)")
                .isNotNull();

        Path outputDir = Files.createTempDirectory("kekrop-acceptance-corpus");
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

    /** Defines the class from the given bytes and forces linking, so the JVM verifier runs over it. */
    private static void load(String binaryName, byte[] bytes) {
        new BytesClassLoader().defineAndLink(binaryName, bytes);
    }

    /**
     * Best-effort recursive delete of a directory tree (the compiler may emit several {@code .class}
     * files into it). Cleanup failures are swallowed on purpose: this runs from a {@code finally}, so it
     * must never replace a primary failure (e.g. a javac diagnostic surfaced by the compile assert) with
     * a temp-file delete error — plausible on Windows when an AV scanner or indexer briefly locks a
     * freshly written {@code .class}.
     */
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

    /** An in-memory {@link JavaFileObject} backed by a source string, named after its binary type name. */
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

    /** A minimal class loader that defines a class from a byte array and forces it to link. */
    private static final class BytesClassLoader extends ClassLoader {
        private void defineAndLink(String binaryName, byte[] bytes) {
            Class<?> defined = defineClass(binaryName, bytes, 0, bytes.length);
            // resolveClass forces linking, which includes JVM bytecode verification (JVMS 5.4.1).
            resolveClass(defined);
        }
    }

    /**
     * The curated corpus. Each entry is a single self-contained top-level type, exercising one slice of
     * the currently supported structural mapper surface. Sources are kept inline (text blocks) so the
     * fixture and the behavior it pins are read together.
     * <p>
     * <strong>Scope note for non-plain types.</strong> An enum's concrete/synthetic
     * members ({@code values()}/{@code valueOf()}/{@code <init>}/{@code <clinit>}) are still skipped on
     * read, so only its structural header is pinned here. A record (which widens the plain-class
     * carrier) is the full opposite: its record components, backing fields, accessor/explicit
     * methods, constructor(s) and static initializer all round-trip like a plain class's own members —
     * the {@code record*} fixtures below exercise each of those. The oracle loads and links these
     * classes but never runs {@code <clinit>} or instantiates them, so a record's own behavior is
     * exercised only by the read/write round-trip itself, never by execution.
     * <p>
     * <strong>The {@code enum} fixture is {@link CorpusFixture#refusedOnWrite()}.</strong>
     * Its read path now populates real enum constants, but {@code ClassEmitter} has no
     * write-side enum field/constant emitter — so writing the model back is refused outright with
     * {@link BytecodeException} rather than silently re-emitting a constant-free enum (this module's own
     * "no partial output on failure" decision, BYTECODE-FACADE-3). This is the
     * one place in the whole reactor where an enum with real constants is read then written back today,
     * which is exactly why it is the fixture that surfaced this hazard in the first place.
     */
    private static List<CorpusFixture> corpus() {
        return List.of(
                fixture(
                        "plain-class-with-bodies",
                        "PlainWithBodies",
                        """
                        package %s;
                        public class PlainWithBodies {
                            private static final int BASE = 10;
                            private int counter;
                            static int total;
                            static {
                                total = BASE * 2;
                            }
                            public PlainWithBodies() {
                                this.counter = 0;
                            }
                            public PlainWithBodies(int start) {
                                this.counter = start;
                            }
                            public int increment(int by) {
                                for (int i = 0; i < by; i++) {
                                    counter++;
                                }
                                return counter;
                            }
                            public static int base() {
                                return BASE;
                            }
                        }
                        """),
                fixture(
                        "abstract-class-mixed-bodies",
                        "AbstractWithBodies",
                        """
                        package %s;
                        public abstract class AbstractWithBodies {
                            protected final String label;
                            protected AbstractWithBodies(String label) {
                                this.label = label;
                            }
                            public abstract int area();
                            public String describe() {
                                return label + ":" + area();
                            }
                        }
                        """),
                fixture(
                        "generic-class",
                        "GenericBox",
                        """
                        package %s;
                        public class GenericBox<T extends Number> {
                            private T value;
                            public GenericBox(T value) {
                                this.value = value;
                            }
                            public T get() {
                                return value;
                            }
                            public <R extends CharSequence> int lengthOf(R input) {
                                return input.length();
                            }
                        }
                        """),
                fixture(
                        "lambda-and-switch-bodies",
                        "LambdaAndSwitch",
                        """
                        package %s;
                        import java.util.function.IntUnaryOperator;
                        public class LambdaAndSwitch {
                            public int classify(int n) {
                                return switch (n) {
                                    case 0 -> 100;
                                    case 1, 2 -> 200;
                                    default -> -1;
                                };
                            }
                            public int apply(int x) {
                                IntUnaryOperator op = v -> v * v + 1;
                                return op.applyAsInt(x);
                            }
                        }
                        """),
                fixture(
                        "interface",
                        "SimpleService",
                        """
                        package %s;
                        public interface SimpleService {
                            String name();
                            <T> T echo(T value);
                            void process(String input) throws java.io.IOException;
                        }
                        """),
                fixtureRefusedOnWrite(
                        "enum",
                        "Direction",
                        """
                        package %s;
                        public enum Direction {
                            NORTH, SOUTH, EAST, WEST
                        }
                        """),
                fixture(
                        "record-plain-components",
                        "Point",
                        """
                        package %s;
                        public record Point(int x, int y) {
                        }
                        """),
                fixture(
                        "record-generic-component",
                        "StringListBox",
                        """
                        package %s;
                        import java.util.List;
                        public record StringListBox(List<String> items) {
                        }
                        """),
                fixture(
                        "record-annotated-component",
                        "AnnotatedBox",
                        """
                        package %s;
                        import java.lang.annotation.ElementType;
                        import java.lang.annotation.Retention;
                        import java.lang.annotation.RetentionPolicy;
                        import java.lang.annotation.Target;
                        public record AnnotatedBox(@AnnotatedBox.ComponentMarker String value) {
                            @Retention(RetentionPolicy.RUNTIME)
                            @Target(ElementType.RECORD_COMPONENT)
                            @interface ComponentMarker {
                            }
                        }
                        """),
                fixture(
                        "record-explicit-compact-constructor",
                        "Range",
                        """
                        package %s;
                        public record Range(int min, int max) {
                            public Range {
                                if (min > max) {
                                    throw new IllegalArgumentException("min > max");
                                }
                            }
                        }
                        """),
                fixture(
                        "record-extra-method",
                        "Point3",
                        """
                        package %s;
                        public record Point3(int x, int y) {
                            public int sum() {
                                return x + y;
                            }
                        }
                        """),
                fixture(
                        "record-static-field-non-constant-initializer",
                        "Counted",
                        """
                        package %s;
                        public record Counted(int value) {
                            static int instanceCount = computeInitial();
                            private static int computeInitial() {
                                return 1;
                            }
                        }
                        """),
                nestedFixture(
                        "record-nested",
                        "NestingOuter",
                        "NestedPoint",
                        """
                        package %s;
                        public class NestingOuter {
                            public record NestedPoint(int x, int y) {
                            }
                        }
                        """),
                fixture(
                        "record-own-type-parameter",
                        "GenericBox",
                        """
                        package %s;
                        public record GenericBox<T>(T value) {
                        }
                        """),
                fixture(
                        "record-bounded-type-parameter",
                        "ComparableBox",
                        """
                        package %s;
                        public record ComparableBox<T extends Comparable<T>>(T value) {
                            public int compareToOther(ComparableBox<T> other) {
                                return value.compareTo(other.value);
                            }
                        }
                        """),
                fixture(
                        "record-generic-component-of-own-type-parameter",
                        "GenericListBox",
                        """
                        package %s;
                        import java.util.List;
                        public record GenericListBox<T>(List<T> items) {
                        }
                        """),
                fixture(
                        "annotation-type",
                        "Marker",
                        """
                        package %s;
                        import java.lang.annotation.Retention;
                        import java.lang.annotation.RetentionPolicy;
                        @Retention(RetentionPolicy.RUNTIME)
                        public @interface Marker {
                            String value();
                            int priority() default 0;
                            String[] tags() default {};
                        }
                        """),
                fixture(
                        "generic-supertype",
                        "NumberList",
                        """
                        package %s;
                        import java.util.ArrayList;
                        public class NumberList extends ArrayList<Integer> {
                            public int sumFirstTwo() {
                                return get(0) + get(1);
                            }
                        }
                        """),
                fixture(
                        "shallow-nesting",
                        "OuterWithNested",
                        """
                        package %s;
                        public class OuterWithNested {
                            private final int seed;
                            public OuterWithNested(int seed) {
                                this.seed = seed;
                            }
                            public int seed() {
                                return seed;
                            }
                            public static class StaticNested {
                                public int doubled(int v) {
                                    return v * 2;
                                }
                            }
                            public class Inner {
                                public int withSeed(int v) {
                                    return v + seed;
                                }
                            }
                        }
                        """));
    }

    /** Builds an ordinary (round-tripping) fixture, substituting the shared corpus package into the
     * source's {@code package %s;} line. */
    private static CorpusFixture fixture(
            String displayName, String simpleName, String sourceTemplate) {
        String binaryName = CORPUS_PACKAGE + "." + simpleName;
        return new CorpusFixture(
                displayName,
                binaryName,
                binaryName,
                sourceTemplate.formatted(CORPUS_PACKAGE),
                false);
    }

    /**
     * Builds a fixture whose write side is expected to REFUSE the read-back model outright
     * ({@link CorpusFixture#refusedOnWrite()}) rather than round-trip it.
     */
    private static CorpusFixture fixtureRefusedOnWrite(
            String displayName, String simpleName, String sourceTemplate) {
        String binaryName = CORPUS_PACKAGE + "." + simpleName;
        return new CorpusFixture(
                displayName,
                binaryName,
                binaryName,
                sourceTemplate.formatted(CORPUS_PACKAGE),
                true);
    }

    /**
     * Builds a fixture that round-trips a NESTED member type — {@code outerSimpleName} is the public
     * top-level type the source file must be named after ({@code javac}'s own rule); {@code nestedSuffix}
     * is appended after {@code $} to name the actual binary the mapper reads/writes (the
     * {@code record-nested} fixture: a record nested inside an ordinary class).
     */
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
                sourceTemplate.formatted(CORPUS_PACKAGE),
                false);
    }
}
