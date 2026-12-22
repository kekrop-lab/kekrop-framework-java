package org.kekrop.engine.e4;

/**
 * A second, distinct target for the run-scoped oracle: it carries {@link FeatureB}, so
 * {@link AddBetaHandler} edits it (adds {@code beta()}). Together with {@link EditedAlpha} it proves the
 * run-scoped entry map accumulates <b>two</b> changed entries in one run, each written back correctly.
 * <p>
 * Top-level and public for the same self-contained, reflectively-instantiable reasons as
 * {@link EditedAlpha}.
 */
@FeatureB
public class EditedBeta {}
