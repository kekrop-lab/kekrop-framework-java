package org.kekrop.it.reference.appclash;

import org.junit.jupiter.api.Test;
import org.kekrop.it.reference.api.Permission;
import org.kekrop.reference.KekropReferenceException;
import org.kekrop.reference.References;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A key defined by two separately built modules is a duplicate only once both are on one class path:
 * each module built fine alone, and the application combining them fails loudly at load, naming both
 * constants and their enums. The failure is not a one-off — the load is retried on every access with the
 * same exception, never degrading into a silent partial collection.
 */
class DuplicateAcrossModulesTest {

    // Pins REFERENCE-HANDLER-ENDTOEND-4, REFERENCE-HANDLER-DUPLICATE-2 (both modules built on their own, or
    // this application could not have been assembled from them)
    @Test
    void combiningTwoModulesThatShareAKeyFailsNamingBothConstants() {
        assertThatThrownBy(() -> References.all(Permission.class))
                .isInstanceOf(KekropReferenceException.class)
                .hasMessageContaining("'user.read'")
                .hasMessageContaining("org.kekrop.it.reference.a.AuthPermission.USER_READ")
                .hasMessageContaining("org.kekrop.it.reference.clash.ClashPermission.ALSO_USER_READ");
    }

    // Pins REFERENCE-HANDLER-ENDTOEND-4
    @Test
    void everyLaterAccessFailsTheSameWay() {
        assertThatThrownBy(() -> References.get(Permission.class, "user.write"))
                .isInstanceOf(KekropReferenceException.class)
                .hasMessageContaining("Duplicate key 'user.read'");
    }
}
