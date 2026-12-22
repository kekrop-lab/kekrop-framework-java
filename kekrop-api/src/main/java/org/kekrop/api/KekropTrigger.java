package org.kekrop.api;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Public marker meta-annotation that designates a Kekrop feature annotation as a build-time codegen
 * trigger.
 *
 * <p><strong>Why this exists.</strong> An annotation author places {@code @KekropTrigger} exactly once
 * on the declaration of their own feature annotation to declare that it is a Kekrop trigger — an
 * annotation that expects a build-time handler to react to it. It is the single, explicit opt-in that
 * lets the engine tell a Kekrop trigger apart from any other annotation present on the user's classes.
 *
 * <p>The meta-annotations on this type are its whole contract; see API-TRIGGER-6 for why each one is
 * load-bearing. The marker has no members.
 */
@Target(ElementType.ANNOTATION_TYPE)
@Retention(RetentionPolicy.CLASS)
@Documented
public @interface KekropTrigger {}
