package org.kekrop.lifecycle;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * Discovers every {@link KekropConfigKeyDescriptor} a module ships in its own jar at the fixed
 * {@link #RESOURCE_NAME}, enumerated via {@link ClassLoader#getResources(String)}; several distinct
 * locations are the expected case (LIFECYCLE-DESCRIPTOR-1, LIFECYCLE-DESCRIPTOR-18).
 * <p>
 * A key is declared by exactly four suffixed {@link Properties} entries
 * ({@code .type}, {@code .default}, {@code .description}, {@code .secret}; the format is
 * LIFECYCLE-DESCRIPTOR-1). Fails fast: a malformed descriptor (LIFECYCLE-DESCRIPTOR-5) and the same key
 * declared at two distinct locations (LIFECYCLE-DESCRIPTOR-6) throw {@link KekropLifecycleException}
 * before anything is returned.
 * Locations are deduplicated by raw {@link URL#toExternalForm()} (LIFECYCLE-DESCRIPTOR-11).
 */
public final class KekropConfigDescriptorReader {

    /**
     * The fixed resource name every configurable module ships its own config-key descriptor at, inside
     * its jar — resolved from the classpath root via {@link ClassLoader#getResources(String)}, one
     * location per contributing module, never a per-module file name.
     */
    public static final String RESOURCE_NAME = "META-INF/kekrop/config-descriptor.properties";

    private static final String SUFFIX_TYPE = ".type";
    private static final String SUFFIX_DEFAULT = ".default";
    private static final String SUFFIX_DESCRIPTION = ".description";
    private static final String SUFFIX_SECRET = ".secret";

    private static final String FIELD_TYPE = "type";
    private static final String FIELD_DEFAULT = "default";
    private static final String FIELD_DESCRIPTION = "description";
    private static final String FIELD_SECRET = "secret";

    private KekropConfigDescriptorReader() {
        // Utility class: discovery is a pure static operation with no state to hold.
        throw new AssertionError("KekropConfigDescriptorReader is not instantiable");
    }

    /**
     * Discovers and parses every {@value #RESOURCE_NAME} found on {@code classLoader}'s classpath.
     *
     * @param classLoader the class loader to discover descriptors from, never {@code null}
     * @return every declared config key, never {@code null}; empty when no module on this classpath
     *         declares one
     * @throws KekropLifecycleException if enumerating the classpath fails, if a descriptor cannot be
     *                                   read, if a descriptor is malformed (see this class's own
     *                                   Javadoc), or if the same key is declared by descriptors at two
     *                                   distinct locations
     * @throws NullPointerException     if {@code classLoader} is {@code null}
     */
    @NotNull
    public static List<KekropConfigKeyDescriptor> load(@NotNull ClassLoader classLoader) {
        Objects.requireNonNull(classLoader, "classLoader");

        Enumeration<URL> resources;
        try {
            resources = classLoader.getResources(RESOURCE_NAME);
        } catch (IOException e) {
            throw new KekropLifecycleException(
                    "Failed to enumerate '" + RESOURCE_NAME + "' on the classpath.", e);
        }

        Map<String, KekropConfigKeyDescriptor> descriptorsByKey = new LinkedHashMap<>();
        Map<String, String> locationByKey = new LinkedHashMap<>();
        Set<String> seenLocations = new LinkedHashSet<>();
        while (resources.hasMoreElements()) {
            URL resource = resources.nextElement();
            String location = resource.toExternalForm();
            if (!seenLocations.add(location)) {
                // The identical location reported twice by getResources() (one jar/directory on the
                // classpath twice) is one descriptor, never a second read - the same tolerance
                // KekropConfigSource applies to its own single-file case.
                continue;
            }
            for (KekropConfigKeyDescriptor descriptor :
                    parse(readProperties(resource, location), location)) {
                String previousLocation = locationByKey.putIfAbsent(descriptor.key(), location);
                if (previousLocation != null) {
                    throw new KekropLifecycleException(
                            "Config key '"
                                    + descriptor.key()
                                    + "' is declared by more than one config descriptor: '"
                                    + previousLocation
                                    + "' and '"
                                    + location
                                    + "'.");
                }
                descriptorsByKey.put(descriptor.key(), descriptor);
            }
        }
        return List.copyOf(descriptorsByKey.values());
    }

    @NotNull
    private static Properties readProperties(@NotNull URL resource, @NotNull String location) {
        Properties properties = new Properties();
        try (InputStream in = resource.openStream()) {
            properties.load(in);
        } catch (IOException e) {
            throw new KekropLifecycleException(
                    "Failed to read config descriptor '" + location + "'.", e);
        }
        return properties;
    }

    @NotNull
    private static List<KekropConfigKeyDescriptor> parse(
            @NotNull Properties raw, @NotNull String location) {
        Map<String, Map<String, String>> fieldsByKey = new LinkedHashMap<>();
        for (String propertyKey : raw.stringPropertyNames()) {
            String field;
            String baseKey;
            if (propertyKey.endsWith(SUFFIX_TYPE)) {
                field = FIELD_TYPE;
                baseKey = propertyKey.substring(0, propertyKey.length() - SUFFIX_TYPE.length());
            } else if (propertyKey.endsWith(SUFFIX_DEFAULT)) {
                field = FIELD_DEFAULT;
                baseKey = propertyKey.substring(0, propertyKey.length() - SUFFIX_DEFAULT.length());
            } else if (propertyKey.endsWith(SUFFIX_DESCRIPTION)) {
                field = FIELD_DESCRIPTION;
                baseKey =
                        propertyKey.substring(
                                0, propertyKey.length() - SUFFIX_DESCRIPTION.length());
            } else if (propertyKey.endsWith(SUFFIX_SECRET)) {
                field = FIELD_SECRET;
                baseKey = propertyKey.substring(0, propertyKey.length() - SUFFIX_SECRET.length());
            } else {
                throw malformed(
                        location,
                        "property '"
                                + propertyKey
                                + "' does not end with '.type', '.default', '.description' or '.secret'.");
            }
            if (baseKey.isBlank()) {
                throw malformed(location, "property '" + propertyKey + "' names no config key.");
            }
            fieldsByKey
                    .computeIfAbsent(baseKey, unused -> new LinkedHashMap<>())
                    .put(field, raw.getProperty(propertyKey));
        }

        List<KekropConfigKeyDescriptor> descriptors = new ArrayList<>(fieldsByKey.size());
        for (Map.Entry<String, Map<String, String>> entry : fieldsByKey.entrySet()) {
            descriptors.add(toDescriptor(entry.getKey(), entry.getValue(), location));
        }
        return descriptors;
    }

    @NotNull
    private static KekropConfigKeyDescriptor toDescriptor(
            @NotNull String key, @NotNull Map<String, String> fields, @NotNull String location) {
        List<String> missing = new ArrayList<>();
        for (String required :
                List.of(FIELD_TYPE, FIELD_DEFAULT, FIELD_DESCRIPTION, FIELD_SECRET)) {
            if (!fields.containsKey(required)) {
                missing.add(required);
            }
        }
        if (!missing.isEmpty()) {
            throw malformed(
                    location,
                    "key '"
                            + key
                            + "' is missing required field(s): "
                            + String.join(", ", missing)
                            + ".");
        }

        String type = fields.get(FIELD_TYPE);
        String description = fields.get(FIELD_DESCRIPTION);
        String defaultValue = fields.get(FIELD_DEFAULT);
        String secretText = fields.get(FIELD_SECRET);
        if (type.isBlank()) {
            throw malformed(location, "key '" + key + "' has a blank 'type'.");
        }
        if (description.isBlank()) {
            throw malformed(location, "key '" + key + "' has a blank 'description'.");
        }
        boolean secret;
        if ("true".equals(secretText)) {
            secret = true;
        } else if ("false".equals(secretText)) {
            secret = false;
        } else {
            throw malformed(
                    location,
                    "key '"
                            + key
                            + "' has an invalid 'secret' value '"
                            + secretText
                            + "' - must be exactly 'true' or 'false'.");
        }

        try {
            return new KekropConfigKeyDescriptor(key, type, defaultValue, description, secret);
        } catch (IllegalArgumentException e) {
            // KekropConfigKeyDescriptor's own compact constructor rejects a key with no module
            // prefix
            // (e.g. a property named plainly "port.type" with no "module." in front) - re-thrown as
            // the
            // same unchecked failure type every other malformed-descriptor case in this class
            // throws.
            throw malformed(location, e.getMessage());
        }
    }

    @NotNull
    private static KekropLifecycleException malformed(
            @NotNull String location, @NotNull String reason) {
        return new KekropLifecycleException(
                "Malformed config descriptor '" + location + "': " + reason);
    }
}
