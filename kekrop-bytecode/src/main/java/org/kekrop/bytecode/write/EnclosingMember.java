package org.kekrop.bytecode.write;

import org.jetbrains.annotations.NotNull;

/**
 * The member whose body is being lowered, as the body back-end needs to know it: a human-readable
 * <strong>description</strong> for diagnostics ({@code method 'callValue'}, {@code constructor '<init>'},
 * {@code static initializer '<clinit>'}), whether that member is <strong>static</strong>,
 * and whether it is a <strong>constructor</strong> — only a constructor body opens
 * the pre-super frame-block window ({@link MethodBodyEmitter#emit}), since only there does local slot 0 hold
 * an uninitialized {@code this} before the explicit invocation completes.
 * <p>
 * The three travel together deliberately. They are only ever meaningful together — the staticness decides
 * whether a {@code this}/{@code super} is legal, the constructor flag decides whether the pre-super window is
 * opened, the description names the member in the rejection message — and passing them as one value keeps
 * the {@link MethodBodyEmitter#emit} parameter list free of adjacent {@code boolean}s, which a call site can
 * transpose without the compiler noticing. Building the description here (rather than at each call site)
 * also keeps every member label in one place, so a future member kind cannot drift into a different wording.
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the write pipeline.
 *
 * @param description the member in human-readable form, for a contract-violation message
 * @param isStatic whether the member is static — a {@code static} method or a {@code <clinit>}, whose
 * local slot 0 holds the first parameter (or nothing at all) rather than {@code this}
 * @param isConstructor whether the member is a constructor — the only member kind whose body opens the
 * pre-super frame-block window
 */
record EnclosingMember(@NotNull String description, boolean isStatic, boolean isConstructor) {

    /** A plain method named {@code name}; {@code isStatic} mirrors its {@code ACC_STATIC} access flag. */
    @NotNull
    static EnclosingMember method(@NotNull String name, boolean isStatic) {
        return new EnclosingMember("method '" + name + "'", isStatic, false);
    }

    /** A constructor — never static, so a {@code this}/{@code super} in its body is always legal. */
    @NotNull
    static EnclosingMember constructor() {
        return new EnclosingMember("constructor '<init>'", false, true);
    }

    /** A static initializer — static by definition, and with no receiver at all. */
    @NotNull
    static EnclosingMember staticInitializer() {
        return new EnclosingMember("static initializer '<clinit>'", true, false);
    }
}
