package org.kekrop.engine.e4;

/**
 * A target for the run-scoped oracle: it carries {@link FeatureA}, so {@link AddAlphaHandler} edits
 * it (adds {@code alpha()}) and it becomes one of the run's changed entries to write back.
 * <p>
 * It is a top-level public class so its compiled {@code .class} is self-contained, carrying the implicit
 * public no-arg constructor as a real opaque method body (forcing the {@code write(model, originalBytes)}
 * opaque-copy path and letting the reload oracle instantiate it reflectively).
 */
@FeatureA
public class EditedAlpha {}
