package org.kekrop.bytecode.modifier;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.classfile.ClassFile;
import java.util.EnumMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.KekropModifierList;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;

/**
 * Specification for {@link ModifierMapper}: {@code AccessLevel} + {@code KekropModifier} ↔ JVM
 * {@code access} bitset, both directions (see BYTECODE-MODIFIERS-1/BYTECODE-MODIFIERS-2). The JDK's
 * {@link ClassFile} flag constants are the oracle.
 * <p>
 * Per BYTECODE-MODIFIERS-2, {@link ModifierMapper#fromAccessFlags(int, AccessContext) fromAccessFlags} is
 * context-aware: the three bits the JVM overloads by location ({@code 0x0020}, {@code 0x0040},
 * {@code 0x0080}) decode according to the supplied {@link AccessContext}; every other modelled bit
 * decodes identically in all three contexts. {@link ModifierMapper#toAccessFlags toAccessFlags} is
 * context-free (the model carries only location-valid modifiers). Modifier order in a decoded list is
 * not contracted (BYTECODE-MODIFIERS-8), so assertions check set membership + {@code AccessLevel}, never sequence.
 */
class ModifierMapperTest {

    private static ReadOnlyKekropModifierList modifiers(AccessLevel level, KekropModifier... mods) {
        KekropModifierList list = KekropModifierList.of(level);
        for (KekropModifier modifier : mods) {
            list.add(modifier);
        }
        return list;
    }

    /** Visibility level ↔ access bit (BYTECODE-MODIFIERS-1); PACKAGE_PRIVATE has no bit. */
    private static Map<AccessLevel, Integer> visibilityFlags() {
        Map<AccessLevel, Integer> table = new EnumMap<>(AccessLevel.class);
        table.put(AccessLevel.PUBLIC, ClassFile.ACC_PUBLIC);
        table.put(AccessLevel.PRIVATE, ClassFile.ACC_PRIVATE);
        table.put(AccessLevel.PROTECTED, ClassFile.ACC_PROTECTED);
        table.put(AccessLevel.PACKAGE_PRIVATE, 0);
        return table;
    }

    /** Modifier ↔ access bit for every modelled, model→flag-unambiguous modifier (BYTECODE-MODIFIERS-1). */
    private static Map<KekropModifier, Integer> modifierFlags() {
        Map<KekropModifier, Integer> table = new EnumMap<>(KekropModifier.class);
        table.put(KekropModifier.STATIC, ClassFile.ACC_STATIC);
        table.put(KekropModifier.ABSTRACT, ClassFile.ACC_ABSTRACT);
        table.put(KekropModifier.FINAL, ClassFile.ACC_FINAL);
        table.put(KekropModifier.VOLATILE, ClassFile.ACC_VOLATILE);
        table.put(KekropModifier.TRANSIENT, ClassFile.ACC_TRANSIENT);
        table.put(KekropModifier.SYNCHRONIZED, ClassFile.ACC_SYNCHRONIZED);
        table.put(KekropModifier.NATIVE, ClassFile.ACC_NATIVE);
        table.put(KekropModifier.STRICTFP, ClassFile.ACC_STRICT);
        return table;
    }

    /** Modifiers whose access bit is not location-overloaded, so they decode the same in any context. */
    private static Map<KekropModifier, Integer> contextFreeModifierFlags() {
        Map<KekropModifier, Integer> table = new EnumMap<>(KekropModifier.class);
        table.put(KekropModifier.STATIC, ClassFile.ACC_STATIC);
        table.put(KekropModifier.ABSTRACT, ClassFile.ACC_ABSTRACT);
        table.put(KekropModifier.FINAL, ClassFile.ACC_FINAL);
        table.put(KekropModifier.NATIVE, ClassFile.ACC_NATIVE);
        table.put(KekropModifier.STRICTFP, ClassFile.ACC_STRICT);
        return table;
    }

    // --- toAccessFlags (context-free) ---

    // BYTECODE-MODIFIERS-1
    @Test
    void toAccessFlags_accessLevel_setsMatchingVisibilityFlag() {

        visibilityFlags()
                .forEach((level, expected) -> {
                    int access = ModifierMapper.toAccessFlags(modifiers(level));

                    assertThat(access).as("access bits for %s", level).isEqualTo(expected);
                });
    }

    // BYTECODE-MODIFIERS-1
    @Test
    void toAccessFlags_modifier_setsMatchingFlag() {

        modifierFlags()
                .forEach((modifier, expectedFlag) -> {
                    // Package-private contributes no visibility bit: the result is the modifier
                    // flag alone.
                    int access =
                            ModifierMapper.toAccessFlags(
                                    modifiers(AccessLevel.PACKAGE_PRIVATE, modifier));

                    assertThat(access).as("access bits for %s", modifier).isEqualTo(expectedFlag);
                });
    }

    @Test
    void toAccessFlags_sealed_setsNoFlag() {

        // SEALED is carried by the PermittedSubclasses attribute, not by an access bit
        // (BYTECODE-SEALING-1).
        int access =
                ModifierMapper.toAccessFlags(
                        modifiers(AccessLevel.PACKAGE_PRIVATE, KekropModifier.SEALED));

        assertThat(access).isZero();
    }

    @Test
    void toAccessFlags_nonSealed_setsNoFlag() {

        int access =
                ModifierMapper.toAccessFlags(
                        modifiers(AccessLevel.PACKAGE_PRIVATE, KekropModifier.NON_SEALED));

        assertThat(access).isZero();
    }

    @Test
    void toAccessFlags_combination_orsAllBitsTogether() {

        int access =
                ModifierMapper.toAccessFlags(
                        modifiers(AccessLevel.PUBLIC, KekropModifier.STATIC, KekropModifier.FINAL));

        assertThat(access)
                .isEqualTo(ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC | ClassFile.ACC_FINAL);
    }

    // --- fromAccessFlags: visibility (context-independent) ---

    // BYTECODE-MODIFIERS-1
    @Test
    void fromAccessFlags_visibilityBit_yieldsAccessLevelWithNoModifiers() {

        visibilityFlags()
                .forEach((expectedLevel, access) -> {
                    ReadOnlyKekropModifierList result =
                            ModifierMapper.fromAccessFlags(access, AccessContext.TYPE);

                    assertThat(result.getAccessLevel())
                            .as("level for bits 0x%04X", access)
                            .isEqualTo(expectedLevel);
                    assertThat(result).as("modifiers for bits 0x%04X", access).isEmpty();
                });
    }

    // --- fromAccessFlags: context-free modifier bits decode the same in every context ---

    // BYTECODE-MODIFIERS-1
    @Test
    void fromAccessFlags_contextFreeModifierBit_yieldsMatchingModifierInEveryContext() {

        for (AccessContext context : AccessContext.values()) {
            contextFreeModifierFlags()
                    .forEach((expected, access) -> {
                        ReadOnlyKekropModifierList result =
                                ModifierMapper.fromAccessFlags(access, context);

                        assertThat(result.getAccessLevel()).isEqualTo(AccessLevel.PACKAGE_PRIVATE);
                        assertThat(result)
                                .as("modifier for bits 0x%04X in %s", access, context)
                                .containsExactly(expected);
                    });
        }
    }

    // --- fromAccessFlags: the three location-overloaded bits, resolved by context
    // (BYTECODE-MODIFIERS-2) ---

    // BYTECODE-MODIFIERS-2
    @Test
    void fromAccessFlags_typeContext_dropsAllOverloadedBits() {

        // On a type, 0x0020 is ACC_SUPER (a JVM artifact set on virtually every class) and 0x0040 /
        // 0x0080 carry no type-level modifier — all three must be dropped, leaving no modifier.
        int access = ClassFile.ACC_SUPER | 0x0040 | 0x0080;

        ReadOnlyKekropModifierList result =
                ModifierMapper.fromAccessFlags(access, AccessContext.TYPE);

        assertThat(result.getAccessLevel()).isEqualTo(AccessLevel.PACKAGE_PRIVATE);
        assertThat(result).isEmpty();
    }

    // BYTECODE-MODIFIERS-2
    @Test
    void fromAccessFlags_fieldContext_decodesVolatileAndTransient() {

        ReadOnlyKekropModifierList volatileField =
                ModifierMapper.fromAccessFlags(ClassFile.ACC_VOLATILE, AccessContext.FIELD);
        ReadOnlyKekropModifierList transientField =
                ModifierMapper.fromAccessFlags(ClassFile.ACC_TRANSIENT, AccessContext.FIELD);

        assertThat(volatileField).containsExactly(KekropModifier.VOLATILE);
        assertThat(transientField).containsExactly(KekropModifier.TRANSIENT);
    }

    // BYTECODE-MODIFIERS-2
    @Test
    void fromAccessFlags_methodContext_decodesSynchronizedAndDropsBridgeAndVarargs() {

        ReadOnlyKekropModifierList synchronizedMethod =
                ModifierMapper.fromAccessFlags(ClassFile.ACC_SYNCHRONIZED, AccessContext.METHOD);
        ReadOnlyKekropModifierList bridgeMethod =
                ModifierMapper.fromAccessFlags(ClassFile.ACC_BRIDGE, AccessContext.METHOD);
        ReadOnlyKekropModifierList varargsMethod =
                ModifierMapper.fromAccessFlags(ClassFile.ACC_VARARGS, AccessContext.METHOD);

        assertThat(synchronizedMethod).containsExactly(KekropModifier.SYNCHRONIZED);
        assertThat(bridgeMethod).as("ACC_BRIDGE is unmodelled and dropped").isEmpty();
        assertThat(varargsMethod).as("ACC_VARARGS is unmodelled and dropped").isEmpty();
    }

    // --- fromAccessFlags: kind flags and unmodelled holes are dropped in every context ---

    // BYTECODE-MODIFIERS-3
    @Test
    void fromAccessFlags_kindFlags_areNotTurnedIntoModifiers() {

        // ACC_INTERFACE/ENUM/ANNOTATION encode the KekropClass subtype, not a modifier
        // (BYTECODE-MODIFIERS-1):
        // they must be ignored here. ACC_ABSTRACT is the only modelled bit and must survive alone.
        int access =
                ClassFile.ACC_INTERFACE
                        | ClassFile.ACC_ENUM
                        | ClassFile.ACC_ANNOTATION
                        | ClassFile.ACC_ABSTRACT;

        ReadOnlyKekropModifierList result =
                ModifierMapper.fromAccessFlags(access, AccessContext.TYPE);

        assertThat(result.getAccessLevel()).isEqualTo(AccessLevel.PACKAGE_PRIVATE);
        assertThat(result).containsExactly(KekropModifier.ABSTRACT);
    }

    // BYTECODE-MODIFIERS-3
    @Test
    void fromAccessFlags_unmodelledFlags_areDropped() {

        // SYNTHETIC/MANDATED have no model home and are dropped on read (BYTECODE-MODIFIERS-7). The
        // visibility and the one modelled modifier must come through untouched.
        int access =
                ClassFile.ACC_PUBLIC
                        | ClassFile.ACC_FINAL
                        | ClassFile.ACC_SYNTHETIC
                        | ClassFile.ACC_MANDATED;

        ReadOnlyKekropModifierList result =
                ModifierMapper.fromAccessFlags(access, AccessContext.TYPE);

        assertThat(result.getAccessLevel()).isEqualTo(AccessLevel.PUBLIC);
        assertThat(result).containsExactly(KekropModifier.FINAL);
    }

    // BYTECODE-MODIFIERS-3
    @Test
    void fromAccessFlags_flagsWithNoModelHome_areDroppedInEveryContext() {

        int noModelHome =
                ClassFile.ACC_SYNTHETIC
                        | ClassFile.ACC_MANDATED
                        | ClassFile.ACC_INTERFACE
                        | ClassFile.ACC_ENUM
                        | ClassFile.ACC_ANNOTATION
                        | ClassFile.ACC_MODULE;

        for (AccessContext context : AccessContext.values()) {
            ReadOnlyKekropModifierList result =
                    ModifierMapper.fromAccessFlags(ClassFile.ACC_PUBLIC | noModelHome, context);

            assertThat(result.getAccessLevel())
                    .as("access level in %s", context)
                    .isEqualTo(AccessLevel.PUBLIC);
            assertThat(result).as("modifiers in %s", context).isEmpty();
        }
    }

    // --- round trips (order is not contracted, BYTECODE-MODIFIERS-8 — assert membership + level
    // only) ---

    @Test
    void roundTrip_typeContext_modelToFlagsToModel_preservesAccessLevelAndModifiers() {

        ReadOnlyKekropModifierList original =
                modifiers(
                        AccessLevel.PROTECTED,
                        KekropModifier.STATIC,
                        KekropModifier.FINAL,
                        KekropModifier.ABSTRACT);

        ReadOnlyKekropModifierList result =
                ModifierMapper.fromAccessFlags(
                        ModifierMapper.toAccessFlags(original), AccessContext.TYPE);

        assertThat(result.getAccessLevel()).isEqualTo(AccessLevel.PROTECTED);
        assertThat(result)
                .containsExactlyInAnyOrder(
                        KekropModifier.STATIC, KekropModifier.FINAL, KekropModifier.ABSTRACT);
    }

    @Test
    void roundTrip_typeContext_flagsToModelToFlags_preservesBitset() {

        int original =
                ClassFile.ACC_PUBLIC
                        | ClassFile.ACC_STATIC
                        | ClassFile.ACC_FINAL
                        | ClassFile.ACC_ABSTRACT;

        int result =
                ModifierMapper.toAccessFlags(
                        ModifierMapper.fromAccessFlags(original, AccessContext.TYPE));

        assertThat(result).isEqualTo(original);
    }

    // BYTECODE-MODIFIERS-4
    @Test
    void roundTrip_fieldContext_volatileAndTransientSurviveBothWays() {

        ReadOnlyKekropModifierList original =
                modifiers(AccessLevel.PRIVATE, KekropModifier.VOLATILE, KekropModifier.TRANSIENT);

        ReadOnlyKekropModifierList result =
                ModifierMapper.fromAccessFlags(
                        ModifierMapper.toAccessFlags(original), AccessContext.FIELD);

        assertThat(result.getAccessLevel()).isEqualTo(AccessLevel.PRIVATE);
        assertThat(result)
                .containsExactlyInAnyOrder(KekropModifier.VOLATILE, KekropModifier.TRANSIENT);
    }

    // BYTECODE-MODIFIERS-4
    @Test
    void roundTrip_methodContext_synchronizedSurvivesBothWays() {

        ReadOnlyKekropModifierList original =
                modifiers(AccessLevel.PUBLIC, KekropModifier.SYNCHRONIZED);

        ReadOnlyKekropModifierList result =
                ModifierMapper.fromAccessFlags(
                        ModifierMapper.toAccessFlags(original), AccessContext.METHOD);

        assertThat(result.getAccessLevel()).isEqualTo(AccessLevel.PUBLIC);
        assertThat(result).containsExactly(KekropModifier.SYNCHRONIZED);
    }
}
