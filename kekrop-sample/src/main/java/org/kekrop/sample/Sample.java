package org.kekrop.sample;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The trigger annotation of the sample feature pair, used only to shake down the
 * {@code kekrop-maven-plugin} end to end: a class in the acceptance sandbox carries {@code @Sample} and the
 * plugin build rewrites it (gains the marker method added by {@code SampleHandler}).
 * <p>
 * It lives in the <b>light</b> half of the pair ({@code kekrop-sample}) — the artifact that ships into the
 * app — so the annotation is present on the application classpath without dragging any codegen along. Its
 * build-time handler ({@code kekrop-sample-handler}) is reached only as data, through
 * {@code META-INF/kekrop/handler.properties}.
 * <p>
 * Retention is {@code RUNTIME} so it is unambiguously present in the compiled bytecode; the engine matches
 * it <b>by name</b> through the Class-File API and never classloads it. Target is {@code TYPE} — it marks a class.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface Sample {}
