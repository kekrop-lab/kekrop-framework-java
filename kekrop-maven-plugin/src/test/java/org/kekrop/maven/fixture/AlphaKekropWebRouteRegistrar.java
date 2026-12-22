package org.kekrop.maven.fixture;

import org.kekrop.web.core.server.KekropWebRouteRegistrar;

/** A genuine (test-compiled) {@code KekropWebRouteRegistrar} implementor, for {@code RegistrarServiceFileWriterTest}. */
public final class AlphaKekropWebRouteRegistrar implements KekropWebRouteRegistrar {

    @Override
    public void register() {
        // Nothing to do: this fixture is only ever read as bytes via the Class-File API, never
        // invoked.
    }
}
