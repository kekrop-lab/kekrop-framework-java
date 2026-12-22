package org.kekrop.engine.e4.read;

import org.kekrop.engine.e4.FeatureA;

/**
 * The change-tracking-guard target: it carries <b>both</b> {@link FeatureA} and {@link FeatureReadAfter},
 * so the engine runs {@code AddAlphaHandler} (which adds {@code alpha()}) and then
 * {@link ReadAccumulatedHandler} (which only reads {@code currentClass()}) against one shared {@code Context}.
 * <p>
 * The guard asserts the regenerated class carries exactly {@code alpha()} — the read of the accumulated state
 * adds nothing and must not, by itself, mark the class changed.
 * <p>
 * Top-level and public so its compiled {@code .class} is self-contained and reflectively instantiable.
 */
@FeatureA
@FeatureReadAfter
public class ReadAfterTarget {}
