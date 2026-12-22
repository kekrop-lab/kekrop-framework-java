package org.kekrop.engine.fixture.repeated;

import java.lang.annotation.Annotation;
import java.lang.annotation.ElementType;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.jetbrains.annotations.NotNull;
import org.kekrop.api.KekropTrigger;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;

/** Nested private annotation types; only the compiled bytes of the nested users are read. */
public final class PrivateTags {

    private PrivateTags() {}

    @KekropTrigger
    @Repeatable(List.class)
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.METHOD)
    private @interface Tag {
        String value();
    }

    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.METHOD)
    private @interface List {
        Tag[] value();
    }

    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.METHOD)
    private @interface Bag {
        Tag[] value();
    }

    /** The private trigger repeated on one method. */
    public static class OnClass {
        @Tag("a")
        @Tag("b")
        public void job() {}
    }

    /** The private trigger repeated on a static interface method. */
    public interface OnInterface {
        @Tag("a")
        @Tag("b")
        static void job() {}
    }

    /** Carries only the private look-alike. */
    public static class LookAlikeOnClass {
        @Bag(@Tag("a"))
        public void job() {}
    }

    /** The private look-alike on a static interface method. */
    public interface LookAlikeOnInterface {
        @Bag(@Tag("a"))
        static void job() {}
    }

    /** Owns the private element annotation and edits nothing. */
    public static final class TagHandler implements Handler {

        @NotNull
        @Override
        public Class<? extends Annotation> handles() {
            return Tag.class;
        }

        @Override
        public void handle(@NotNull Context ctx) {}
    }

    /** Owns the private container annotation and edits nothing. */
    public static final class ListHandler implements Handler {

        @NotNull
        @Override
        public Class<? extends Annotation> handles() {
            return List.class;
        }

        @Override
        public void handle(@NotNull Context ctx) {}
    }
}
