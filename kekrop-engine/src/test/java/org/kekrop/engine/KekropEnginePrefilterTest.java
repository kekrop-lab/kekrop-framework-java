package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.engine.prefilter.PoisonTarget;

/**
 * The black-box oracle for the probe-first pre-filter in {@link KekropEngine#run(EngineInput)}:
 * the engine must build the full model only for classes that carry a handled annotation, deciding that
 * cheaply via {@code AnnotationProbe} instead of {@code BytecodeMapper.read}.
 * <p>
 * <b>The cheap-path PINNED ORACLE — a "poison class".</b> The headline test stages an <b>unhandled</b>
 * class with an invalid opcode in a method body while its header, constant pool, annotations and
 * {@code Code} framing stay intact. {@code AnnotationProbe} never decodes the instruction stream,
 * so it <b>survives</b> the poison and reports "no handled annotation" → the
 * engine skips the class without ever calling {@code read}. A <b>counter-assertion</b> proves the class
 * is genuinely poison: a direct {@code new BytecodeMapper().read(poisonBytes)} <b>throws</b>
 * {@link BytecodeException}. So a run that does <b>not</b> throw (and leaves the poison file byte-for-byte
 * unchanged) is positive proof the full model was never built for it — i.e. the pre-filter ran probe-first
 * and short-circuited before {@code read}. Without the pre-filter the engine would {@code read} every
 * class and this run would fail on the poison.
 * <p>
 * <b>Probe failure is fail-fast.</b> Further tests pin that a class with an unsupported major version, or
 * with a structurally corrupt method body (the probe parses each method with its body), makes the scan
 * itself throw, which the engine surfaces as a located {@link EngineException}
 * naming the offending file — the same fail-fast as today's {@code read}, moved to the scan stage.
 * <p>
 * The handler set is the default test-classpath registration (the nail handler owning {@code @NailMarked},
 * plus the loader test's {@code @Sample} handler); the poison class carries neither, so it is unhandled —
 * exactly the cheap-path case under test. These tests check that the
 * {@code AnnotationScanner} pre-filter is wired into {@code run} / {@code process}.
 *
 * @see PoisonTarget
 */
@DisplayName("KekropEngine.run pre-filters with AnnotationProbe before building the model")
class KekropEnginePrefilterTest {

    /** An invalid JVM opcode: only the full read, which decodes a method body, rejects it; the annotation probe never decodes instructions. */
    private static final int INVALID_OPCODE = 0xFF;

    /**
     * A class-file major version no supported release has, rejected by the Class-File API before any
     * attribute is read (so even the probe throws). {@code 99} is comfortably above
     * Java 21's major version (65) yet a concrete number — deliberately <b>not</b> the {@code 0xFFFF}
     * preview/experimental sentinel, which the parser accepts rather than rejects.
     */
    private static final int UNSUPPORTED_MAJOR_VERSION = 99;

    // --- The cheap-path PINNED ORACLE: a poison class the probe survives but read cannot
    // ------------

    // Pins ENGINE-PREFILTER-1.
    @Test
    @DisplayName(
            "an unhandled class with an invalid opcode in a method body is skipped: run does not throw and the file is unchanged")
    void poisonUnhandledClassIsSkippedWithoutReadingTheModel(@TempDir Path classesDir)
            throws IOException {
        // Arrange: stage a poison copy of an UNHANDLED class — one opcode of a method body is
        // invalid, but the
        // class structure (header / constant pool / annotations / Code framing) is intact, so the
        // probe, which
        // never decodes the instruction stream, survives it. Snapshot
        // the exact bytes on disk so we can prove the run never rewrote (or even read+failed on)
        // the file.
        byte[] poisonBytes = corruptFirstMethodBody(compiledBytesOf(PoisonTarget.class), false);
        Path poisonFile = stage(classesDir, PoisonTarget.class, poisonBytes);
        byte[] before = Files.readAllBytes(poisonFile);

        // Act: run the whole engine pass. With the probe-first pre-filter the poison is cheaply
        // skipped
        // (it carries no handled annotation), so mapper.read is NEVER called on it.
        new KekropEngine().run(new EngineInput(classesDir, getClass().getClassLoader()));

        // Assert (a): the run completed without throwing — the full model was never built for the
        // poison,
        // because read (which the counter-assertion proves fatal here) was short-circuited by the
        // probe.
        // Assert (b): the poison file is byte-for-byte unchanged — it was neither rewritten nor
        // touched.
        assertThat(Files.readAllBytes(poisonFile)).isEqualTo(before);
    }

    @Test
    @DisplayName("the poison class is genuinely fatal to BytecodeMapper.read (counter-assertion)")
    void poisonClassIsGenuinelyFatalToRead() throws IOException {
        // This is the counter-assertion to the cheap-path oracle: it proves the staged class is
        // REALLY
        // poison to the full read path. If read survived it, the surviving run above would be
        // vacuous.
        byte[] poisonBytes = corruptFirstMethodBody(compiledBytesOf(PoisonTarget.class), false);

        assertThatThrownBy(() -> new BytecodeMapper().read(poisonBytes))
                .isInstanceOf(BytecodeException.class);
    }

    // Pins ENGINE-PREFILTER-7.
    // Pins FRAMEWORK-MATCHING-5.
    @Test
    @DisplayName(
            "an unhandled class whose method body is structurally corrupt fails the scan with a located EngineException")
    void bodyCorruptUnhandledClassFailsTheScan(@TempDir Path classesDir) throws IOException {
        // Arrange: the Code attribute's inner code_length is bogus. The probe reads each method
        // with its body,
        // so the scan itself fails even though the class carries no handled annotation.
        byte[] poisonBytes = corruptFirstMethodBody(compiledBytesOf(PoisonTarget.class), true);
        Path classFile = stage(classesDir, PoisonTarget.class, poisonBytes);

        // Act + Assert: a hard, located build-time failure naming the class file.
        assertThatThrownBy(() ->
                        new KekropEngine()
                                .run(new EngineInput(classesDir, getClass().getClassLoader())))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(classFile.getFileName().toString());
    }

    // --- Probe failure surfaces as a located EngineException
    // ----------------------------------------

    // Pins ENGINE-PREFILTER-6.
    @Test
    @DisplayName("an unparseable class surfaces as a located EngineException from run")
    void unparseableClassSurfacesAsLocatedEngineException(@TempDir Path classesDir)
            throws IOException {
        // Arrange: corrupt the class-file major version to an unsupported value. The parser rejects
        // this
        // before reaching any Code attribute, so the probe throws — the scan itself fails.
        byte[] unparseable = withUnsupportedMajorVersion(compiledBytesOf(PoisonTarget.class));
        Path classFile = stage(classesDir, PoisonTarget.class, unparseable);

        // Act + Assert: the probe failure is wrapped as a hard, located build-time failure naming
        // the file.
        assertThatThrownBy(() ->
                        new KekropEngine()
                                .run(new EngineInput(classesDir, getClass().getClassLoader())))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(classFile.getFileName().toString());
    }

    // --- Fixture helpers
    // ----------------------------------------------------------------------------

    /**
     * Reads the already-compiled {@code .class} bytes of {@code type} from the test classpath (the
     * well-formed starting point the corruptors mutate). The engine module's tests have no bytecode writer on their classpath,
     * so fixtures are real compiled classes, never built byte-by-byte with a {@code ClassWriter}.
     */
    private static byte @NotNull [] compiledBytesOf(@NotNull Class<?> type) throws IOException {
        String resource = type.getName().replace('.', '/') + ".class";
        try (InputStream in =
                KekropEnginePrefilterTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            return in.readAllBytes();
        }
    }

    /**
     * Writes {@code bytes} into {@code classesDir} at {@code type}'s package-qualified path and returns
     * the file. The bytes are supplied (possibly corrupted), so this stages an arbitrary class image.
     */
    @NotNull
    private static Path stage(
            @NotNull Path classesDir, @NotNull Class<?> type, byte @NotNull [] bytes)
            throws IOException {
        Path target = classesDir.resolve(type.getName().replace('.', '/') + ".class");
        Files.createDirectories(target.getParent());
        Files.write(target, bytes);
        return target;
    }

    /**
     * Returns a copy of {@code original} with the class-file <b>major version</b> set to an unsupported
     * value, so the parser rejects it before reading any attribute — failing the
     * probe. The major version is a fixed u2 at bytes 6-7 of every class file (after the
     * 4-byte magic and the 2-byte minor version), so this corruption needs no constant-pool walk.
     */
    private static byte @NotNull [] withUnsupportedMajorVersion(byte @NotNull [] original) {
        byte[] bytes = original.clone();
        bytes[6] = (byte) ((UNSUPPORTED_MAJOR_VERSION >>> 8) & 0xFF);
        bytes[7] = (byte) (UNSUPPORTED_MAJOR_VERSION & 0xFF);
        return bytes;
    }

    /**
     * Builds the "poison" image: a copy of {@code original} whose first <b>regular</b> method (not
     * {@code <init>} / {@code <clinit>}) has either the first byte of its bytecode overwritten with an invalid
     * opcode, or (when {@code breakCodeLength}) its {@code code_length} overwritten with a bogus value, which
     * breaks the method's own parse and therefore the scan. The invalid-opcode asymmetry is exact:
     * <ul>
     *   <li>{@code AnnotationProbe} never decodes the instruction stream, so an invalid opcode is
     *       invisible and the probe survives;</li>
     *   <li>{@code BytecodeMapper.read} decodes a regular method's {@code Code} and chokes
     *       on the invalid opcode — read throws {@link BytecodeException}.</li>
     * </ul>
     * A regular method is required because the read side captures a constructor / static-initializer body
     * from the method header alone (never decoding its {@code Code}), so the read skips its
     * {@code Code} too — corrupting the constructor would survive <b>both</b> paths and be useless.
     * <p>
     * The construction is a deterministic, dependency-free walk of the JVMS class-file structure: parse
     * the constant pool (recording the {@code "Code"} UTF-8 index), skip the interfaces and fields, then
     * scan the methods for the first non-{@code <init>}/{@code <clinit>} method carrying a {@code Code}
     * attribute and flip its first code byte. It depends on no offsets specific to one compiler.
     *
     * @throws IllegalStateException if no corruptible regular method is found — a guard so a future fixture
     *                               change that removes {@link PoisonTarget#poison()} fails loudly here
     *                               rather than silently producing a non-poison image
     */
    private static byte @NotNull [] corruptFirstMethodBody(
            byte @NotNull [] original, boolean breakCodeLength) {
        byte[] bytes = original.clone();
        int cursor = 8; // magic(4) + minor(2) + major(2)
        int constantPoolCount = readU2(bytes, cursor);
        cursor += 2;

        int codeNameIndex = -1;
        for (int index = 1; index < constantPoolCount; index++) {
            int tag = bytes[cursor] & 0xFF;
            cursor++;
            switch (tag) {
                case 1:
                    { // CONSTANT_Utf8
                        int length = readU2(bytes, cursor);
                        cursor += 2;
                        if ("Code"
                                .equals(
                                        new String(
                                                bytes,
                                                cursor,
                                                length,
                                                java.nio.charset.StandardCharsets.UTF_8))) {
                            codeNameIndex = index;
                        }
                        cursor += length;
                        break;
                    }
                case 7: // Class
                case 8: // String
                case 16: // MethodType
                case 19: // Module
                case 20: // Package
                    cursor += 2;
                    break;
                case 15: // MethodHandle
                    cursor += 3;
                    break;
                case 3: // Integer
                case 4: // Float
                case 9: // Fieldref
                case 10: // Methodref
                case 11: // InterfaceMethodref
                case 12: // NameAndType
                case 17: // Dynamic
                case 18: // InvokeDynamic
                    cursor += 4;
                    break;
                case 5: // Long
                case 6: // Double
                    cursor += 8;
                    index++; // long/double occupy two constant-pool slots
                    break;
                default:
                    throw new IllegalStateException(
                            "unexpected constant-pool tag " + tag + " at index " + index);
            }
        }
        if (codeNameIndex == -1) {
            throw new IllegalStateException("the class declares no Code attribute to corrupt");
        }

        cursor += 6; // access_flags(2) + this_class(2) + super_class(2)
        int interfaceCount = readU2(bytes, cursor);
        cursor += 2 + interfaceCount * 2;

        // Fields: skip each field's fixed header plus its attributes.
        int fieldCount = readU2(bytes, cursor);
        cursor += 2;
        for (int field = 0; field < fieldCount; field++) {
            cursor += 6; // access_flags + name_index + descriptor_index
            cursor = skipAttributes(bytes, cursor);
        }

        // Methods: find the first regular method (not <init>/<clinit>) with a Code attribute and
        // corrupt it.
        int methodCount = readU2(bytes, cursor);
        cursor += 2;
        for (int method = 0; method < methodCount; method++) {
            int nameIndex = readU2(bytes, cursor + 2);
            String methodName = utf8At(bytes, nameIndex);
            cursor += 6; // access_flags + name_index + descriptor_index
            int attributeCount = readU2(bytes, cursor);
            cursor += 2;
            for (int attribute = 0; attribute < attributeCount; attribute++) {
                int attributeNameIndex = readU2(bytes, cursor);
                cursor += 2;
                long attributeLength = readU4(bytes, cursor);
                cursor += 4;
                if (attributeNameIndex == codeNameIndex
                        && !"<init>".equals(methodName)
                        && !"<clinit>".equals(methodName)) {
                    // Code attribute body: max_stack(2) + max_locals(2) + code_length(4) +
                    // code[...].
                    int codeStart = cursor + 8;
                    if (breakCodeLength) {
                        // Overwrite code_length (u4 at cursor+4) with a value far past the real
                        // bytes.
                        bytes[cursor + 4] = (byte) 0x7F;
                        bytes[cursor + 5] = (byte) 0xFF;
                        bytes[cursor + 6] = (byte) 0xFF;
                        bytes[cursor + 7] = (byte) 0xF0;
                    } else {
                        bytes[codeStart] = (byte) INVALID_OPCODE;
                    }
                    return bytes;
                }
                cursor += (int) attributeLength;
            }
        }
        throw new IllegalStateException(
                "no regular (non-constructor) method with a Code attribute was found to corrupt");
    }

    /** Advances {@code cursor} past an {@code attributes_count} block (each attribute = u2 name + u4 len + body). */
    private static int skipAttributes(byte @NotNull [] bytes, int cursor) {
        int attributeCount = readU2(bytes, cursor);
        cursor += 2;
        for (int attribute = 0; attribute < attributeCount; attribute++) {
            cursor += 2; // attribute_name_index
            long attributeLength = readU4(bytes, cursor);
            cursor += 4 + (int) attributeLength;
        }
        return cursor;
    }

    /** Reads the CONSTANT_Utf8 string at constant-pool {@code index} (used only for method names here). */
    @NotNull
    private static String utf8At(byte @NotNull [] bytes, int index) {
        int cursor = 10; // skip magic(4) + minor(2) + major(2) + constant_pool_count(2)
        for (int current = 1; current < index; current++) {
            int tag = bytes[cursor] & 0xFF;
            cursor++;
            switch (tag) {
                case 1:
                    cursor += 2 + readU2(bytes, cursor);
                    break;
                case 7:
                case 8:
                case 16:
                case 19:
                case 20:
                    cursor += 2;
                    break;
                case 15:
                    cursor += 3;
                    break;
                case 3:
                case 4:
                case 9:
                case 10:
                case 11:
                case 12:
                case 17:
                case 18:
                    cursor += 4;
                    break;
                case 5:
                case 6:
                    cursor += 8;
                    current++;
                    break;
                default:
                    throw new IllegalStateException("unexpected constant-pool tag " + tag);
            }
        }
        int length = readU2(bytes, cursor + 1);
        return new String(bytes, cursor + 3, length, java.nio.charset.StandardCharsets.UTF_8);
    }

    private static int readU2(byte @NotNull [] bytes, int offset) {
        return ((bytes[offset] & 0xFF) << 8) | (bytes[offset + 1] & 0xFF);
    }

    private static long readU4(byte @NotNull [] bytes, int offset) {
        return ((long) (bytes[offset] & 0xFF) << 24)
                | ((bytes[offset + 1] & 0xFF) << 16)
                | ((bytes[offset + 2] & 0xFF) << 8)
                | (bytes[offset + 3] & 0xFF);
    }
}
