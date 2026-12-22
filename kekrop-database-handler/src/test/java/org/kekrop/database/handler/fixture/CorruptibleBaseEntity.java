package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;

/**
 * A dedicated, in-build ancestor implementing {@link KekropEntity} directly, declaring ONE real,
 * plain, concrete method ({@link #touch}) whose compiled {@code Code} attribute the
 * engine-integration harness's "ancestor {@code .class} present but corrupt" scenario corrupts (see
 * {@link EntityWithCorruptibleSuperclass}).
 * <p>
 * <b>Why a declared method, not the implicit default constructor.</b>
 * {@code kekrop-bytecode}'s {@code ClassModelVisitor} reads {@code <init>}/{@code <clinit>} from the method
 * header alone — the opaque-body contract — and never decodes their {@code Code} attribute, so corrupting
 * an implicit default constructor's {@code Code} attribute is invisible to a full read — nothing ever
 * decodes it, and no read failure can ever be produced that way. A real, declared, non-abstract,
 * non-native PLAIN method (this class's {@link #touch}) IS routed through the reader's regular-method
 * branch and genuinely decoded, so corrupting THAT method's {@code Code} attribute makes the corresponding {@link
 * org.kekrop.engine.Context#neighbor(String)} read throw, as the fixture intends.
 * <p>
 * Kept SEPARATE from {@link TransitiveBaseEntity} (the plain, method-free ancestor used by the "ancestor
 * absent" scenario and by the transitive-walk coverage) so that shared fixture's exact
 * shape stays undisturbed by this corruption technique's requirement for a real declared method.
 */
public class CorruptibleBaseEntity implements KekropEntity {

    // Never called from Java: its ONLY purpose is to compile to a real, corruptible Code attribute
    // —
    // read only as (deliberately corrupted) compiled bytes by the engine-integration harness
    // (precedent: TransitiveEntity#name, read only as compiled bytes by the annotation scanner).
    // Its
    // genuinely empty body is deliberate too, not a refactor leftover: the harness's corruption
    // technique
    // needs a real, decoded Code attribute (INFRA-SUPPRESS-13;
    // precedent: kekrop-engine's MethodMarkedTarget).
    @SuppressWarnings({"unused", "EmptyMethod"})
    void touch() {}
}
