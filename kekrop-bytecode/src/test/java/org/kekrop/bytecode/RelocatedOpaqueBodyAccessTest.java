package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.classfile.ClassBuilder;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.Label;
import java.lang.classfile.attribute.DeprecatedAttribute;
import java.lang.classfile.constantpool.ConstantPoolBuilder;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.bytecode.write.ExternalCallResolver;
import org.kekrop.bytecode.write.OpaqueBodyCopier;
import org.kekrop.bytecode.write.OpaqueMethodTarget;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.unparsed.UnparsedStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * For <strong>write-side re-flag-on-copy of an opaque method body</strong>
 * (BYTECODE-RELOCATION-3). The copy pass was taught to <em>rename</em> a relocated body;
 * its {@code access} bitset, however, was still whatever the source class file carried, so a
 * modelled access level on an opaque method was inert. That made the delegation transform
 * ({@code @Loggable} and friends) unable to keep its relocated {@code <name>$original} helper
 * {@code private}: the model said {@code private}, the emitted class file stayed {@code public}, and
 * weaving silently widened the woven class's public API.
 * <p>
 * The contract pinned here: an opaque method's <strong>header</strong> follows the model — only its
 * <strong>body</strong> is opaque (BYTECODE-RELOCATION-3) — while the body stays a byte-for-byte copy. The flags the model
 * has no home for ({@code ACC_SYNTHETIC}/{@code ACC_BRIDGE}/{@code ACC_VARARGS}/{@code ACC_DEPRECATED},
 * BYTECODE-MODIFIERS-7 GAPS) are dropped on read, so they cannot be restated by the model and are instead carried
 * over from the source — otherwise a mere copy would erase them.
 * <p>
 * The oracle is the BYTECODE-OPACITY-8 oracle for the opaque direction — {@code BytecodeAssertions} plus load/execute —
 * strengthened with a byte-identity check on the copied {@code Code} attribute (via {@link #parseMethods},
 * a minimal class-file walker) so that a re-flagged header cannot silently cost the verbatim body.
 */
@DisplayName("write-side re-flag-on-copy of an opaque method body")
class RelocatedOpaqueBodyAccessTest {

    private static final String INTERNAL_PREFIX = "org/kekrop/bytecode/relocated/";
    private static final String BINARY_PREFIX = "org.kekrop.bytecode.relocated.";

    // BYTECODE-OPACITY-5, BYTECODE-RELOCATION-3
    @Test
    @DisplayName(
            "A relocated helper carries the MODELLED private access, a verbatim body, and executes")
    void relocatedHelperCarriesModelledAccessWithVerbatimBody() throws Exception {
        // Arrange: a class whose PUBLIC static `int m(int x)` returns x + 100 (the observable
        // original body).
        byte[] originalBytes = buildClassWithStaticIntMethod("Access", "m");
        BytecodeMapper mapper = new BytecodeMapper();

        // A model that declares the same body under the helper name `m$original`, marked opaque and
        // — the
        // point of the test — declared PRIVATE, whereas the source method it is copied from is
        // PUBLIC.
        KekropPlainMethod helper =
                new KekropPlainMethodBuilder("m$original", returnType(intType()))
                        .withOwnClass(owner("Access"))
                        .withAccessLevel(AccessLevel.PRIVATE)
                        .withModifier(KekropModifier.STATIC)
                        .withParameter(new KekropMethodParameterBuilder("x", intType()).build())
                        .withStatement(new UnparsedStatementBuilder().build())
                        .build();
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName("Access"))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(helper)
                        .build();

        // Act: relocate `m(I)I`'s body into the modelled `m$original(I)I`.
        byte[] relocated =
                mapper.write(
                        model,
                        WriteOptions.ofOriginalBytes(originalBytes)
                                .withOpaqueSourceRemap(Map.of("m$original(I)I", "m(I)I"))
                                .withExternalCallResolver(ExternalCallResolver.FAIL_FAST));

        // Assert (bytecode validity): the re-emitted class passes ClassFile.verify.
        BytecodeAssertions.assertValid(relocated);

        // Assert: the emitted helper carries the MODELLED access — private static, NOT the source's
        // public static. Asserted as the exact bitset, so a surviving ACC_PUBLIC cannot hide behind
        // an OR.
        MethodInfo emittedHelper = parseMethods(relocated).get("m$original(I)I");
        assertThat(emittedHelper).as("the relocated helper is present in the output").isNotNull();
        assertThat(emittedHelper.access())
                .as(
                        "the helper's access is the model's (private static), not the source's (public static)")
                .isEqualTo(ClassFile.ACC_PRIVATE | ClassFile.ACC_STATIC);

        // Assert (opacity, BYTECODE-OPACITY-1): only the HEADER changed — the body is copied
        // byte-for-byte.
        MethodInfo sourceMethod = parseMethods(originalBytes).get("m(I)I");
        assertThat(emittedHelper.code())
                .as("the relocated body is a byte-identical copy of the original's Code attribute")
                .isEqualTo(sourceMethod.code());

        // Assert (behavior): the class loads and the now-private helper still executes m's body — 5
        // → 105.
        Class<?> loaded = new BytesClassLoader().define(binaryName("Access"), relocated);
        Method movedMethod = loaded.getDeclaredMethod("m$original", int.class);
        assertThat(Modifier.isPrivate(movedMethod.getModifiers()))
                .as(
                        "the helper is private as seen through reflection — the class's API is not widened")
                .isTrue();
        movedMethod.setAccessible(true);
        assertThat(movedMethod.invoke(null, 5)).isEqualTo(105);
    }

    // BYTECODE-RELOCATION-3
    @Test
    @DisplayName(
            "Re-flagging a copy preserves the source flags the model cannot express (varargs, deprecated)")
    void unmodelledSourceFlagsSurviveTheReFlaggedCopy() throws Exception {
        // Arrange: a PUBLIC, VARARGS, deprecated `static int sum(int... xs)` returning xs.length +
        // 100.
        // ACC_VARARGS and the Deprecated attribute have no model representation
        // (BYTECODE-MODIFIERS-7 GAPS), so they
        // are dropped on read and the model cannot restate them — taking the whole bitset from the
        // model
        // would erase them from a body that is merely being copied.
        byte[] originalBytes = buildClassWithVarargsMethod("Varargs");
        BytecodeMapper mapper = new BytecodeMapper();

        KekropPlainMethod helper =
                new KekropPlainMethodBuilder("sum$original", returnType(intType()))
                        .withOwnClass(owner("Varargs"))
                        .withAccessLevel(AccessLevel.PRIVATE)
                        .withModifier(KekropModifier.STATIC)
                        .withParameter(
                                new KekropMethodParameterBuilder("xs", arrayOf(intType())).build())
                        .withStatement(new UnparsedStatementBuilder().build())
                        .build();
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName("Varargs"))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(helper)
                        .build();

        // Act: relocate the body, narrowing the modelled access to private.
        byte[] relocated =
                mapper.write(
                        model,
                        WriteOptions.ofOriginalBytes(originalBytes)
                                .withOpaqueSourceRemap(Map.of("sum$original([I)I", "sum([I)I"))
                                .withExternalCallResolver(ExternalCallResolver.FAIL_FAST));

        // Assert: valid bytes, and the header is (modelled access) + (source's unmodelled flags).
        BytecodeAssertions.assertValid(relocated);
        MethodInfo emittedHelper = parseMethods(relocated).get("sum$original([I)I");
        assertThat(emittedHelper).as("the relocated helper is present in the output").isNotNull();
        assertThat(emittedHelper.access())
                .as(
                        "modelled visibility/static from the model, ACC_VARARGS carried over from the source")
                .isEqualTo(ClassFile.ACC_PRIVATE | ClassFile.ACC_STATIC | ClassFile.ACC_VARARGS);
        // Deprecation is the Deprecated ATTRIBUTE of the method, not an access flag, so it is
        // asserted on the
        // attribute itself: it travels with the passed-through method.
        assertThat(emittedHelper.attributeNames())
                .as("the source's Deprecated attribute survives the copy")
                .contains("Deprecated");
        assertThat(emittedHelper.code())
                .as("the relocated body is a byte-identical copy of the original's Code attribute")
                .isEqualTo(parseMethods(originalBytes).get("sum([I)I").code());

        // Assert (behavior): the helper still executes the original body — sum(1, 2, 3) → 3 + 100.
        Class<?> loaded = new BytesClassLoader().define(binaryName("Varargs"), relocated);
        Method movedMethod = loaded.getDeclaredMethod("sum$original", int[].class);
        assertThat(movedMethod.isVarArgs()).as("the copied helper is still varargs").isTrue();
        movedMethod.setAccessible(true);
        assertThat(movedMethod.invoke(null, (Object) new int[] {1, 2, 3})).isEqualTo(103);
    }

    @Test
    @DisplayName("An opaque constructor carries the MODELLED access, not the source's")
    void opaqueConstructorCarriesModelledAccess() throws Exception {
        // Arrange: a class with a PUBLIC no-arg constructor whose body is `super()`. The copier
        // handles
        // <init> exactly like a plain method (BYTECODE-OPACITY-5), so the model must be
        // authoritative there too.
        byte[] originalBytes = buildClassWithConstructor("PrivateCtor");
        BytecodeMapper mapper = new BytecodeMapper();

        // The model declares that same constructor PRIVATE, with an opaque body (no remap: a
        // same-name copy).
        KekropConstructor constructor =
                new KekropConstructorBuilder()
                        .withOwnClass(owner("PrivateCtor"))
                        .withAccessLevel(AccessLevel.PRIVATE)
                        .withStatement(new UnparsedStatementBuilder().build())
                        .build();
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName("PrivateCtor"))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(constructor)
                        .build();

        // Act + Assert: valid bytes whose <init> is private, with a byte-identical body.
        byte[] emitted =
                mapper.write(
                        model,
                        WriteOptions.ofOriginalBytes(originalBytes)
                                .withOpaqueSourceRemap(Map.of())
                                .withExternalCallResolver(ExternalCallResolver.FAIL_FAST));
        BytecodeAssertions.assertValid(emitted);
        MethodInfo emittedConstructor = parseMethods(emitted).get("<init>()V");
        assertThat(emittedConstructor).as("the constructor is present in the output").isNotNull();
        assertThat(emittedConstructor.access())
                .as("the constructor's access is the model's (private), not the source's (public)")
                .isEqualTo(ClassFile.ACC_PRIVATE);
        assertThat(emittedConstructor.code())
                .as(
                        "the constructor's body is a byte-identical copy of the original's Code attribute")
                .isEqualTo(parseMethods(originalBytes).get("<init>()V").code());

        // Assert (behavior): the class loads and the private constructor still runs.
        Class<?> loaded = new BytesClassLoader().define(binaryName("PrivateCtor"), emitted);
        Constructor<?> reflected = loaded.getDeclaredConstructor();
        assertThat(Modifier.isPrivate(reflected.getModifiers())).isTrue();
        reflected.setAccessible(true);
        assertThat(reflected.newInstance()).isNotNull();
    }

    @Test
    @DisplayName("An opaque static initializer stays ACC_STATIC and still runs")
    void opaqueStaticInitializerKeepsItsJvmMandatedAccess() throws Exception {
        // Arrange: `static int TOTAL; static { TOTAL = 42; }` read into a model — the <clinit> is
        // opaque.
        // Its access is fixed by the JVM (ACC_STATIC, JVMS §2.9.2), not modelled: a non-static
        // <clinit> is
        // ignored outright, so a naive "take the whole bitset from the model" would silently kill
        // static init.
        byte[] originalBytes = buildClassWithStaticInitializer("StaticInit");
        BytecodeMapper mapper = new BytecodeMapper();
        KekropClass<?> model = mapper.read(originalBytes);

        // Act: re-emit through the relocation overload with an empty remap (the same-name copy
        // path).
        byte[] emitted =
                mapper.write(
                        model,
                        WriteOptions.ofOriginalBytes(originalBytes)
                                .withOpaqueSourceRemap(Map.of())
                                .withExternalCallResolver(ExternalCallResolver.FAIL_FAST));

        // Assert: valid bytes whose <clinit> is exactly ACC_STATIC, with a byte-identical body.
        BytecodeAssertions.assertValid(emitted);
        MethodInfo emittedInitializer = parseMethods(emitted).get("<clinit>()V");
        assertThat(emittedInitializer)
                .as("the static initializer is present in the output")
                .isNotNull();
        assertThat(emittedInitializer.access()).isEqualTo(ClassFile.ACC_STATIC);
        assertThat(emittedInitializer.code())
                .as(
                        "the static initializer's body is a byte-identical copy of the original's Code attribute")
                .isEqualTo(parseMethods(originalBytes).get("<clinit>()V").code());

        // Assert (behavior): reading the static field triggers class initialization — TOTAL is 42.
        Class<?> loaded = new BytesClassLoader().define(binaryName("StaticInit"), emitted);
        assertThat(loaded.getDeclaredField("TOTAL").get(null)).isEqualTo(42);
    }

    @Test
    @DisplayName(
            "An unchanged opaque method round-trips its exact access_flags and body through the copier")
    void unchangedOpaqueMethodRoundTripsItsExactAccessFlags() {
        // Arrange: a method carrying BOTH modelled bits (PROTECTED/FINAL/SYNCHRONIZED — restated by
        // the model
        // on write) and unmodelled ones (SYNTHETIC/BRIDGE — dropped on read, OR-ed back from the
        // source). The
        // pair pins the identity "modelled mask ∪ UNMODELLED_SOURCE_FLAGS = every method_info flag"
        // (JVMS §4.6)
        // over the same-name copy path: dropping a flag from either side of the union changes
        // access() here.
        // ACC_SYNCHRONIZED additionally pins the location-overloaded bit 0x0020 (ACC_SUPER at class
        // level,
        // BYTECODE-MODIFIERS-2) through the copier.
        byte[] originalBytes = buildClassWithFlagRichMethod("FlagRich");
        BytecodeMapper mapper = new BytecodeMapper();
        KekropClass<?> model = mapper.read(originalBytes);

        // Act: read → write with an empty remap — the same-name copy, which must be a pure
        // round-trip.
        byte[] emitted =
                mapper.write(
                        model,
                        WriteOptions.ofOriginalBytes(originalBytes)
                                .withOpaqueSourceRemap(Map.of())
                                .withExternalCallResolver(ExternalCallResolver.FAIL_FAST));

        // Assert: the exact bitset survives (isEqualTo, not contains — a dropped flag cannot hide
        // behind an OR).
        MethodInfo sourceMethod = parseMethods(originalBytes).get("hidden(I)I");
        MethodInfo emittedMethod = parseMethods(emitted).get("hidden(I)I");
        assertThat(emittedMethod).as("the opaque method is present in the output").isNotNull();
        assertThat(emittedMethod.access())
                .as("an unchanged opaque method's access_flags round-trip exactly")
                .isEqualTo(sourceMethod.access());
        assertThat(emittedMethod.access())
                .as("both the modelled bits and the unmodelled source flags are present")
                .isEqualTo(
                        ClassFile.ACC_PROTECTED
                                | ClassFile.ACC_FINAL
                                | ClassFile.ACC_SYNCHRONIZED
                                | ClassFile.ACC_SYNTHETIC
                                | ClassFile.ACC_BRIDGE);
        assertThat(emittedMethod.code())
                .as("the untouched body is a byte-identical copy of the original's Code attribute")
                .isEqualTo(sourceMethod.code());
    }

    // BYTECODE-RELOCATION-5
    @Test
    @DisplayName("A model that flips ACC_STATIC over a copied body is rejected fail-fast")
    void modelDisagreeingOnStaticOverACopiedBodyIsRejected() {
        // Arrange: the source is `public static int m(int x)`; the model declares the same method
        // (same-name
        // copy, empty remap) as an INSTANCE method. ACC_STATIC decides whether slot 0 is `this`, so
        // honouring
        // the model would shift every local against the verbatim max_locals/StackMapTable →
        // VerifyError. The
        // model asked for something the copy channel cannot deliver, so it must be told, not
        // overridden.
        byte[] originalBytes = buildClassWithStaticIntMethod("StaticFlip", "m");
        BytecodeMapper mapper = new BytecodeMapper();

        KekropPlainMethod instanceMethod =
                new KekropPlainMethodBuilder("m", returnType(intType()))
                        .withOwnClass(owner("StaticFlip"))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(new KekropMethodParameterBuilder("x", intType()).build())
                        .withStatement(new UnparsedStatementBuilder().build())
                        .build();
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName("StaticFlip"))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(instanceMethod)
                        .build();

        // Act + Assert: the write fails fast, naming the class, the member and the direction of the
        // clash.
        assertThatThrownBy(() ->
                        mapper.write(
                                model,
                                WriteOptions.ofOriginalBytes(originalBytes)
                                        .withOpaqueSourceRemap(Map.of())
                                        .withExternalCallResolver(ExternalCallResolver.FAIL_FAST)))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining(binaryName("StaticFlip") + ".m(I)I")
                .hasMessageContaining("ACC_STATIC: the model clears it, the source body sets it");
    }

    // BYTECODE-RELOCATION-8
    @Test
    @DisplayName(
            "On the relocation path the guard names the MODEL's member, not the source it copies from")
    void relocatedModelDisagreeingOnStaticIsRejectedNamingTheTargetMember() {
        // Arrange: the delegation path this slice exists for — `m$original` ← `m` — with the model
        // declaring the helper as an INSTANCE method over a static source's body. The culprit is
        // always the
        // MODEL's header, so the diagnostic must name `m$original`: a handler author told to look
        // at `m` would
        // find the generated wrapper, which is not opaque and has nothing to do with the failure.
        byte[] originalBytes = buildClassWithStaticIntMethod("RelocatedFlip", "m");
        BytecodeMapper mapper = new BytecodeMapper();

        KekropPlainMethod helper =
                new KekropPlainMethodBuilder("m$original", returnType(intType()))
                        .withOwnClass(owner("RelocatedFlip"))
                        .withAccessLevel(AccessLevel.PRIVATE)
                        .withParameter(new KekropMethodParameterBuilder("x", intType()).build())
                        .withStatement(new UnparsedStatementBuilder().build())
                        .build();
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName("RelocatedFlip"))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(helper)
                        .build();

        // Act + Assert: the message names the target member and, since the two names differ, says
        // where the
        // body came from — the source member is informative here, but only as provenance.
        assertThatThrownBy(() ->
                        mapper.write(
                                model,
                                WriteOptions.ofOriginalBytes(originalBytes)
                                        .withOpaqueSourceRemap(Map.of("m$original(I)I", "m(I)I"))
                                        .withExternalCallResolver(ExternalCallResolver.FAIL_FAST)))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining(binaryName("RelocatedFlip") + ".m$original(I)I")
                .hasMessageContaining("copied from 'm(I)I'")
                .hasMessageContaining("ACC_STATIC: the model clears it, the source body sets it");
    }

    // BYTECODE-RELOCATION-7
    @Test
    @DisplayName(
            "An opaque <clinit> whose source lacks ACC_STATIC still round-trips — the guard is not run")
    void opaqueStaticInitializerWithoutAccStaticIsNotRejected() throws Exception {
        // Arrange: a major-50 (Java 6) class whose <clinit> carries NO ACC_STATIC. JVMS §4.6 only
        // requires the
        // flag from major 51.0, so this is a legal class file, and ClassModelVisitor's method read
        // routes solely
        // on ABSTRACT/NATIVE — so it reads back as an ordinary opaque static initializer.
        // ClassEmitter then
        // pins the target to ACC_STATIC by JVM rule (JVMS §2.9.2), IGNORING the model, which is
        // exactly why the
        // guard must not run here: the pinned value is not a model claim, so there is nothing to
        // contradict.
        // Without the exemption this class — which emitted fine before the guard existed — would
        // now throw.
        byte[] originalBytes = buildLegacyClassWithNonStaticStaticInitializer("LegacyStaticInit");
        BytecodeMapper mapper = new BytecodeMapper();
        KekropClass<?> model = mapper.read(originalBytes);

        // Act: the same-name copy path. The guard firing here would be a false positive.
        byte[] emitted =
                mapper.write(
                        model,
                        WriteOptions.ofOriginalBytes(originalBytes)
                                .withOpaqueSourceRemap(Map.of())
                                .withExternalCallResolver(ExternalCallResolver.FAIL_FAST));

        // Assert: valid bytes whose <clinit> is pinned to ACC_STATIC, with a byte-identical body.
        BytecodeAssertions.assertValid(emitted);
        MethodInfo emittedInitializer = parseMethods(emitted).get("<clinit>()V");
        assertThat(emittedInitializer).as("the static initializer survives the copy").isNotNull();
        assertThat(emittedInitializer.access())
                .as("the emitted <clinit> is pinned to ACC_STATIC regardless of the source's flag")
                .isEqualTo(ClassFile.ACC_STATIC);
        assertThat(emittedInitializer.code())
                .as(
                        "the static initializer's body is a byte-identical copy of the original's Code attribute")
                .isEqualTo(parseMethods(originalBytes).get("<clinit>()V").code());

        // Assert (behavior): the class loads and its initializer still runs — TOTAL is 42.
        Class<?> loaded = new BytesClassLoader().define(binaryName("LegacyStaticInit"), emitted);
        assertThat(loaded.getDeclaredField("TOTAL").get(null)).isEqualTo(42);
    }

    // BYTECODE-RELOCATION-5
    @Test
    @DisplayName("A model that declares NATIVE over a copied body is rejected fail-fast")
    void modelDisagreeingOnNativeOverACopiedBodyIsRejected() {
        // Arrange: the source is `public static int m(int x)` with a real body; the model declares
        // that same
        // method (same-name copy, empty remap) NATIVE. This is THE case the guard earns its keep on
        // in
        // production: unlike ABSTRACT — which KekropPlainMethodBuilder screens by rejecting a body
        // — NATIVE has
        // no model-side check, so a NATIVE method with an opaque body builds happily and reaches
        // the copier
        // through the ordinary write path (ClassEmitter.emitMethods tests isOpaque before
        // isBodyless). A
        // native method must carry NO Code attribute (JVMS §4.7.3), yet a verbatim copy is exactly
        // a Code
        // attribute — so honouring the model would emit a class file the JVM rejects.
        byte[] originalBytes = buildClassWithStaticIntMethod("NativeFlip", "m");
        BytecodeMapper mapper = new BytecodeMapper();

        KekropPlainMethod nativeMethod =
                new KekropPlainMethodBuilder("m", returnType(intType()))
                        .withOwnClass(owner("NativeFlip"))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withModifier(KekropModifier.NATIVE)
                        .withParameter(new KekropMethodParameterBuilder("x", intType()).build())
                        .withStatement(new UnparsedStatementBuilder().build())
                        .build();
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName("NativeFlip"))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(nativeMethod)
                        .build();

        // Act + Assert: the write fails fast. ACC_STATIC agrees on both sides, so ACC_NATIVE is the
        // sole
        // reported clash — which also pins that the mask does not over-report an agreeing flag.
        assertThatThrownBy(() ->
                        mapper.write(
                                model,
                                WriteOptions.ofOriginalBytes(originalBytes)
                                        .withOpaqueSourceRemap(Map.of())
                                        .withExternalCallResolver(ExternalCallResolver.FAIL_FAST)))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining(binaryName("NativeFlip") + ".m(I)I")
                .hasMessageContaining("ACC_NATIVE: the model sets it, the source body clears it")
                .hasMessageNotContaining("ACC_STATIC:");
    }

    // BYTECODE-RELOCATION-5
    @Test
    @DisplayName(
            "A target header that declares ACC_ABSTRACT over a copied body is rejected fail-fast")
    void targetHeaderDisagreeingOnAbstractOverACopiedBodyIsRejected() {
        // Arrange: driven at the copier directly, because the model layer cannot express this state
        // at all —
        // KekropPlainMethodBuilder rejects an ABSTRACT method with a body ("Abstract method %s
        // cannot have a
        // body"), and an opaque body IS a (one-UnparsedStatement) body. So for ACC_ABSTRACT this
        // guard is
        // defense-in-depth behind that model check, and the flag's branch is pinned where it can be
        // reached:
        // at the copier's own contract. ACC_NATIVE, by contrast, has no such model-side check and
        // reaches this
        // guard through the ordinary write path (ClassEmitter.emitMethods tests isOpaque before
        // isBodyless).
        byte[] originalBytes = buildClassWithStaticIntMethod("AbstractFlip", "m");
        ClassModel original = ClassFile.of().parse(originalBytes);

        // A target header claiming the copied body is abstract: JVMS §4.7.3 forbids a Code
        // attribute there,
        // yet a verbatim copy is exactly a Code attribute.
        Map<String, OpaqueMethodTarget> opaqueSources =
                Map.of(
                        "m(I)I",
                        new OpaqueMethodTarget(
                                "m",
                                ClassFile.ACC_PUBLIC
                                        | ClassFile.ACC_STATIC
                                        | ClassFile.ACC_ABSTRACT));

        // Act + Assert: the copy fails fast rather than emitting an unloadable class file.
        assertThatThrownBy(() ->
                        ClassFile.of()
                                .build(
                                        original.thisClass(),
                                        ConstantPoolBuilder.of(original),
                                        classBuilder ->
                                                new OpaqueBodyCopier()
                                                        .copy(
                                                                original,
                                                                classBuilder,
                                                                opaqueSources)))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining(binaryName("AbstractFlip") + ".m(I)I")
                .hasMessageContaining("ACC_ABSTRACT: the model sets it, the source body clears it");
    }

    // BYTECODE-OPACITY-5, BYTECODE-RELOCATION-1
    @Test
    @DisplayName(
            "A branching body keeps its StackMapTable and debug attributes: passed through and relocated, its Code is byte-identical")
    void branchingBodyWithStackMapTableAndDebugAttributesIsByteIdenticalPassedThroughAndRelocated()
            throws Exception {
        // Arrange: `static int abs(int x) { if (x < 0) return -x; return x; }` compiled with
        // frames, line numbers
        // and a local-variable table — the Code attribute then carries a StackMapTable, a
        // LineNumberTable and a
        // LocalVariableTable, none of which a pass-through may touch.
        byte[] originalBytes = buildClassWithBranchingMethod("Branching");
        assertThat(codeAttributeNames(originalBytes, "abs"))
                .as(
                        "the fixture's Code attribute really carries a StackMapTable and debug attributes")
                .contains("StackMapTable", "LineNumberTable", "LocalVariableTable");
        BytecodeMapper mapper = new BytecodeMapper();
        KekropClass<?> readModel = mapper.read(originalBytes);

        // Act (pass-through): read and write back under the same name.
        byte[] passedThrough = mapper.write(readModel, WriteOptions.ofOriginalBytes(originalBytes));

        // Act (relocation): the same body under a helper name, with a modelled private header.
        KekropPlainMethod helper =
                new KekropPlainMethodBuilder("abs$original", returnType(intType()))
                        .withOwnClass(owner("Branching"))
                        .withAccessLevel(AccessLevel.PRIVATE)
                        .withModifier(KekropModifier.STATIC)
                        .withParameter(new KekropMethodParameterBuilder("x", intType()).build())
                        .withStatement(new UnparsedStatementBuilder().build())
                        .build();
        KekropPlainClass relocatedModel =
                new KekropPlainClassBuilder()
                        .withQName(binaryName("Branching"))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(helper)
                        .build();
        byte[] relocated =
                mapper.write(
                        relocatedModel,
                        WriteOptions.ofOriginalBytes(originalBytes)
                                .withOpaqueSourceRemap(Map.of("abs$original(I)I", "abs(I)I")));

        // Assert: both outputs are valid, and the Code attribute — frames and debug attributes
        // included — is the
        // original's, byte for byte, in both.
        BytecodeAssertions.assertValid(passedThrough);
        BytecodeAssertions.assertValid(relocated);
        byte[] sourceCode = parseMethods(originalBytes).get("abs(I)I").code();
        assertThat(parseMethods(passedThrough).get("abs(I)I").code())
                .as("the passed-through Code attribute is byte-identical to the original's")
                .isEqualTo(sourceCode);
        assertThat(parseMethods(relocated).get("abs$original(I)I").code())
                .as("the relocated Code attribute is byte-identical to the original's")
                .isEqualTo(sourceCode);

        // Assert (behavior): the relocated, now-private body still computes |x|.
        Class<?> loaded = new BytesClassLoader().define(binaryName("Branching"), relocated);
        Method movedMethod = loaded.getDeclaredMethod("abs$original", int.class);
        movedMethod.setAccessible(true);
        assertThat(movedMethod.invoke(null, -7)).isEqualTo(7);
        assertThat(movedMethod.invoke(null, 7)).isEqualTo(7);
    }

    // --- Fixtures --------------------------------------------------------------------------------

    /**
     * A minimal PUBLIC class with {@code public static int abs(int x)}: a branch, hence a {@code StackMapTable},
     * plus a {@code LineNumberTable} and a {@code LocalVariableTable} inside its {@code Code} attribute.
     */
    private static byte[] buildClassWithBranchingMethod(String simpleName) {
        return build(
                simpleName,
                clb ->
                        clb.withMethodBody(
                                "abs",
                                MethodTypeDesc.of(ConstantDescs.CD_int, ConstantDescs.CD_int),
                                ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                                cob -> {
                                    Label start = cob.newLabel();
                                    Label negative = cob.newLabel();
                                    Label end = cob.newLabel();
                                    cob.labelBinding(start)
                                            .lineNumber(10)
                                            .iload(0)
                                            .ifge(negative)
                                            .iload(0)
                                            .ineg()
                                            .ireturn()
                                            .labelBinding(negative)
                                            .lineNumber(11)
                                            .iload(0)
                                            .ireturn()
                                            .labelBinding(end)
                                            .localVariable(
                                                    0, "x", ConstantDescs.CD_int, start, end);
                                }));
    }

    /** The names of the attributes nested in the {@code Code} attribute of the method called {@code methodName}. */
    private static List<String> codeAttributeNames(byte[] classFile, String methodName) {
        return ClassFile.of().parse(classFile).methods().stream()
                .filter(method -> method.methodName().equalsString(methodName))
                .flatMap(method -> method.code().orElseThrow().attributes().stream())
                .map(attribute -> attribute.attributeName().stringValue())
                .toList();
    }

    /** A minimal PUBLIC class with a {@code public static int <name>(int x)} returning {@code x + 100}. */
    private static byte[] buildClassWithStaticIntMethod(String simpleName, String methodName) {
        return build(
                simpleName,
                clb ->
                        clb.withMethodBody(
                                methodName,
                                MethodTypeDesc.of(ConstantDescs.CD_int, ConstantDescs.CD_int),
                                ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                                cob -> cob.iload(0).bipush(100).iadd().ireturn()));
    }

    /**
     * A minimal PUBLIC class with a {@code public static int sum(int... xs)} returning
     * {@code xs.length + 100}, carrying the two method-level flags the model has no home for:
     * {@code ACC_VARARGS} and the {@code Deprecated} attribute.
     */
    private static byte[] buildClassWithVarargsMethod(String simpleName) {
        return build(
                simpleName,
                clb ->
                        clb.withMethod(
                                "sum",
                                MethodTypeDesc.of(
                                        ConstantDescs.CD_int, ConstantDescs.CD_int.arrayType()),
                                ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC | ClassFile.ACC_VARARGS,
                                mb -> {
                                    mb.with(DeprecatedAttribute.of());
                                    mb.withCode(cob ->
                                            cob.aload(0)
                                                    .arraylength()
                                                    .bipush(100)
                                                    .iadd()
                                                    .ireturn());
                                }));
    }

    /**
     * A minimal PUBLIC class with an {@code int hidden(int x)} returning {@code x + 100}, carrying both
     * modelled method flags ({@code ACC_PROTECTED}, {@code ACC_FINAL}, {@code ACC_SYNCHRONIZED}) and
     * unmodelled ones ({@code ACC_SYNTHETIC}, {@code ACC_BRIDGE}) at once. Neither the descriptor nor the body
     * matters for {@code ACC_BRIDGE} — only the header bit is under test.
     */
    private static byte[] buildClassWithFlagRichMethod(String simpleName) {
        return build(
                simpleName,
                clb ->
                        clb.withMethodBody(
                                "hidden",
                                MethodTypeDesc.of(ConstantDescs.CD_int, ConstantDescs.CD_int),
                                ClassFile.ACC_PROTECTED
                                        | ClassFile.ACC_FINAL
                                        | ClassFile.ACC_SYNCHRONIZED
                                        | ClassFile.ACC_SYNTHETIC
                                        | ClassFile.ACC_BRIDGE,
                                cob -> cob.iload(1).bipush(100).iadd().ireturn()));
    }

    /** A minimal PUBLIC class with a {@code public <init>()} whose body is a bare {@code super()}. */
    private static byte[] buildClassWithConstructor(String simpleName) {
        return build(
                simpleName,
                clb ->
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
                                                .return_()));
    }

    /** A minimal PUBLIC class with {@code public static int TOTAL} initialized to 42 by its {@code <clinit>}. */
    private static byte[] buildClassWithStaticInitializer(String simpleName) {
        ClassDesc self = ClassDesc.ofInternalName(internalName(simpleName));
        return build(
                simpleName,
                clb -> {
                    clb.withField(
                            "TOTAL",
                            ConstantDescs.CD_int,
                            ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC);
                    clb.withMethodBody(
                            "<clinit>",
                            ConstantDescs.MTD_void,
                            ClassFile.ACC_STATIC,
                            cob ->
                                    cob.bipush(42)
                                            .putstatic(self, "TOTAL", ConstantDescs.CD_int)
                                            .return_());
                });
    }

    /**
     * A major-50 (Java 6) PUBLIC class with {@code public static int TOTAL} initialized to 42 by a
     * {@code <clinit>} that carries <strong>no</strong> {@code ACC_STATIC}. JVMS §4.6 requires that flag on
     * {@code <clinit>} only from major 51.0, so at major 50 this is a legal class file and the JVM still runs
     * the method as the class initializer — hence pinning {@code ACC_STATIC} on it is safe, and rejecting it
     * would not be. The body is branch-free, so no {@code StackMapTable} is copied into the V25 output.
     */
    private static byte[] buildLegacyClassWithNonStaticStaticInitializer(String simpleName) {
        ClassDesc self = ClassDesc.ofInternalName(internalName(simpleName));
        return ClassFile.of()
                .build(
                        self,
                        clb -> {
                            clb.withVersion(ClassFile.JAVA_6_VERSION, 0);
                            clb.withFlags(ClassFile.ACC_PUBLIC);
                            clb.withSuperclass(ConstantDescs.CD_Object);
                            clb.withField(
                                    "TOTAL",
                                    ConstantDescs.CD_int,
                                    ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC);
                            clb.withMethodBody(
                                    "<clinit>",
                                    ConstantDescs.MTD_void,
                                    0,
                                    cob ->
                                            cob.bipush(42)
                                                    .putstatic(self, "TOTAL", ConstantDescs.CD_int)
                                                    .return_());
                        });
    }

    /** Builds a PUBLIC class extending {@code java.lang.Object}; frames and maxs are computed. */
    private static byte[] build(String simpleName, Consumer<ClassBuilder> members) {
        return ClassFile.of()
                .build(
                        ClassDesc.ofInternalName(internalName(simpleName)),
                        clb -> {
                            clb.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            clb.withFlags(ClassFile.ACC_PUBLIC);
                            clb.withSuperclass(ConstantDescs.CD_Object);
                            members.accept(clb);
                        });
    }

    private static String internalName(String simpleName) {
        return INTERNAL_PREFIX + simpleName;
    }

    private static String binaryName(String simpleName) {
        return BINARY_PREFIX + simpleName;
    }

    /** A bare plain class with the fixture's qualified name, used only as a member's {@code ownClass}. */
    private static KekropClass<?> owner(String simpleName) {
        return new KekropPlainClassBuilder().withQName(binaryName(simpleName)).build();
    }

    private static KekropType intType() {
        return new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
    }

    private static KekropType arrayOf(KekropType componentType) {
        return new KekropArrayTypeBuilder().withType(componentType).build();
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

    // --- Class-file probe ------------------------------------------------------------------------

    /**
     * One {@code method_info} as it literally sits in a class file: its raw {@code access_flags}, the raw
     * bytes of its {@code Code} attribute (the whole {@code attribute_info}, {@code null} when body-less),
     * and the names of its attributes.
     */
    private record MethodInfo(int access, byte[] code, Set<String> attributeNames) {}

    /**
     * Parses {@code classFile} down to its {@code method_info} table, keyed by {@code name + descriptor}.
     * <p>
     * No class-file library is used here: the writer is the component under test, and a library normalizes
     * exactly what this probe must observe unmediated — the raw {@code access_flags} and the untouched
     * {@code Code} attribute bytes that pin the BYTECODE-OPACITY-5 "the body is passed through unchanged" invariant. The walk is the JVMS §4 layout, no more: the constant pool is
     * skipped by tag width (only {@code CONSTANT_Utf8} is retained, to resolve names), then the header,
     * fields and finally the methods.
     */
    private static Map<String, MethodInfo> parseMethods(byte[] classFile) {
        ByteBuffer in =
                ByteBuffer.wrap(classFile); // Class files are big-endian, as is a fresh ByteBuffer.
        in.position(8); // magic (u4) + minor_version (u2) + major_version (u2)
        String[] utf8 = readUtf8Constants(in);
        in.position(in.position() + 6); // access_flags (u2) + this_class (u2) + super_class (u2)
        skip(in, (in.getShort() & 0xFFFF) * 2); // interfaces_count (u2) + interfaces[]
        int fieldCount = in.getShort() & 0xFFFF;
        for (int i = 0; i < fieldCount; i++) {
            skip(in, 6); // access_flags + name_index + descriptor_index
            skipAttributes(in);
        }
        Map<String, MethodInfo> methods = new LinkedHashMap<>();
        int methodCount = in.getShort() & 0xFFFF;
        for (int i = 0; i < methodCount; i++) {
            int access = in.getShort() & 0xFFFF;
            String name = utf8[in.getShort() & 0xFFFF];
            String descriptor = utf8[in.getShort() & 0xFFFF];
            byte[] code = null;
            Set<String> attributeNames = new LinkedHashSet<>();
            int attributeCount = in.getShort() & 0xFFFF;
            for (int a = 0; a < attributeCount; a++) {
                int start = in.position();
                String attributeName = utf8[in.getShort() & 0xFFFF];
                skip(in, in.getInt()); // attribute_length (u4) + info[]
                attributeNames.add(attributeName);
                if ("Code".equals(attributeName)) {
                    code = Arrays.copyOfRange(classFile, start, in.position());
                }
            }
            methods.put(name + descriptor, new MethodInfo(access, code, attributeNames));
        }
        return methods;
    }

    /**
     * Walks the {@code constant_pool}, returning an index → value table holding the {@code CONSTANT_Utf8}
     * entries (the only ones a name lookup needs); every other tag is skipped by its fixed width. A
     * {@code Long}/{@code Double} entry occupies two pool slots (JVMS §4.4.5), hence the extra increment.
     */
    private static String[] readUtf8Constants(ByteBuffer in) {
        int poolCount = in.getShort() & 0xFFFF;
        String[] utf8 = new String[poolCount];
        for (int i = 1; i < poolCount; i++) {
            int tag = in.get() & 0xFF;
            switch (tag) {
                case 1 -> { // CONSTANT_Utf8: u2 length + that many bytes
                    byte[] value = new byte[in.getShort() & 0xFFFF];
                    in.get(value);
                    utf8[i] = new String(value, StandardCharsets.UTF_8);
                }
                case 5, 6 -> { // CONSTANT_Long / CONSTANT_Double: u8, and they take two pool slots
                    skip(in, 8);
                    i++;
                }
                case 7, 8, 16, 19, 20 ->
                        skip(in, 2); // Class / String / MethodType / Module / Package
                case 15 ->
                        skip(
                                in,
                                3); // CONSTANT_MethodHandle: u1 reference_kind + u2 reference_index
                default -> skip(in, 4); // Integer, Float, *ref, NameAndType, Dynamic, InvokeDynamic
            }
        }
        return utf8;
    }

    /** Skips the {@code attributes_count}-prefixed attribute table at the buffer's position. */
    private static void skipAttributes(ByteBuffer in) {
        int attributeCount = in.getShort() & 0xFFFF;
        for (int i = 0; i < attributeCount; i++) {
            skip(in, 2); // attribute_name_index
            skip(in, in.getInt()); // attribute_length (u4) + info[]
        }
    }

    private static void skip(ByteBuffer in, int bytes) {
        in.position(in.position() + bytes);
    }
}
