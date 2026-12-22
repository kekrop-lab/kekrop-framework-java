package org.kekrop.engine.e4;

/**
 * A within-class accumulation target for the run-scoped oracle: it carries <b>both</b>
 * {@link FeatureA} and {@link FeatureB}, so the engine matches it to <b>both</b> {@link AddAlphaHandler}
 * and {@link AddBetaHandler} and runs them against one shared {@code Context}. Both edits must stack on a
 * single accumulating builder (within-class accumulation), so the regenerated class carries
 * <b>both</b> {@code alpha()} and {@code beta()} — proving the run-scoped refactor did not turn one shared
 * builder per class into a fresh builder per handler.
 * <p>
 * Top-level and public so its compiled {@code .class} is self-contained and reflectively instantiable.
 */
@FeatureA
@FeatureB
public class DualEdited {}
