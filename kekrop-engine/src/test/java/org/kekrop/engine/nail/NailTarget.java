package org.kekrop.engine.nail;

/**
 * The annotated target the nail runs the whole pipe over: it carries {@link NailMarked}, so the
 * engine must match it to {@link NailHandler}, hand that handler a context, apply its edit, and write
 * the class back.
 * <p>
 * It is a top-level public class (not nested) so its compiled {@code .class} file is self-contained,
 * with the implicit public no-arg constructor as a <b>real opaque method body</b>. That body forces
 * the {@code write(KekropClass, byte[] originalBytes)} opaque-copy path: the regenerated class keeps a
 * working constructor (copied verbatim) while the handler's generated method is added structurally.
 * The reload oracle then needs that constructor to instantiate the class reflectively.
 */
@NailMarked
public class NailTarget {}
