package org.kekrop.it.packageapp;

import org.kekrop.lifecycle.KekropConfigDescriptorReader;
import org.kekrop.lifecycle.KekropConfigKeyDescriptor;
import org.kekrop.lifecycle.KekropModule;
import org.kekrop.lifecycle.KekropModuleLoader;

import java.util.Comparator;
import java.util.List;

/**
 * Runnable entry point for the package-app acceptance sandbox. Started via
 * {@code java -jar}, from the working directory the goal's own output ({@code target/app/}) sits in:
 * discovers every {@link KekropModule} on the runtime classpath (lib-a, lib-b) via {@link
 * KekropModuleLoader}, and every config-key descriptor (lib-a, lib-b) via {@link
 * KekropConfigDescriptorReader} - proving both discovery mechanisms see the SAME set the build classpath
 * carried, once everything is split across the thin jar and {@code lib/}. Also calls a static method
 * from each of the naming-collision fixtures (dup-a, dup-b), forcing the JVM to actually load both
 * classes off the packaged app's {@code lib/} entries - proving neither jar silently overwrote the
 * other on disk. Prints one deterministic, sorted line per discovered item so {@code verify.groovy} can
 * assert the exact expected output.
 */
public final class App {

    private App() {
    }

    public static void main(String[] args) {
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();

        List<KekropModule> modules = KekropModuleLoader.load(classLoader);
        modules.stream()
                .map(KekropModule::id)
                .sorted(Comparator.naturalOrder())
                .forEach(id -> System.out.println("MODULE:" + id));

        List<KekropConfigKeyDescriptor> descriptors = KekropConfigDescriptorReader.load(classLoader);
        descriptors.stream()
                .map(KekropConfigKeyDescriptor::key)
                .sorted(Comparator.naturalOrder())
                .forEach(key -> System.out.println("CONFIG:" + key));

        // The naming-collision oracle: dup-a/dup-b share an artifactId + version under two
        // different groupIds. Calling a static method from each forces the JVM to actually load both
        // classes off the runnable jar's Class-Path - proving neither 'lib/' file silently overwrote the
        // other (the exact silent-loss bug the naming scheme, including groupId, exists to prevent).
        System.out.println("MARKER:" + org.kekrop.it.dupgroupone.SharedMarker.marker());
        System.out.println("MARKER:" + org.kekrop.it.dupgrouptwo.SharedMarker.marker());

        System.out.println("APP_OK");
    }
}
