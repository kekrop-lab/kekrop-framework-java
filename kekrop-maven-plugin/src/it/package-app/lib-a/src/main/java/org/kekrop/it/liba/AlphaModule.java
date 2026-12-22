package org.kekrop.it.liba;

import org.kekrop.lifecycle.KekropModule;
import org.kekrop.lifecycle.KekropModuleRegistry;

/**
 * Trivial {@link KekropModule} contributed by the package-app sandbox's 'lib-a' fixture:
 * exists only to be discovered via {@code ServiceLoader} once packaged under {@code target/app/} -
 * proves the goal's own {@code lib/} directory keeps this jar on the runnable app's classpath. Performs
 * no real startup work.
 */
public final class AlphaModule implements KekropModule {

    @Override
    public String id() {
        return "lib-a";
    }

    @Override
    public void init(KekropModuleRegistry registry) {
        // No startup work needed - this fixture only proves discovery, not lifecycle behavior.
    }
}
