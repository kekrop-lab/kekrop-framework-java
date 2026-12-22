package com.example;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.kekrop.api.KekropTrigger;

@KekropTrigger                              // "a build-time handler reacts to me"
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.CLASS)           // readable at build time, invisible at run time
public @interface WithAnswer {
}
