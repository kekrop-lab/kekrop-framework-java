package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.staticinit.KekropStaticInitializer;
import org.kekrop.model.ast.statement.unparsed.UnparsedStatement;

/**
 * Happy-path specification for the <strong>opaque method body</strong> round-trip through the
 * {@link BytecodeMapper} facade (BYTECODE-OPACITY-1): a normal plain class with concrete
 * methods, a constructor ({@code <init>}) and a static initializer ({@code <clinit>}) is read into the
 * model with opaque bodies, written back via {@link BytecodeMapper#write(KekropClass, org.kekrop.bytecode.WriteOptions)} carrying
 * those bodies verbatim, passes {@code BytecodeAssertions}, and loads and executes identically.
 * <p>
 * The oracle here is NOT model equality of bodies (there is no body AST — the bodies are opaque): it is
 * bytecode validity plus load/execute behavior (the BYTECODE-OPACITY-8 oracle for the opaque direction). The structural
 * side asserts only that each concrete member is marked opaque (a single {@link UnparsedStatement} body).
 */
class OpaqueBodyRoundTripTest {

    private static final String INTERNAL_NAME = "org/kekrop/bytecode/opaque/Sample";
    private static final String BINARY_NAME = "org.kekrop.bytecode.opaque.Sample";

    // BYTECODE-OPACITY-4, BYTECODE-OPACITY-5
    // Pins FRAMEWORK-OPACITY-2
    @Test
    void concreteClassReadWritesBackAndExecutesIdentically() throws Exception {
        // Arrange: a real concrete class — a static field initialized in <clinit>, a default
        // constructor,
        // an instance method with a real body, and a static method that reads the static field.
        byte[] originalBytes = buildSampleClass();
        BytecodeMapper mapper = new BytecodeMapper();

        // Act: read into the model, then write back carrying the opaque bodies from the original
        // bytes.
        KekropClass<?> model = mapper.read(originalBytes);
        byte[] roundTripped = mapper.write(model, WriteOptions.ofOriginalBytes(originalBytes));

        // Assert (structure): every concrete member is opaque — a single UnparsedStatement body.
        assertThat(model).isInstanceOf(KekropPlainClass.class);
        KekropPlainClass plainModel = (KekropPlainClass) model;
        KekropPlainMethod triple = methodNamed(plainModel, "triple");
        assertThat(triple.getStatementList().size()).isEqualTo(1);
        assertThat(triple.getStatementList().get(0)).isInstanceOf(UnparsedStatement.class);
        assertThat(plainModel.getConstructorList()).hasSize(1);
        KekropConstructor constructor = plainModel.getConstructorList().get(0);
        assertThat(constructor.getStatementList().get(0)).isInstanceOf(UnparsedStatement.class);
        assertThat(plainModel.getStaticInitializerList()).hasSize(1);
        KekropStaticInitializer staticInitializer = plainModel.getStaticInitializerList().get(0);
        assertThat(staticInitializer.getStatementList().get(0))
                .isInstanceOf(UnparsedStatement.class);

        // Assert (bytecode validity): the re-emitted class passes ClassFile.verify.
        BytecodeAssertions.assertValid(roundTripped);

        // Assert (behavior): the class loads, instantiates, and its bodies run identically — the
        // instance
        // method computes x*3 and the static method returns the <clinit>-initialized field value.
        Class<?> loaded = new BytesClassLoader().define(BINARY_NAME, roundTripped);
        Object instance = loaded.getDeclaredConstructor().newInstance();
        Method tripleMethod = loaded.getDeclaredMethod("triple", int.class);
        assertThat(tripleMethod.invoke(instance, 5)).isEqualTo(15);
        Method baseMethod = loaded.getDeclaredMethod("base");
        assertThat(baseMethod.invoke(null)).isEqualTo(10);
    }

    // BYTECODE-OPACITY-6
    @Test
    void writeWithoutOriginalBytesRejectsAnOpaqueBody() {
        BytecodeMapper mapper = new BytecodeMapper();
        KekropClass<?> model = mapper.read(buildSampleClass());

        // The no-bytes overload cannot copy an opaque body: it must fail fast, not emit an invalid
        // class.
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> mapper.write(model))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining("opaque");
    }

    /** Finds the declared plain method with the given name (the fixture has no overloads). */
    private static KekropPlainMethod methodNamed(KekropPlainClass model, String name) {
        for (KekropPlainMethod method : model.getDeclaredMethods()) {
            if (method.getName().equals(name)) {
                return method;
            }
        }
        throw new AssertionError("no method named " + name);
    }

    /**
     * Builds, with the Class-File API, a concrete fixture class:
     * <pre>
     *   public class Sample {
     *       static int BASE;          // set to 10 in &lt;clinit&gt;
     *       public Sample() {}        // default constructor
     *       public int triple(int x) { return x * 3; }
     *       public static int base()  { return BASE; }
     *   }
     * </pre>
     */
    private static byte[] buildSampleClass() {
        ClassDesc self = ClassDesc.ofInternalName(INTERNAL_NAME);
        return ClassFile.of()
                .build(
                        self,
                        clb -> {
                            clb.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            clb.withFlags(ClassFile.ACC_PUBLIC);
                            clb.withSuperclass(ConstantDescs.CD_Object);
                            clb.withField("BASE", ConstantDescs.CD_int, ClassFile.ACC_STATIC);

                            clb.withMethodBody(
                                    "<clinit>",
                                    ConstantDescs.MTD_void,
                                    ClassFile.ACC_STATIC,
                                    cob ->
                                            cob.bipush(10)
                                                    .putstatic(self, "BASE", ConstantDescs.CD_int)
                                                    .return_());

                            clb.withMethodBody(
                                    "<init>",
                                    ConstantDescs.MTD_void,
                                    ClassFile.ACC_PUBLIC,
                                    cob ->
                                            cob.aload(0)
                                                    .invokespecial(
                                                            ConstantDescs.CD_Object,
                                                            "<init>",
                                                            ConstantDescs.MTD_void)
                                                    .return_());

                            clb.withMethodBody(
                                    "triple",
                                    MethodTypeDesc.of(ConstantDescs.CD_int, ConstantDescs.CD_int),
                                    ClassFile.ACC_PUBLIC,
                                    cob -> cob.iload(1).iconst_3().imul().ireturn());

                            clb.withMethodBody(
                                    "base",
                                    MethodTypeDesc.of(ConstantDescs.CD_int),
                                    ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                                    cob ->
                                            cob.getstatic(self, "BASE", ConstantDescs.CD_int)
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
