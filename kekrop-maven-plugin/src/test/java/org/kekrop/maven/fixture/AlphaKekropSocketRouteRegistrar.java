package org.kekrop.maven.fixture;

import org.kekrop.web.core.server.KekropSocketRouteRegistrar;

/** A genuine (test-compiled) {@code KekropSocketRouteRegistrar} implementor, for {@code RegistrarServiceFileWriterTest}. */
public final class AlphaKekropSocketRouteRegistrar implements KekropSocketRouteRegistrar {

    @Override
    public void register() {
        // Nothing to do: this fixture is only ever read as bytes via the Class-File API, never
        // invoked.
    }
}
