package org.kekrop.it.libb;

import org.kekrop.lifecycle.KekropModule;
import org.kekrop.lifecycle.KekropModuleRegistry;

/**
 * Trivial {@link KekropModule} contributed by the package-app sandbox's 'lib-b' fixture -
 * the second half of the same-named META-INF/services resource-collision proof (see {@code
 * org.kekrop.it.liba.AlphaModule}'s own Javadoc). Performs no real startup work.
 */
public final class BetaModule implements KekropModule {

    @Override
    public String id() {
        return "lib-b";
    }

    @Override
    public void init(KekropModuleRegistry registry) {
        // No startup work needed - this fixture only proves discovery, not lifecycle behavior.
    }
}
