package org.kekrop.bytecode;

import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * One concrete method or constructor of an interface, an enum or an annotation type, as reported by
 * {@link UnmodelledMemberProbe}: the member's name and the dotted fully qualified names of the annotations
 * on the member itself (BYTECODE-PROBES-9).
 *
 * @param name        the member's declared name; {@code <init>} for a constructor, never {@code <clinit>}
 * @param annotations the dotted fully qualified annotation type names on the member itself, runtime-visible
 *                    and runtime-invisible, in declaration order without duplicates; empty if none
 */
public record UnmodelledMember(@NotNull String name, @NotNull List<String> annotations) {

    /** Takes an immutable copy, so the record cannot be changed through the list it was built from. */
    public UnmodelledMember {
        annotations = List.copyOf(annotations);
    }
}
