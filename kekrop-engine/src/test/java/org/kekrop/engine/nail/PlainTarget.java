package org.kekrop.engine.nail;

/**
 * An unannotated bystander class for the change-tracking guard: it carries <b>no</b> handled
 * annotation, so no loaded handler matches it and the engine must leave its {@code .class} file
 * byte-for-byte untouched (it requests no builder, so it is never "changed"). This encodes the
 * architecture invariant "write only what changed".
 */
public class PlainTarget {}
