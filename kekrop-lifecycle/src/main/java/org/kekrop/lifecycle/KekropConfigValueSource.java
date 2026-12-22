package org.kekrop.lifecycle;

/**
 * Which precedence step supplied a value resolved by a {@link KekropConfigSource}; see
 * {@link KekropConfigSource#resolveWithSource(String, String)} (LIFECYCLE-CONFIG-5).
 */
public enum KekropConfigValueSource {

    /**
     * Supplied by the environment variable {@link KekropConfigSource} maps this key's full name to.
     */
    ENVIRONMENT,

    /**
     * Supplied by the {@value KekropConfigSource#RESOURCE_NAME} classpath file.
     */
    FILE,

    /**
     * Neither the environment nor the file supplied a value — the caller's own compiled-in default was
     * used.
     */
    DEFAULT
}
