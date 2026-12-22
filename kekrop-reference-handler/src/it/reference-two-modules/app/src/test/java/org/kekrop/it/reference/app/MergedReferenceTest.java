package org.kekrop.it.reference.app;

import org.junit.jupiter.api.Test;
import org.kekrop.paging.KekropPage;
import org.kekrop.it.reference.a.AuthPermission;
import org.kekrop.it.reference.api.Permission;
import org.kekrop.it.reference.b.BillingPermission;
import org.kekrop.reference.References;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The end-to-end oracle: two separately built modules, each contributing an
 * {@code @ReferenceData} enum to one {@link Permission} collection through registrations the real
 * handler generated at each module's own build, are served merged and ordered by key.
 */
class MergedReferenceTest {

    private static final List<String> MERGED_KEYS = List.of("invoice.read", "user.read", "user.rewrite", "user.write");

    // Pins REFERENCE-HANDLER-ENDTOEND-1
    @Test
    void allIsMergedAcrossBothModulesAndOrderedByKey() {
        // The classes alternate (b, a, b, a): neither module order nor per-module order can produce this.
        List<Permission> all = References.all(Permission.class);

        assertThat(all).extracting(Permission::key).containsExactlyElementsOf(MERGED_KEYS);
        assertThat(all).extracting(Object::getClass)
                .containsExactly(BillingPermission.class, AuthPermission.class, BillingPermission.class,
                        AuthPermission.class);
    }

    // Pins REFERENCE-HANDLER-ENDTOEND-2
    @Test
    void getFindsAnElementByKeyFromEitherModule() {
        assertThat(References.get(Permission.class, "user.read")).isSameAs(AuthPermission.USER_READ);
        assertThat(References.get(Permission.class, "invoice.read")).isSameAs(BillingPermission.INVOICE_READ);
        assertThat(References.get(Permission.class, "no.such.key")).isNull();
        assertThat(References.contains(Permission.class, "user.rewrite")).isTrue();
        assertThat(References.contains(Permission.class, "no.such.key")).isFalse();
    }

    // Pins REFERENCE-HANDLER-ENDTOEND-2
    @Test
    void pageSlicesTheMergedCollectionAndReportsTheTotal() {
        KekropPage<Permission> first = References.page(Permission.class, 0, 3);
        KekropPage<Permission> second = References.page(Permission.class, 1, 3);

        assertThat(first.items()).extracting(Permission::key).containsExactly("invoice.read", "user.read", "user.rewrite");
        assertThat(second.items()).extracting(Permission::key).containsExactly("user.write");
        assertThat(first.countTotal()).isEqualTo(4);
        assertThat(second.countTotal()).isEqualTo(4);
    }

    // Pins REFERENCE-HANDLER-ENDTOEND-2
    @Test
    void aFilteredPageCountsOnlyTheMatchingElements() {
        KekropPage<Permission> userOnly = References.page(
                Permission.class, permission -> permission.key().startsWith("user."), 0, 2);

        assertThat(userOnly.items()).extracting(Permission::key).containsExactly("user.read", "user.rewrite");
        assertThat(userOnly.countTotal()).isEqualTo(3);
    }

    // Pins REFERENCE-HANDLER-ENDTOEND-3
    @Test
    void codegenNeverLeaksOntoTheApplicationClassPath() {
        // The handler reaches the PLUGIN's handler layer only: neither it nor the engine it needs may
        // be reachable from the class path the application runs on.
        assertThatThrownBy(() -> Class.forName("org.kekrop.reference.handler.ReferenceDataHandler"))
                .isInstanceOf(ClassNotFoundException.class);
        assertThatThrownBy(() -> Class.forName("org.kekrop.engine.Handler"))
                .isInstanceOf(ClassNotFoundException.class);
    }
}
