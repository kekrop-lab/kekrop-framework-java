package org.kekrop.database.core.crud;

import java.security.SecureRandom;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * Generates a UUIDv7 (RFC 9562 §5.7) as the canonical 36-char lowercase hyphenated string — the
 * external-id value {@link CrudExecutor} stamps into a table's framework-owned {@code external_id}
 * column on INSERT. Never used on UPDATE: the value is generated once and is
 * immutable afterwards ({@code Table#externalId}'s own contract).
 *
 * <p><b>Layout (RFC 9562 §5.2/§5.7).</b> The 128-bit value is, from most to least significant bit: a
 * 48-bit big-endian Unix-epoch millisecond timestamp; the 4-bit version field ({@code 0111}); a 12-bit
 * {@code rand_a} field; the 2-bit variant field ({@code 10}); a 62-bit {@code rand_b} field — 74
 * random/counter bits total across {@code rand_a} and {@code rand_b}, sourced from {@link SecureRandom}
 * (the framework's public-id surface, so a cryptographically strong source, never {@link
 * java.util.Random}). {@link UUID#toString} already renders the canonical lowercase hyphenated
 * 36-char form, so building a {@link UUID} from the packed {@code (mostSigBits, leastSigBits)} pair and
 * calling {@link UUID#toString} is the whole rendering step — no hand-written hex formatting.
 *
 * <p><b>Monotonic within the same millisecond (RFC 9562 §6.2 "Monotonic Random" method).</b>
 * Two UUIDs minted in the same millisecond keep the
 * timestamp field pinned and treat the combined 74-bit {@code rand_a}/{@code rand_b} payload as a single
 * counter, incremented by one for every call landing in that millisecond — strictly increasing
 * lexicographic (and hence temporal-sort) order for same-millisecond inserts, at the cost of a small
 * {@code synchronized} critical section per call (deliberate: a shared counter is the whole point of the
 * monotonicity guarantee, so this class is stateful and thread-safe, unlike {@link
 * org.kekrop.database.core.dialect.Dialect}, which must be stateless). A wall-clock regression is folded
 * into the very same branch — the internally tracked millisecond is never allowed to move backwards — so
 * a backward clock adjustment can never mint a UUID that sorts before one already generated. Counter
 * overflow (the full 74-bit payload already at its ceiling for this millisecond — practically
 * unreachable at any real insert rate) advances the internal clock by one synthetic millisecond and
 * starts a fresh random payload, rather than silently wrapping back to zero and breaking the ordering
 * guarantee.
 *
 * <p>One instance is shared across every INSERT of the {@link CrudExecutor} that owns it (mirroring that
 * class's own "one instance per open {@code KekropDatabase}" scope) — the monotonicity counter needs
 * exactly that lifetime to mean anything.
 */
final class UuidV7Generator {

    private static final SecureRandom RANDOM = new SecureRandom();

    /** RFC 9562 version 7, occupies bits 15-12 of the packed {@code mostSigBits}. */
    private static final long VERSION_NIBBLE = 0x7L;

    /** {@code rand_a}: 12 bits, occupies bits 11-0 of {@code mostSigBits}. */
    private static final long RAND_A_MASK = 0xFFFL;

    /** {@code rand_b}: 62 bits, occupies bits 61-0 of the packed {@code leastSigBits}. */
    private static final long RAND_B_MASK = (1L << 62) - 1;

    /** RFC 9562 variant {@code 10}, occupies bits 63-62 of {@code leastSigBits}. */
    private static final long VARIANT_BITS = 0b10L << 62;

    private long lastTimestampMs = -1;
    private long randA;
    private long randB;

    /**
     * The next UUIDv7, as the canonical 36-char lowercase hyphenated string.
     *
     * @return a freshly generated UUIDv7 string
     */
    @NotNull
    String next() {
        return generate(System.currentTimeMillis()).toString();
    }

    /**
     * Generates one UUIDv7 for {@code timestampMs} — {@code synchronized} because the monotonicity
     * counter ({@link #lastTimestampMs}/{@link #randA}/{@link #randB}) is shared, mutable state across
     * every concurrent INSERT this generator's owning {@link CrudExecutor} serves.
     */
    private synchronized @NotNull UUID generate(long timestampMs) {
        if (timestampMs > lastTimestampMs) {
            lastTimestampMs = timestampMs;
            randA = RANDOM.nextLong() & RAND_A_MASK;
            randB = RANDOM.nextLong() & RAND_B_MASK;
        } else {
            // Same millisecond, or a clock regression (timestampMs <= lastTimestampMs): keep the
            // millisecond pinned at lastTimestampMs and advance the combined 74-bit rand_a/rand_b
            // payload
            // by one, treating it as a single counter (RFC 9562 §6.2 "Monotonic Random") — this is
            // also
            // what keeps a backward clock jump from ever minting a UUID that sorts before one
            // already
            // generated.
            randB = (randB + 1) & RAND_B_MASK;
            if (randB == 0) {
                // Wrapped past the 62-bit rand_b ceiling: carry into rand_a.
                randA = (randA + 1) & RAND_A_MASK;
                if (randA == 0) {
                    // Full 74-bit counter overflow, carried out of rand_a too — practically
                    // unreachable at
                    // any real insert rate. Advance the internal clock by one synthetic millisecond
                    // and
                    // start a fresh random payload rather than silently wrapping the whole value
                    // back to
                    // zero, which would break the monotonic-ordering guarantee.
                    lastTimestampMs++;
                    randA = RANDOM.nextLong() & RAND_A_MASK;
                    randB = RANDOM.nextLong() & RAND_B_MASK;
                }
            }
        }
        long mostSigBits =
                ((lastTimestampMs & 0xFFFFFFFFFFFFL) << 16) | (VERSION_NIBBLE << 12) | randA;
        long leastSigBits = VARIANT_BITS | randB;
        return new UUID(mostSigBits, leastSigBits);
    }
}
