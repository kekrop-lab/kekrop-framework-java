package org.kekrop.engine.log;

/**
 * A target for the engine-run wiring oracle: it carries
 * {@link LogWarnFeature}, so {@link LogWarnHandler} runs against it and calls {@code ctx.log().warn(...)}.
 * It is never edited — the handler only reads and logs — so it stays unchanged for this run.
 * <p>
 * Top-level and public so its compiled {@code .class} is self-contained.
 */
@LogWarnFeature
public class LogWarnTarget {}
