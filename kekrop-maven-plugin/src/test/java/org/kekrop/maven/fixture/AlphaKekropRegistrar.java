package org.kekrop.maven.fixture;

import org.kekrop.database.core.metadata.KekropEntityRegistrar;

/** A genuine (test-compiled) {@code KekropEntityRegistrar} implementor, for {@code RegistrarServiceFileWriterTest}. */
public final class AlphaKekropRegistrar implements KekropEntityRegistrar {

    @Override
    public void registerAll() {
        // Nothing to do: this fixture is only ever read as bytes via the Class-File API, never
        // invoked.
    }
}
