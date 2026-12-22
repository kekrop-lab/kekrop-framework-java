package org.kekrop.maven.fixture;

import org.kekrop.scheduler.KekropJobRegistrar;

/** A genuine (test-compiled) {@code KekropJobRegistrar} implementor, for {@code RegistrarServiceFileWriterTest}. */
public final class AlphaKekropJobRegistrar implements KekropJobRegistrar {

    @Override
    public void register() {
        // Nothing to do: this fixture is only ever read as bytes via the Class-File API, never
        // invoked.
    }
}
