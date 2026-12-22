package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.Method;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.bytecode.write.ExternalCallResolver;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.unparsed.UnparsedStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * For <strong>write-side rename-on-copy of a relocated opaque body</strong>
 * (BYTECODE-RELOCATION-1). The delegation transform ({@code @Loggable} and friends) moves an
 * existing, opaque method body verbatim into a differently-named synthetic helper: the original body of
 * {@code m} must be copied byte-for-byte from the source class but written out under the helper name
 * {@code m$original}. The descriptor is unchanged, so the raw {@code Code}/{@code StackMapTable}/
 * exception table are passed through without re-encoding; only the method header's name differs.
 * <p>
 * This is driven by a new write overload
 * {@link BytecodeMapper#write(KekropClass, org.kekrop.bytecode.WriteOptions)}, where the
 * {@code opaqueSourceRemap} maps each opaque <em>target</em> key ({@code name + descriptor}, as emitted)
 * to the <em>source</em> key it is copied from in {@code originalBytes}. An entry {@code {m$original(I)I ->
 * m(I)I}} means "emit a method named {@code m$original} whose body is {@code m}'s original bytecode".
 * <p>
 * The oracle is the BYTECODE-OPACITY-8 oracle for the opaque direction: bytecode validity ({@code BytecodeAssertions}) plus
 * load/execute — the relocated {@code m$original} must execute identically to the original {@code m}. A
 * non-relocated class (empty remap) MUST still round-trip under the same name, unchanged.
 */
@DisplayName("write-side rename-on-copy of a relocated opaque body")
class RelocatedOpaqueBodyRoundTripTest {

    private static final String RELOCATED_INTERNAL = "org/kekrop/bytecode/relocated/Relocated";
    private static final String RELOCATED_BINARY = "org.kekrop.bytecode.relocated.Relocated";
    private static final String SAMENAME_INTERNAL = "org/kekrop/bytecode/relocated/SameName";
    private static final String SAMENAME_BINARY = "org.kekrop.bytecode.relocated.SameName";

    // BYTECODE-RELOCATION-1
    @Test
    @DisplayName(
            "A remapped opaque body is copied from m and emitted under m$original, executing identically")
    void remappedOpaqueBodyIsRelocatedUnderTargetNameAndExecutesIdentically() throws Exception {
        // Arrange: a class whose static `int m(int x)` returns x + 100 (the observable original
        // behavior).
        byte[] originalBytes = buildClassWithStaticMethod(RELOCATED_INTERNAL, "m");
        BytecodeMapper mapper = new BytecodeMapper();

        // A model that declares the SAME body under the helper name `m$original`, marked opaque (a
        // single
        // UnparsedStatement) — the body itself is not modeled; the remap says where its bytecode
        // comes from.
        KekropPlainMethod movedBody =
                new KekropPlainMethodBuilder("m$original", returnType(intType()))
                        .withOwnClass(owner(RELOCATED_BINARY))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withParameter(new KekropMethodParameterBuilder("x", intType()).build())
                        .withStatement(new UnparsedStatementBuilder().build())
                        .build();
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(RELOCATED_BINARY)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(movedBody)
                        .build();

        // The remap: emit the opaque target `m$original(I)I` from the source body of `m(I)I`.
        Map<String, String> opaqueSourceRemap = Map.of("m$original(I)I", "m(I)I");

        // Act: write with the relocation remap.
        byte[] relocated =
                mapper.write(
                        model,
                        WriteOptions.ofOriginalBytes(originalBytes)
                                .withOpaqueSourceRemap(opaqueSourceRemap)
                                .withExternalCallResolver(ExternalCallResolver.FAIL_FAST));

        // Assert (bytecode validity): the re-emitted class passes ClassFile.verify.
        BytecodeAssertions.assertValid(relocated);

        // Assert (behavior): the class loads and `m$original` executes m's original body —
        // m$original(5) == 105.
        Class<?> loaded = new BytesClassLoader().define(RELOCATED_BINARY, relocated);
        Method movedMethod = loaded.getDeclaredMethod("m$original", int.class);
        assertThat(movedMethod.invoke(null, 5)).isEqualTo(105);

        // Assert (relocation): the body was moved, not duplicated — no method named `m` survives in
        // the output,
        // because the model declared only the helper and the source `m` was copied under the target
        // name.
        assertThatThrownBy(() -> loaded.getDeclaredMethod("m", int.class))
                .isInstanceOf(NoSuchMethodException.class);
    }

    // BYTECODE-RELOCATION-1
    @Test
    @DisplayName(
            "An empty remap leaves a non-relocated opaque class round-tripping under the same name")
    void emptyRemapKeepsSameNameOpaqueRoundTrip() throws Exception {
        // Arrange: a class whose static `int f(int x)` returns x * 2, read into a model with an
        // opaque body.
        byte[] originalBytes = buildClassWithStaticMethod(SAMENAME_INTERNAL, "f");
        BytecodeMapper mapper = new BytecodeMapper();
        KekropClass<?> model = mapper.read(originalBytes);

        // Act: write through the new overload with an EMPTY remap — behavior must be unchanged
        // (same name).
        byte[] roundTripped =
                mapper.write(
                        model,
                        WriteOptions.ofOriginalBytes(originalBytes)
                                .withOpaqueSourceRemap(Map.of())
                                .withExternalCallResolver(ExternalCallResolver.FAIL_FAST));

        // Assert (validity + behavior): valid bytes, and `f` still exists and executes identically
        // — f(6) == 12.
        BytecodeAssertions.assertValid(roundTripped);
        Class<?> loaded = new BytesClassLoader().define(SAMENAME_BINARY, roundTripped);
        Method sameNameMethod = loaded.getDeclaredMethod("f", int.class);
        assertThat(sameNameMethod.invoke(null, 6)).isEqualTo(12);
    }

    // BYTECODE-OPACITY-6
    @Test
    @DisplayName(
            "An opaque body with no original bytes fails fast — there is nothing to copy the body from")
    void opaqueBodyWithoutOriginalBytesFailsFast() {
        // Arrange: a plain class with a single opaque method `m`, but NO source bytes to copy its
        // body from.
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(RELOCATED_BINARY)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(opaqueStaticIntMethod("m"))
                        .build();
        BytecodeMapper mapper = new BytecodeMapper();

        // Act + Assert: an opaque body needs originalBytes to be copied from; null MUST fail fast.
        assertThatThrownBy(() ->
                        mapper.write(
                                model,
                                WriteOptions.defaults()
                                        .withOpaqueSourceRemap(Map.of())
                                        .withExternalCallResolver(ExternalCallResolver.FAIL_FAST)))
                .isInstanceOf(BytecodeException.class);
    }

    // BYTECODE-RELOCATION-2
    @Test
    @DisplayName("Two opaque bodies remapped to the same source key fail fast")
    void duplicateSourceKeyCollisionFailsFast() {
        // Arrange: two opaque methods `a$original` and `b$original`, both remapped onto the SAME
        // source
        // `s(I)I`. A well-formed relocation remap must map distinct opaque bodies to distinct
        // sources.
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(RELOCATED_BINARY)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(opaqueStaticIntMethod("a$original"))
                        .withMethod(opaqueStaticIntMethod("b$original"))
                        .build();
        Map<String, String> collidingRemap =
                Map.of("a$original(I)I", "s(I)I", "b$original(I)I", "s(I)I");
        // A non-null source is supplied so the ONLY reason to fail is the source-key collision, not
        // missing bytes.
        byte[] originalBytes = buildClassWithStaticMethod(RELOCATED_INTERNAL, "s");
        BytecodeMapper mapper = new BytecodeMapper();

        // Act + Assert: the colliding source keys are rejected with a message naming the same
        // source key.
        assertThatThrownBy(() ->
                        mapper.write(
                                model,
                                WriteOptions.ofOriginalBytes(originalBytes)
                                        .withOpaqueSourceRemap(collidingRemap)
                                        .withExternalCallResolver(ExternalCallResolver.FAIL_FAST)))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining("same source key");
    }

    // --- Fixtures --------------------------------------------------------------------------------

    /**
     * A {@code public static int <name>(int x)} method carrying an opaque body (a single
     * {@code UnparsedStatement}). The body itself is not modeled; a remap says where its bytecode comes from.
     * Owner is fixed to {@link #RELOCATED_BINARY} — irrelevant to the fail-fast guards under test.
     */
    private static KekropPlainMethod opaqueStaticIntMethod(String name) {
        return new KekropPlainMethodBuilder(name, returnType(intType()))
                .withOwnClass(owner(RELOCATED_BINARY))
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC)
                .withParameter(new KekropMethodParameterBuilder("x", intType()).build())
                .withStatement(new UnparsedStatementBuilder().build())
                .build();
    }

    /**
     * Builds a minimal class with a single {@code public static int <methodName>(int x)} whose body is
     * observable: for {@code m} it returns {@code x + 100}, for any other name {@code x * 2}. The two
     * behaviors are distinct so the relocation oracle cannot pass by coincidence.
     */
    private static byte[] buildClassWithStaticMethod(String internalName, String methodName) {
        return ClassFile.of()
                .build(
                        ClassDesc.ofInternalName(internalName),
                        clb -> {
                            clb.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            clb.withFlags(ClassFile.ACC_PUBLIC);
                            clb.withSuperclass(ConstantDescs.CD_Object);
                            clb.withMethodBody(
                                    methodName,
                                    MethodTypeDesc.of(ConstantDescs.CD_int, ConstantDescs.CD_int),
                                    ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                                    cob -> {
                                        cob.iload(0);
                                        if (methodName.equals("m")) {
                                            cob.bipush(100).iadd();
                                        } else {
                                            cob.iconst_2().imul();
                                        }
                                        cob.ireturn();
                                    });
                        });
    }

    /** A bare plain class with the given qualified name, used only as a member's {@code ownClass}. */
    private static KekropClass<?> owner(String qName) {
        return new KekropPlainClassBuilder().withQName(qName).build();
    }

    private static KekropType intType() {
        return new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
    }

    /** Wraps a raw type as a method return type. */
    private static KekropReturnType returnType(KekropType type) {
        return new KekropReturnTypeBuilder(type).build();
    }

    /** A minimal class loader that defines a class from a byte array. */
    private static final class BytesClassLoader extends ClassLoader {
        Class<?> define(String binaryName, byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }
}
