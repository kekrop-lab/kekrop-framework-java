package org.kekrop.engine.e4;

/**
 * A selected-but-untouched target for the run-scoped oracle: it carries {@link ReadOnlyFeature},
 * whose {@link ReadOnlyHandler} only reads and never edits. The class is therefore <i>selected</i> (a
 * handler runs against it) yet <b>not changed</b>, so it must stay byte-for-byte identical even when other
 * classes in the same run are changed and written back.
 * <p>
 * Top-level and public so its compiled {@code .class} is self-contained.
 */
@ReadOnlyFeature
public class ReadOnlyTarget {}
