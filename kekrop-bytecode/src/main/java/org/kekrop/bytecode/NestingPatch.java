package org.kekrop.bytecode;

import java.lang.classfile.attribute.InnerClassInfo;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The nesting facts of one already written class file that only the whole build knows
 * (BYTECODE-NESTING-5, BYTECODE-NESTING-6), applied by {@link BytecodeMapper#patchNesting}. All class names are
 * internal (slash-separated).
 *
 * @param nestHost                 the {@code NestHost} to set, or {@code null} to leave the class as it is
 * @param addedNestMembers         classes to list in {@code NestMembers} next to the listed ones
 * @param innerClasses             {@code InnerClasses} entries to hold; one replaces an entry of the same inner class
 * @param dropsEnclosingMethodPart whether {@code EnclosingMethod} keeps its class only
 */
public record NestingPatch(
        @Nullable String nestHost,
        @NotNull List<String> addedNestMembers,
        @NotNull List<InnerClassInfo> innerClasses,
        boolean dropsEnclosingMethodPart) {

    /** Takes immutable copies of the lists. */
    public NestingPatch {
        addedNestMembers =
                List.copyOf(Objects.requireNonNull(addedNestMembers, "addedNestMembers"));
        innerClasses = List.copyOf(Objects.requireNonNull(innerClasses, "innerClasses"));
    }
}
