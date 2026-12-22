package org.kekrop.web.handler.route.fixture;

import org.jetbrains.annotations.Nullable;
import org.kekrop.web.Header;
import org.kekrop.web.HeaderGroup;

/**
 * A minimal, genuinely compiled {@code @HeaderGroup} fixture — mirrors the real-world
 * shape ({@code AuthHeaders#authorization()}) that exposed the original bug: an {@code @Header}
 * member also marked {@code @Nullable}. {@code GroupImplementationGeneratorTest} needs the REAL
 * classfile javac produces here, read through the real {@code kekrop-bytecode} read path, never a
 * hand-built model that places {@code @Nullable} wherever the production code happens to look for it
 * (which is exactly how this bug went unnoticed — see WEB-HANDLER-NULLABILITY-1).
 * {@code org.jetbrains.annotations.Nullable} targets both {@code METHOD} and {@code TYPE_USE}, so javac
 * emits it twice per {@code @Nullable} method — once as a declaration annotation on the method itself
 * ({@code RuntimeInvisibleAnnotations}), once as a type annotation on its return type ({@code
 * RuntimeInvisibleTypeAnnotations}) — and only the first copy is ever read by {@code kekrop-bytecode} today.
 */
@HeaderGroup
public interface NullableHeaderGroupFixture {

    /** Mirrors {@code AuthHeaders#authorization()} exactly — the real member that triggered the 400. */
    @Header("Authorization")
    @Nullable
    String authorization();

    @Header("X-Required")
    String required();
}
