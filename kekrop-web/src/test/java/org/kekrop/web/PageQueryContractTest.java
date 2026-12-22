package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A contract oracle for {@link PageQuery}'s own DECLARATION — an
 * ordinary reflective check of its shape. {@code @QueryGroup}/{@code @Query} are
 * {@code RetentionPolicy.CLASS} and are therefore, by design, invisible to runtime reflection
 * ({@link Query}'s and {@link QueryGroup}'s own javadoc: "the runtime never reads this annotation
 * directly") — reading their applied values back needs the build-time bytecode reader
 * {@code kekrop-web-handler} already owns, exercised against this very interface by its own test suite
 * ({@code GroupImplementationGeneratorTest}) and, end to end, by the handler-side
 * validity check and the web e2e rig — none of that is re-proven here.
 *
 * <p>Pins {@code WEB-PAGE-1}.
 */
@DisplayName("PageQuery contract")
class PageQueryContractTest {

    @Test
    @DisplayName(
            "is a public interface, with no supertype of its own, so a consumer may freely extend it")
    void isPublicInterfaceWithNoSupertype() {
        assertThat(PageQuery.class.isInterface()).isTrue();
        assertThat(Modifier.isPublic(PageQuery.class.getModifiers())).isTrue();
        assertThat(PageQuery.class.getInterfaces()).isEmpty();
    }

    @Test
    @DisplayName("declares exactly page() and size(), nothing else")
    void declaresOnlyPageAndSize() {
        assertThat(PageQuery.class.getDeclaredMethods())
                .extracting(Method::getName)
                .containsExactlyInAnyOrder("page", "size");
    }

    @Test
    @DisplayName("page() is a zero-argument accessor returning int")
    void pageIsZeroArgumentIntAccessor() throws NoSuchMethodException {
        Method page = PageQuery.class.getDeclaredMethod("page");

        assertThat(page.getReturnType()).isEqualTo(int.class);
        assertThat(page.getParameterCount()).isZero();
        assertThat(Modifier.isAbstract(page.getModifiers())).isTrue();
    }

    @Test
    @DisplayName("size() is a zero-argument accessor returning int")
    void sizeIsZeroArgumentIntAccessor() throws NoSuchMethodException {
        Method size = PageQuery.class.getDeclaredMethod("size");

        assertThat(size.getReturnType()).isEqualTo(int.class);
        assertThat(size.getParameterCount()).isZero();
        assertThat(Modifier.isAbstract(size.getModifiers())).isTrue();
    }

    @Test
    @DisplayName(
            "is annotated @QueryGroup, page() carries @Query(def = \"0\") and size() @Query(def = \"25\")")
    void appliedAnnotationsCarryTheDefaults() {
        assertThat(
                        ClassFileAnnotations.find(
                                ClassFileAnnotations.onType(PageQuery.class), QueryGroup.class))
                .as("@QueryGroup on PageQuery")
                .isNotNull();

        ClassFileAnnotations.Applied onPage =
                ClassFileAnnotations.find(
                        ClassFileAnnotations.onMethod(PageQuery.class, "page"), Query.class);
        ClassFileAnnotations.Applied onSize =
                ClassFileAnnotations.find(
                        ClassFileAnnotations.onMethod(PageQuery.class, "size"), Query.class);

        assertThat(onPage).as("@Query on page()").isNotNull();
        assertThat(onPage.values()).containsOnly(Map.entry("def", "0"));
        assertThat(onSize).as("@Query on size()").isNotNull();
        assertThat(onSize.values()).containsOnly(Map.entry("def", "25"));
    }
}
