package org.kekrop.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.lang.reflect.TypeVariable;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.paging.KekropPage;

// Pins DATABASE-CONTROLLER-2, DATABASE-CONTROLLER-3, DATABASE-CONTROLLER-5.
/**
 * Bucket-A contract oracle for {@link KekropTableController}, pinning the contract:
 * exactly one type parameter bounded by {@link KekropEntity}, and the exact {@code get}/{@code
 * getByExternalId} members this interface declares directly — {@code count} moved up to
 * {@link KekropQuery} at so it is now inherited rather than declared here; {@link
 * ProbeController} additionally implements every {@link KekropQuery} member {@link
 * KekropTableController} inherits — not exercised here (that is {@code TableControllerTest}'s job, in
 * {@code kekrop-database-core}), only proving the interface stays implementable by hand-written core
 * Java. {@code getByExternalId} is deliberately {@code default} rather than abstract so this
 * probe, and the one real production implementor ({@code TableController} in {@code
 * kekrop-database-core}), keep compiling unchanged until lands the real override — see that
 * method's own Javadoc for the full reason.
 */
@DisplayName("KekropTableController contract")
class KekropTableControllerContractTest {

    /** A real, genuinely-bounded fixture proving the interface is usable by hand-written core Java. */
    private static final class ProbeEntity implements KekropEntity {}

    private static final class ProbeController implements KekropTableController<ProbeEntity> {
        @Override
        public @NotNull Optional<ProbeEntity> get(long id) {
            return Optional.empty();
        }

        @Override
        public long count() {
            return 0L;
        }

        @Override
        public long delete() {
            return 0L;
        }

        @Override
        public @NotNull KekropQuery<ProbeEntity> sortedBy(@NotNull String fieldName) {
            throw new UnsupportedOperationException("not exercised by these tests");
        }

        @Override
        public @NotNull KekropQuery<ProbeEntity> sortedBy(
                @NotNull String fieldName, @NotNull SortDirection direction) {
            throw new UnsupportedOperationException("not exercised by these tests");
        }

        @Override
        public @NotNull KekropQuery<ProbeEntity> page(int page, int size) {
            throw new UnsupportedOperationException("not exercised by these tests");
        }

        @Override
        public @NotNull KekropQuery<ProbeEntity> where(@NotNull KekropCondition condition) {
            throw new UnsupportedOperationException("not exercised by these tests");
        }

        @Override
        public @NotNull List<ProbeEntity> fetch() {
            throw new UnsupportedOperationException("not exercised by these tests");
        }

        @Override
        public @NotNull KekropPage<ProbeEntity> fetchPage(int page, int size) {
            throw new UnsupportedOperationException("not exercised by these tests");
        }
    }

    @Test
    @DisplayName("is an interface")
    void isAnInterface() {
        assertThat(KekropTableController.class.isInterface()).isTrue();
    }

    @Test
    @DisplayName("declares exactly one type parameter, bounded by KekropEntity")
    void hasExactlyOneTypeParameterBoundedByKekropEntity() {
        TypeVariable<?>[] typeParameters = KekropTableController.class.getTypeParameters();

        assertThat(typeParameters).hasSize(1);
        assertThat(typeParameters[0].getBounds()).containsExactly(KekropEntity.class);
    }

    @Test
    @DisplayName(
            "declares exactly the members get/getByExternalId/upsert — count() is inherited from "
                    + "KekropQuery")
    void declaresExactlyTheContractMembers() {
        assertThat(KekropTableController.class.getDeclaredMethods())
                .extracting(Method::getName)
                .containsExactlyInAnyOrder("get", "getByExternalId", "upsert");
    }

    @Test
    @DisplayName("get(long) returns an Optional")
    void getReturnsAnOptional() throws NoSuchMethodException {
        Method get = KekropTableController.class.getDeclaredMethod("get", long.class);

        assertThat(get.getReturnType()).isEqualTo(Optional.class);
        assertThat(get.getParameterTypes()).containsExactly(long.class);
    }

    @Test
    @DisplayName("getByExternalId(String) is a default method returning an Optional")
    void getByExternalIdIsADefaultMethodReturningAnOptional() throws NoSuchMethodException {
        Method getByExternalId =
                KekropTableController.class.getDeclaredMethod("getByExternalId", String.class);

        assertThat(getByExternalId.isDefault())
                .as(
                        "must be default, not abstract, so existing hand-written implementors keep compiling "
                                + "until the real override lands")
                .isTrue();
        assertThat(getByExternalId.getReturnType()).isEqualTo(Optional.class);
        assertThat(getByExternalId.getParameterTypes()).containsExactly(String.class);
    }

    @Test
    @DisplayName(
            "getByExternalId(String)'s transitional default throws UnsupportedOperationException "
                    + "when nothing overrides it")
    void getByExternalIdDefaultThrowsWhenNotOverridden() {
        ProbeController controller = new ProbeController();

        assertThatThrownBy(() -> controller.getByExternalId("018f3b3a-0000-7000-8000-000000000000"))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining(ProbeController.class.getName());
    }

    @Test
    @DisplayName(
            "count() is a no-arg method returning a primitive long, inherited from KekropQuery")
    void countIsANoArgLongMethod() throws NoSuchMethodException {
        Method count = KekropTableController.class.getMethod("count");

        assertThat(count.getParameterCount()).isZero();
        assertThat(count.getReturnType()).isEqualTo(long.class);
    }

    @Test
    @DisplayName(
            "is implementable by hand-written core Java against a real KekropEntity type argument")
    void isImplementableByHandWrittenCoreJava() {
        ProbeController controller = new ProbeController();

        assertThat(controller.get(1L)).isEmpty();
        assertThat(controller.count()).isZero();
    }

    @Test
    @DisplayName(
            "extends KekropQuery of its own type parameter, so the chain starts on the controller")
    void extendsKekropQueryOfItsOwnTypeParameter() {
        java.lang.reflect.Type[] parents = KekropTableController.class.getGenericInterfaces();

        assertThat(parents).hasSize(1);
        assertThat(parents[0]).isInstanceOf(java.lang.reflect.ParameterizedType.class);
        java.lang.reflect.ParameterizedType parent =
                (java.lang.reflect.ParameterizedType) parents[0];
        assertThat(parent.getRawType()).isEqualTo(KekropQuery.class);
        assertThat(parent.getActualTypeArguments())
                .containsExactly(KekropTableController.class.getTypeParameters()[0]);
        assertThat(java.util.Arrays.stream(KekropQuery.class.getMethods()).map(Method::getName))
                .contains("sortedBy", "page", "where", "fetch", "count", "fetchPage");
    }
}
