package org.kekrop.bytecode.modifier;

import java.lang.classfile.ClassFile;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.KekropModifierList;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;

/**
 * Pure, stateless, bidirectional converter between the model's modifier representation
 * ({@link ReadOnlyKekropModifierList} = {@code KekropModifier} elements + an {@code AccessLevel}) and
 * the JVM {@code access} flag bitset. Scenario-independent, so its contract is stable and may be
 * pinned (and tested) ahead of the stateful node mappers.
 * <p>
 * <strong>Scope.</strong> Handles only the visibility flags ({@code AccessLevel}) and the
 * {@code KekropModifier} enum. Entity-kind flags ({@code ACC_INTERFACE}, {@code ACC_ENUM},
 * {@code ACC_ANNOTATION}, {@code ACC_RECORD}, …) are owned by the class-level emitter/visitor, since
 * they encode the chosen {@code KekropClass} subtype, not a modifier. Flags with no model home
 * ({@code ACC_SYNTHETIC}, {@code ACC_BRIDGE}, {@code ACC_VARARGS}, …) are dropped on read — see
 * BYTECODE-MODIFIERS-7.
 * <p>
 * <strong>Not part of the published API</strong> — an internal building block of the translator.
 */
public final class ModifierMapper {

    private ModifierMapper() {
        // Pure utility: no instances.
    }

    /**
     * Combines a model modifier list (its {@code AccessLevel} plus each {@code KekropModifier}) into a
     * JVM {@code access} flag bitset.
     *
     * @param modifiers the model modifier list
     * @return the JVM {@code access} bitset
     */
    public static int toAccessFlags(@NotNull ReadOnlyKekropModifierList modifiers) {
        int access = visibilityFlag(modifiers.getAccessLevel());
        for (KekropModifier modifier : modifiers) {
            access |= modifierFlag(modifier);
        }
        return access;
    }

    /**
     * Extracts the model modifier list (access level + modifiers) from a JVM {@code access} bitset.
     * Inverse of {@link #toAccessFlags} for the flags the model represents.
     * <p>
     * The {@code context} resolves the three access bits that the JVM overloads by location
     * ({@code 0x0020}, {@code 0x0040}, {@code 0x0080}); see BYTECODE-MODIFIERS-2 and
     * {@link AccessContext}. For example {@code 0x0020} is {@code ACC_SUPER} on a
     * {@link AccessContext#TYPE} (dropped) but {@code ACC_SYNCHRONIZED} on a
     * {@link AccessContext#METHOD} ({@code SYNCHRONIZED}). Every other modelled bit decodes the same
     * regardless of {@code context}. Unmodelled holes ({@code ACC_SYNTHETIC}, {@code ACC_MANDATED},
     * {@code ACC_DEPRECATED}) and kind-only flags ({@code ACC_INTERFACE}, {@code ACC_ENUM},
     * {@code ACC_ANNOTATION}, {@code ACC_RECORD}, {@code ACC_MODULE}) are dropped in every context.
     *
     * @param access  the JVM {@code access} bitset
     * @param context the bytecode location being decoded, used to disambiguate the overloaded bits
     * @return the model modifier list
     */
    @NotNull
    public static ReadOnlyKekropModifierList fromAccessFlags(
            int access, @NotNull AccessContext context) {
        KekropModifierList modifiers = KekropModifierList.of(accessLevel(access));

        // Decode in KekropModifier declaration order for output determinism (BYTECODE-MODIFIERS-8:
        // order is not
        // contracted, but a stable order keeps the write direction reproducible).

        // Context-free bits: these decode identically in TYPE / FIELD / METHOD.
        if (isSet(access, ClassFile.ACC_STATIC)) {
            modifiers.add(KekropModifier.STATIC);
        }
        if (isSet(access, ClassFile.ACC_ABSTRACT)) {
            modifiers.add(KekropModifier.ABSTRACT);
        }
        if (isSet(access, ClassFile.ACC_FINAL)) {
            modifiers.add(KekropModifier.FINAL);
        }

        // Location-overloaded bits (BYTECODE-MODIFIERS-2): the same bit means different things by
        // context, so each is
        // honoured only where it denotes a real modifier and dropped
        // (ACC_SUPER/ACC_BRIDGE/ACC_VARARGS)
        // everywhere else.
        if (context == AccessContext.FIELD && isSet(access, ClassFile.ACC_VOLATILE)) {
            modifiers.add(KekropModifier.VOLATILE);
        }
        if (context == AccessContext.FIELD && isSet(access, ClassFile.ACC_TRANSIENT)) {
            modifiers.add(KekropModifier.TRANSIENT);
        }
        if (context == AccessContext.METHOD && isSet(access, ClassFile.ACC_SYNCHRONIZED)) {
            modifiers.add(KekropModifier.SYNCHRONIZED);
        }

        if (isSet(access, ClassFile.ACC_NATIVE)) {
            modifiers.add(KekropModifier.NATIVE);
        }
        if (isSet(access, ClassFile.ACC_STRICT)) {
            modifiers.add(KekropModifier.STRICTFP);
        }

        // SEALED / NON_SEALED have no access bit (carried by PermittedSubclasses,
        // BYTECODE-MODIFIERS-7); the kind flags
        // (INTERFACE/ENUM/ANNOTATION/RECORD/MODULE) and the unmodelled holes
        // (SYNTHETIC/BRIDGE/VARARGS/
        // MANDATED/DEPRECATED/SUPER) intentionally have no branch and are dropped on read.

        // Seal before publishing as a ReadOnly view so a caller cannot downcast back to
        // KekropModifierList and mutate it — the same hole seal() closes across the model.
        modifiers.seal();
        return modifiers;
    }

    /** The visibility access bit for a model access level ({@code PACKAGE_PRIVATE} has none). */
    private static int visibilityFlag(@NotNull AccessLevel level) {
        return switch (level) {
            case PUBLIC -> ClassFile.ACC_PUBLIC;
            case PRIVATE -> ClassFile.ACC_PRIVATE;
            case PROTECTED -> ClassFile.ACC_PROTECTED;
            // PACKAGE_PRIVATE has no visibility bit; it falls to the default.
            default -> 0;
        };
    }

    /** The access bit for a model modifier; {@code SEALED}/{@code NON_SEALED} contribute none (BYTECODE-MODIFIERS-1). */
    private static int modifierFlag(@NotNull KekropModifier modifier) {
        return switch (modifier) {
            case STATIC -> ClassFile.ACC_STATIC;
            case ABSTRACT -> ClassFile.ACC_ABSTRACT;
            case FINAL -> ClassFile.ACC_FINAL;
            case VOLATILE -> ClassFile.ACC_VOLATILE;
            case TRANSIENT -> ClassFile.ACC_TRANSIENT;
            case SYNCHRONIZED -> ClassFile.ACC_SYNCHRONIZED;
            case NATIVE -> ClassFile.ACC_NATIVE;
            case STRICTFP -> ClassFile.ACC_STRICT;
            // SEALED/NON_SEALED carry no access bit (BYTECODE-MODIFIERS-1); they fall to the
            // default.
            default -> 0;
        };
    }

    /** Resolves the access level from the mutually exclusive visibility bits (none → package-private). */
    @NotNull
    private static AccessLevel accessLevel(int access) {
        if (isSet(access, ClassFile.ACC_PUBLIC)) {
            return AccessLevel.PUBLIC;
        }
        if (isSet(access, ClassFile.ACC_PRIVATE)) {
            return AccessLevel.PRIVATE;
        }
        if (isSet(access, ClassFile.ACC_PROTECTED)) {
            return AccessLevel.PROTECTED;
        }
        return AccessLevel.PACKAGE_PRIVATE;
    }

    private static boolean isSet(int access, int flag) {
        return (access & flag) != 0;
    }
}
