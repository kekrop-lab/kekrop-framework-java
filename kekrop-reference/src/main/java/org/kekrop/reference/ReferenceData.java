package org.kekrop.reference;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.kekrop.api.KekropTrigger;

/**
 * Marks an {@code enum} implementing an application interface that extends {@link KekropReference} as a
 * contributor to that interface's reference-data collection (REFERENCE-CONTRACT-3, REFERENCE-CONTRACT-4,
 * REFERENCE-CONTRACT-5). At build time the {@code kekrop-reference-handler} validates the usage and
 * generates the {@link ReferenceRegistration} that {@link References} discovers; the annotation itself
 * carries no runtime behavior.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.CLASS)
@KekropTrigger
public @interface ReferenceData {}
