package org.kekrop.reference;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Modifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.lifecycle.KekropModule;
import org.kekrop.lifecycle.KekropModuleLoader;

@DisplayName("KekropReferenceModule")
class KekropReferenceModuleTest {

    // Pins REFERENCE-MODULE-1
    @Test
    @DisplayName("is discovered by the lifecycle loader through ServiceLoader")
    void discoveredByLifecycleLoader() {
        assertThat(KekropModuleLoader.load(KekropReferenceModule.class.getClassLoader()))
                .extracting(KekropModule::id)
                .contains(KekropReferenceModule.ID);
    }

    // Pins REFERENCE-MODULE-1
    @Test
    @DisplayName(
            "is a public final KekropModule with a public no-argument constructor and the id kekrop-reference")
    void shapeAndId() throws Exception {
        Class<KekropReferenceModule> type = KekropReferenceModule.class;

        assertThat(Modifier.isPublic(type.getModifiers())).isTrue();
        assertThat(Modifier.isFinal(type.getModifiers())).isTrue();
        assertThat(KekropModule.class).isAssignableFrom(type);
        assertThat(Modifier.isPublic(type.getConstructor().getModifiers())).isTrue();
        assertThat(KekropReferenceModule.ID).isEqualTo("kekrop-reference");
        assertThat(new KekropReferenceModule().id()).isEqualTo(KekropReferenceModule.ID);
    }

    // Pins REFERENCE-MODULE-2
    @Test
    @DisplayName("init is what forces the load: nothing is built before it, everything is after it")
    void initForcesTheLoad() throws Exception {
        // A fresh copy of the classes (IsolatedClasspath), so the one-time load in the shared JVM —
        // possibly already triggered by another test — cannot mask an init that does nothing.
        try (IsolatedClasspath isolated = new IsolatedClasspath()) {
            assertThat(isolated.countedKeyCalls()).as("before init").isZero();

            isolated.initModule();

            assertThat(isolated.countedKeyCalls())
                    .as("after init")
                    .isEqualTo(Fixtures.CountedEnum.values().length);
        }
    }

    // Pins REFERENCE-MODULE-4
    @Test
    @DisplayName("declares no ordering constraint")
    void declaresNoOrdering() {
        assertThat(new KekropReferenceModule().after()).isEmpty();
    }
}
