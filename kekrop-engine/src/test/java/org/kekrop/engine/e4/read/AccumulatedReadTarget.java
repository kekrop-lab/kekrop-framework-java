package org.kekrop.engine.e4.read;

import org.kekrop.engine.e4.FeatureA;

/**
 * The accumulated-read target: it carries <b>both</b> {@link FeatureA} and {@link FeatureSawAlpha}, so
 * the engine matches it to both {@code AddAlphaHandler} and {@link ObserveAlphaHandler} and runs them, in
 * that order ({@code ObserveAlphaHandler} declares {@code after(FeatureA)}), against one shared
 * {@code Context}.
 * <p>
 * {@code AddAlphaHandler} adds {@code alpha()} first; {@link ObserveAlphaHandler} then reads
 * {@code currentClass()} and adds {@code sawAlpha()} only if it observes that {@code alpha()}. So the
 * presence of {@code sawAlpha()} on the regenerated class is the executable proof that {@code currentClass()}
 * reflected the earlier handler's accumulated edit.
 * <p>
 * Top-level and public so its compiled {@code .class} is self-contained and reflectively instantiable.
 */
@FeatureA
@FeatureSawAlpha
public class AccumulatedReadTarget {}
