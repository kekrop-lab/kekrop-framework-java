package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassSignature;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.SignatureAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.Method;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;

/**
 * For the compiler-generated <strong>bridge method</strong>
 * round-trip: a class carrying a bridge whose name and parameter list collide with the method it
 * bridges (return type differing under erasure, e.g. {@code java.lang.String#resolveConstantDesc})
 * now reads without throwing, and any bridge — colliding or not — is preserved verbatim on write,
 * since {@link org.kekrop.bytecode.read.ClassModelVisitor} never lets one enter the model at all.
 * <p>
 * The oracle: {@link #stringResolveConstantDescCollisionReadsWithoutThrowing()} is the primary
 * reproduction — it collides on {@code resolveConstantDesc} and is JDK-version-independent, unlike the
 * {@code SequencedCollection} cases ({@link #linkedHashSetReversedCollisionReadsWithoutThrowing()}).
 * {@code TreeSet} does not reproduce the collision on this JDK, so it is exercised only as a regression
 * case alongside {@code HashSet} ({@link #hashSetAndTreeSetStillRead()}) — nothing that reads today may
 * stop reading. The write half is proven by {@link #stringRoundTripPreservesEveryBridgeMethod()} (a
 * suite that only proved the read half would still pass with the write half entirely missing) and
 * behaviourally by {@link #genericInterfaceBridgeDispatchesCorrectlyThroughTheLoadedClass()}.
 * {@link #inheritedBridgeTargetRoundTripsCleanly()} pins the false positive an earlier, removed
 * write-side guard produced: a class whose bridge forwards to a method inherited from a superclass must
 * still round-trip untouched (real {@code javac} output, not hand-assembled bytecode, so it pins what the
 * compiler actually emits rather than a guess at its shape).
 */
class BridgeMethodRoundTripTest {

    private static final String BRIDGE_SAMPLE_INTERNAL_NAME =
            "org/kekrop/bytecode/bridge/BridgeSample";
    private static final String BRIDGE_SAMPLE_BINARY_NAME =
            "org.kekrop.bytecode.bridge.BridgeSample";

    private static final String INHERITED_BRIDGE_TARGET_BINARY_NAME =
            "org.kekrop.bytecode.bridge.inherited.C";
    private static final String INHERITED_BRIDGE_TARGET_SOURCE =
            """
            package org.kekrop.bytecode.bridge.inherited;

            class B {
                public int compareTo(C other) {
                    return 0;
                }
            }

            class C extends B implements Comparable<C> {
            }
            """;

    // BYTECODE-BRIDGES-1
    @Test
    void stringResolveConstantDescCollisionReadsWithoutThrowing() throws IOException {
        byte[] originalBytes = classBytes(String.class);
        BytecodeMapper mapper = new BytecodeMapper();

        assertThatCode(() -> mapper.read(originalBytes)).doesNotThrowAnyException();
    }

    // BYTECODE-BRIDGES-1
    @Test
    void linkedHashSetReversedCollisionReadsWithoutThrowing() throws IOException {
        byte[] originalBytes = classBytes(LinkedHashSet.class);
        BytecodeMapper mapper = new BytecodeMapper();

        assertThatCode(() -> mapper.read(originalBytes)).doesNotThrowAnyException();
    }

    // BYTECODE-BRIDGES-1
    @Test
    void hashSetAndTreeSetStillRead() throws IOException {
        BytecodeMapper mapper = new BytecodeMapper();

        assertThatCode(() -> mapper.read(classBytes(HashSet.class))).doesNotThrowAnyException();
        assertThatCode(() -> mapper.read(classBytes(TreeSet.class))).doesNotThrowAnyException();
    }

    // BYTECODE-BRIDGES-2
    @Test
    void stringRoundTripPreservesEveryBridgeMethod() throws IOException {
        byte[] originalBytes = classBytes(String.class);
        BytecodeMapper mapper = new BytecodeMapper();

        KekropClass<?> model = mapper.read(originalBytes);
        byte[] roundTripped = mapper.write(model, WriteOptions.ofOriginalBytes(originalBytes));

        // Assert (bytecode validity): the re-emitted class passes ClassFile.verify.
        BytecodeAssertions.assertValid(roundTripped);

        // Assert (this is the test that matters): every bridge method the original class declared
        // is
        // still declared in the regenerated bytes, with ACC_BRIDGE still set — a suite that only
        // proved
        // String now reads would pass even with the write half (ClassEmitter#collectBridgeSources)
        // entirely missing.
        Map<String, Integer> originalBridges = bridgeMethods(originalBytes);
        Map<String, Integer> roundTrippedBridges = bridgeMethods(roundTripped);
        assertThat(originalBridges).isNotEmpty();
        for (Map.Entry<String, Integer> bridge : originalBridges.entrySet()) {
            assertThat(roundTrippedBridges).containsKey(bridge.getKey());
            assertThat(roundTrippedBridges.get(bridge.getKey()) & ClassFile.ACC_BRIDGE).isNotZero();
        }
    }

    // BYTECODE-BRIDGES-1, BYTECODE-BRIDGES-2
    @Test
    void genericInterfaceBridgeDispatchesCorrectlyThroughTheLoadedClass() throws Exception {
        // A class implementing a generic interface (Comparable<BridgeSample>) carries a real bridge
        // (compareTo(Object)I) alongside the erasure-typed method it forwards to
        // (compareTo(BridgeSample)I)
        // — a non-colliding bridge (different parameter lists), which read and wrote correctly even
        // before
        // bridge methods were skipped on read, but was carried in the model as a spurious extra
        // method. It must now be skipped on
        // read and reconstructed verbatim on write instead.
        byte[] originalBytes = buildBridgeSample();
        BytecodeMapper mapper = new BytecodeMapper();

        KekropClass<?> model = mapper.read(originalBytes);
        assertThat(model).isInstanceOf(KekropPlainClass.class);
        KekropPlainClass plainModel = (KekropPlainClass) model;

        // Assert (structure): the model carries exactly one "compareTo" — the bridge never entered
        // it.
        long compareToCount = 0;
        for (KekropPlainMethod method : plainModel.getDeclaredMethods()) {
            if (method.getName().equals("compareTo")) {
                compareToCount++;
            }
        }
        assertThat(compareToCount).isEqualTo(1);

        byte[] roundTripped = mapper.write(model, WriteOptions.ofOriginalBytes(originalBytes));
        BytecodeAssertions.assertValid(roundTripped);

        // Assert (the bridge survived the round-trip verbatim, ACC_BRIDGE still set).
        Map<String, Integer> roundTrippedBridges = bridgeMethods(roundTripped);
        String bridgeKey = "compareTo(Ljava/lang/Object;)I";
        assertThat(roundTrippedBridges).containsKey(bridgeKey);
        assertThat(roundTrippedBridges.get(bridgeKey) & ClassFile.ACC_BRIDGE).isNotZero();

        // Assert (behaviour): loading the regenerated class and invoking the bridge itself — the
        // exact
        // method an erased Comparable-typed call site would target — still dispatches to the real,
        // erasure-typed implementation and returns the correct result.
        Class<?> loaded = new BytesClassLoader().define(BRIDGE_SAMPLE_BINARY_NAME, roundTripped);
        Object small = loaded.getDeclaredConstructor(int.class).newInstance(1);
        Object big = loaded.getDeclaredConstructor(int.class).newInstance(2);
        Method bridgeMethod = loaded.getMethod("compareTo", Object.class);
        assertThat((int) bridgeMethod.invoke(small, big)).isLessThan(0);
        assertThat((int) bridgeMethod.invoke(big, small)).isGreaterThan(0);
    }

    // BYTECODE-BRIDGES-2
    @Test
    void inheritedBridgeTargetRoundTripsCleanly() throws IOException {
        // Real javac output: C declares only a bridge compareTo(Object) that forwards to
        // compareTo(C),
        // which lives entirely in the superclass B — C's own model declares no method named
        // "compareTo"
        // at all. No mutation is involved; this is what an ordinary read-then-write of an untouched
        // inheriting class produces today, and it must keep working (a write-side guard tried
        // here once, checking only the model's own declared methods, rejected this exact untouched
        // class —
        // it could not tell "the target was removed" apart from "the target always lived in a
        // superclass",
        // since kekrop-bytecode is a stateless, per-class translator with no view of the type
        // hierarchy at all).
        byte[] originalBytes =
                compileToClassBytes(
                        INHERITED_BRIDGE_TARGET_BINARY_NAME, INHERITED_BRIDGE_TARGET_SOURCE);
        BytecodeMapper mapper = new BytecodeMapper();

        KekropClass<?> model = mapper.read(originalBytes);
        byte[] roundTripped = mapper.write(model, WriteOptions.ofOriginalBytes(originalBytes));

        BytecodeAssertions.assertValid(roundTripped);
        Map<String, Integer> roundTrippedBridges = bridgeMethods(roundTripped);
        assertThat(roundTrippedBridges).containsKey("compareTo(Ljava/lang/Object;)I");
    }

    /**
     * Compiles a single fixture source with the platform {@link JavaCompiler} to a temporary output
     * directory and returns the bytes of the named top-level {@code .class} file — the same
     * compile-at-test-time approach {@code MapperAcceptanceHarnessTest} uses, so this pins what
     * {@code javac} actually emits rather than a hand-assembled guess at its shape. Compiles against
     * {@code --release 25} to match the mapper's pinned {@code V25} write target.
     */
    private static byte[] compileToClassBytes(String binaryName, String source) throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertThat(compiler)
                .as("system Java compiler (the test JVM must be a JDK, not a JRE)")
                .isNotNull();

        Path outputDir = Files.createTempDirectory("kekrop-bridge-inherited");
        try (StandardJavaFileManager fileManager =
                compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            fileManager.setLocation(StandardLocation.CLASS_OUTPUT, List.of(outputDir.toFile()));

            StringWriter diagnostics = new StringWriter();
            JavaFileObject sourceFile = new StringSource(binaryName, source);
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
                    .as("javac compiled fixture %s%n%s", binaryName, diagnostics)
                    .isTrue();

            Path classFile = outputDir.resolve(binaryName.replace('.', '/') + ".class");
            return Files.readAllBytes(classFile);
        } finally {
            deleteRecursively(outputDir);
        }
    }

    /**
     * Best-effort recursive delete of a directory tree (the compiler may emit several {@code .class}
     * files into it). Cleanup failures are swallowed on purpose: this runs from a {@code finally}, so it
     * must never replace a primary failure (e.g. a javac diagnostic) with a temp-file delete error.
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

    /** Reads a loaded class's own {@code .class} bytes off its defining module/loader. */
    private static byte[] classBytes(Class<?> clazz) throws IOException {
        String resourceName = clazz.getSimpleName() + ".class";
        try (InputStream in = clazz.getResourceAsStream(resourceName)) {
            if (in == null) {
                throw new IOException("no class-file resource for " + clazz.getName());
            }
            return in.readAllBytes();
        }
    }

    /** Every method carrying {@code ACC_BRIDGE}, keyed by {@code name + descriptor}, valued by {@code access}. */
    private static Map<String, Integer> bridgeMethods(byte[] bytes) {
        Map<String, Integer> bridges = new HashMap<>();
        for (MethodModel method : ClassFile.of().parse(bytes).methods()) {
            int access = method.flags().flagsMask();
            if ((access & ClassFile.ACC_BRIDGE) != 0) {
                bridges.put(
                        method.methodName().stringValue() + method.methodType().stringValue(),
                        access);
            }
        }
        return bridges;
    }

    /**
     * Hand-builds, with the Class-File API, a class implementing a generic interface with a real (non-colliding)
     * bridge:
     * <pre>
     *   public class BridgeSample implements Comparable&lt;BridgeSample&gt; {
     *       private final int value;
     *       public BridgeSample(int value) { this.value = value; }
     *       public int compareTo(BridgeSample other) { return Integer.compare(value, other.value); }
     *       public int compareTo(Object o) { return compareTo((BridgeSample) o); } // ACC_BRIDGE|ACC_SYNTHETIC
     *   }
     * </pre>
     */
    private static byte[] buildBridgeSample() {
        ClassDesc self = ClassDesc.ofInternalName(BRIDGE_SAMPLE_INTERNAL_NAME);
        MethodTypeDesc compareToSelf = MethodTypeDesc.of(ConstantDescs.CD_int, self);
        return ClassFile.of()
                .build(
                        self,
                        clb -> {
                            clb.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            clb.withFlags(ClassFile.ACC_PUBLIC);
                            clb.withSuperclass(ConstantDescs.CD_Object);
                            clb.withInterfaceSymbols(
                                    ClassDesc.ofInternalName("java/lang/Comparable"));
                            clb.with(
                                    SignatureAttribute.of(
                                            ClassSignature.parseFrom(
                                                    "Ljava/lang/Object;Ljava/lang/Comparable<L"
                                                            + BRIDGE_SAMPLE_INTERNAL_NAME
                                                            + ";>;")));

                            clb.withField(
                                    "value",
                                    ConstantDescs.CD_int,
                                    ClassFile.ACC_PRIVATE | ClassFile.ACC_FINAL);

                            clb.withMethodBody(
                                    "<init>",
                                    MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_int),
                                    ClassFile.ACC_PUBLIC,
                                    cob ->
                                            cob.aload(0)
                                                    .invokespecial(
                                                            ConstantDescs.CD_Object,
                                                            "<init>",
                                                            ConstantDescs.MTD_void)
                                                    .aload(0)
                                                    .iload(1)
                                                    .putfield(self, "value", ConstantDescs.CD_int)
                                                    .return_());

                            clb.withMethodBody(
                                    "compareTo",
                                    compareToSelf,
                                    ClassFile.ACC_PUBLIC,
                                    cob ->
                                            cob.aload(0)
                                                    .getfield(self, "value", ConstantDescs.CD_int)
                                                    .aload(1)
                                                    .getfield(self, "value", ConstantDescs.CD_int)
                                                    .invokestatic(
                                                            ClassDesc.ofInternalName(
                                                                    "java/lang/Integer"),
                                                            "compare",
                                                            MethodTypeDesc.of(
                                                                    ConstantDescs.CD_int,
                                                                    ConstantDescs.CD_int,
                                                                    ConstantDescs.CD_int))
                                                    .ireturn());

                            clb.withMethodBody(
                                    "compareTo",
                                    MethodTypeDesc.of(
                                            ConstantDescs.CD_int, ConstantDescs.CD_Object),
                                    ClassFile.ACC_PUBLIC
                                            | ClassFile.ACC_BRIDGE
                                            | ClassFile.ACC_SYNTHETIC,
                                    cob ->
                                            cob.aload(0)
                                                    .aload(1)
                                                    .checkcast(self)
                                                    .invokevirtual(self, "compareTo", compareToSelf)
                                                    .ireturn());
                        });
    }

    /** A minimal class loader that defines a class from a byte array. */
    private static final class BytesClassLoader extends ClassLoader {
        Class<?> define(String binaryName, byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }
}
