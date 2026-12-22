package org.kekrop.scheduler;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * A class loader that answers {@code META-INF/services/<service>} with exactly the providers a test names
 * (replacing, not extending, what the classpath says), so a test chooses which registrars and modules
 * {@link java.util.ServiceLoader} sees.
 */
final class ServicesClassLoader extends ClassLoader {

    private final Map<String, URL> files = new HashMap<>();

    ServicesClassLoader(@NotNull Map<Class<?>, List<Class<?>>> providers) {
        super(ServicesClassLoader.class.getClassLoader());
        try {
            for (Map.Entry<Class<?>, List<Class<?>>> entry : providers.entrySet()) {
                Path file = Files.createTempFile("services", ".txt");
                file.toFile().deleteOnExit();
                Files.write(file, entry.getValue().stream().map(Class::getName).toList());
                files.put("META-INF/services/" + entry.getKey().getName(), file.toUri().toURL());
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public Enumeration<URL> getResources(String name) throws IOException {
        URL own = files.get(name);
        return own != null ? Collections.enumeration(List.of(own)) : super.getResources(name);
    }
}
