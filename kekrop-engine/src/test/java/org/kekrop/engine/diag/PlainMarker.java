package org.kekrop.engine.diag;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * An ordinary test annotation for the diagnostic: it is <b>not</b> meta-annotated with
 * {@code @KekropTrigger}, so the engine must NOT treat it as a Kekrop trigger. A class carrying only this
 * annotation (and no handled annotation) must produce <b>no</b> WARN — the no-false-positive invariant.
 * <p>
 * It exists so the negative test mirrors the positive one structurally (a class-level annotation present
 * in compiled bytecode), differing only in the absence of the {@code @KekropTrigger} marker, which is the
 * single bit the diagnostic keys on.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface PlainMarker {}
