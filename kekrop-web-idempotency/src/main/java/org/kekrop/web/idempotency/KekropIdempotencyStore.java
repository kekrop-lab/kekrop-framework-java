package org.kekrop.web.idempotency;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.raw.KekropRow;
import org.kekrop.database.core.schema.SchemaReconciler;
import org.kekrop.logger.KekropLogger;

/**
 * The durable Idempotency-Key store (WEB-IDEMPOTENCY-STRUCTURE-1): one framework-owned table, named the
 * database's table prefix plus {@code idempotency_key} (WEB-IDEMPOTENCY-TABLE-1), and the {@link
 * #execute} operation that claims a key, replays a stored response or runs the route and stores its
 * response, all in one joinable transaction (WEB-IDEMPOTENCY-EXECUTE-1).
 *
 * <p>The store is PostgreSQL-only: it relies on {@code INSERT ... ON CONFLICT}, the {@code uuid} type and
 * {@code lock_timeout}. It takes no lock of its own: a concurrent call waits on the unique index, which
 * the database does (WEB-IDEMPOTENCY-WAIT-1). Instances are immutable and thread-safe.
 */
public final class KekropIdempotencyStore {

    private static final KekropLogger LOG = KekropLogger.getLogger(KekropIdempotencyStore.class);

    /** SQLSTATE {@code lock_not_available}: raised when {@code lock_timeout} expires on a lock wait. */
    private static final String SQLSTATE_LOCK_NOT_AVAILABLE = "55P03";

    /**
     * The advisory-lock key serializing the table creation of several nodes starting at once: {@code
     * CREATE TABLE IF NOT EXISTS} alone can still fail on a catalog unique violation when two sessions
     * race. The value is the ASCII of "kekropid".
     */
    private static final long CREATE_TABLE_LOCK_KEY = 0x6B656B726F706964L;

    /**
     * The request fingerprint a record stores when its call carried none (WEB-IDEMPOTENCY-FINGERPRINT-9):
     * 32 zero bytes as hex, a constant not derived from the request. The column is NOT NULL, so a marker
     * stands in for NULL (FINGERPRINT-12). A call with a fingerprint treats a record holding it as matching
     * (FINGERPRINT-11).
     */
    private static final String NO_FINGERPRINT_MARKER_HEX = "00".repeat(32);

    /** A PostgreSQL identifier the store can use unquoted: at most 63 bytes. */
    private static final Pattern SAFE_IDENTIFIER = Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,62}");

    /** How many expired rows one cleanup statement deletes. */
    static final int CLEANUP_BATCH_SIZE = 1000;

    /** The last instant a {@code timestamptz} holds: the end of year 294276. */
    private static final Instant TIMESTAMPTZ_MAX =
            LocalDate.of(294276, 12, 31).atStartOfDay(ZoneOffset.UTC).toInstant();

    /**
     * The largest keep in milliseconds that multiplies into a PostgreSQL {@code interval} (microseconds in
     * a signed 64-bit integer) without overflow.
     */
    private static final long MAX_KEEP_MILLIS = Long.MAX_VALUE / 1000;

    private final @NotNull KekropDatabase database;
    private final @NotNull String table;
    private final long waitTimeoutMillis;

    private KekropIdempotencyStore(
            @NotNull KekropDatabase database, @NotNull String table, long waitTimeoutMillis) {
        this.database = database;
        this.table = table;
        this.waitTimeoutMillis = waitTimeoutMillis;
    }

    /**
     * Opens the store on the default {@link KekropDatabase}, or on the one {@code config} names
     * (WEB-IDEMPOTENCY-TABLE-5), and creates the table with its unique index when it is absent
     * (WEB-IDEMPOTENCY-TABLE-3). An existing table is used as it is; no other table is touched.
     *
     * @param config the module configuration
     * @return the store
     * @throws KekropIdempotencyException if the table name (the database's table-name prefix plus
     *                                    {@code idempotency_key}) is not a plain PostgreSQL identifier
     * @throws KekropDatabaseException    if no such database is open, or the table cannot be created
     * @throws NullPointerException       if {@code config} is {@code null}
     */
    public static @NotNull KekropIdempotencyStore open(@NotNull KekropIdempotencyConfig config) {
        Objects.requireNonNull(config, "config");
        String databaseName = config.databaseName();
        KekropDatabase database =
                databaseName == null ? KekropDatabase.get() : KekropDatabase.get(databaseName);
        String prefix = database.config().tableNamePrefix();
        String table = prefix + SchemaReconciler.IDEMPOTENCY_TABLE_LOGICAL_NAME;
        // The name goes into SQL unquoted, as the history table's does; the prefix comes from
        // operator
        // configuration, so refuse anything that is not a plain identifier instead of building SQL
        // from it.
        if (!SAFE_IDENTIFIER.matcher(table).matches()) {
            throw new KekropIdempotencyException(
                    "The idempotency table name '"
                            + table
                            + "' (the table-name-"
                            + "prefix '"
                            + prefix
                            + "' of database '"
                            + database.config().name()
                            + "' plus '"
                            + SchemaReconciler.IDEMPOTENCY_TABLE_LOGICAL_NAME
                            + "') is not a safe PostgreSQL identifier: "
                            + "it must match [A-Za-z_][A-Za-z0-9_]{0,62}.");
        }
        KekropIdempotencyStore store =
                new KekropIdempotencyStore(
                        database,
                        table,
                        Duration.ofSeconds(config.waitTimeoutSeconds()).toMillis());
        store.createTableIfAbsent();
        return store;
    }

    /**
     * Runs {@code route} at most once per (routeId, scope, key) while the record is kept, and replays its
     * response to every repeat.
     *
     * <p>Everything happens in one {@link KekropDatabase#joinableTransaction joinable transaction}: the
     * claim of the key, the route and the recording of its response commit together
     * (WEB-IDEMPOTENCY-EXECUTE-2). A committed, unexpired record is replayed and the route is not run
     * (EXECUTE-3); an expired one counts as absent and is replaced (EXECUTE-4). A concurrent call with the
     * same triple waits for the first transaction (WAIT-1, WAIT-2). Any {@link Throwable} of the route is
     * rethrown unchanged and rolls everything back, the claim included (EXECUTE-5).
     *
     * <p>The transaction is joinable so that a {@code transaction(...)} the route opens on this store's
     * database joins it and commits or rolls back with the key record (EXECUTE-6). For the same reason the
     * call must start outside any transaction of that database, ordinary or joinable: it checks {@link
     * KekropDatabase#isTransactionBound()} first and refuses before anything is claimed (EXECUTE-9).
     *
     * @param routeId the route, for example {@code "POST /orders"}
     * @param scope   whose key it is, for example the authenticated user; never part of the response
     * @param key     the client's Idempotency-Key
     * @param keep    how long the record is kept: at least 1 millisecond, and short enough that the
     *                keep-until instant is representable (a {@code timestamptz} and an {@code interval})
     * @param target  the concrete request target: the path with its resolved values and the query string,
     *                as received (WEB-IDEMPOTENCY-FINGERPRINT-1)
     * @param body    the raw request body bytes, empty when there is none
     * @param route   the route invocation, run inside the transaction; must not return {@code null}
     * @return the stored response of an earlier call with {@code replayed()} true, or the response of
     *         {@code route} with {@code replayed()} false (EXECUTE-10)
     * @throws KekropIdempotencyInProgressException if the wait for the first call outlasted the configured
     *                                              timeout (WAIT-3)
     * @throws KekropIdempotencyKeyReusedException  if a committed, unexpired record of the key has another
     *                                              request fingerprint (FINGERPRINT-3, -5); the route did not run
     * @throws KekropIdempotencyCookieException     if the response of {@code route} carries {@code Set-Cookie}
     *                                              (HEADERS-4); everything is rolled back
     * @throws KekropIdempotencyException           if {@code keep} is not representable (below 1
     *                                              millisecond or too long) or {@code route} returned
     *                                              {@code null}
     * @throws KekropDatabaseException              on a database failure, and when a transaction of any
     *                                              kind, ordinary or joinable, is already bound to the
     *                                              calling thread (WEB-IDEMPOTENCY-EXECUTE-9): the call
     *                                              cannot run inside another transaction; also when
     *                                              {@code route} returned normally after a transaction
     *                                              it opened had failed inside the joined transaction,
     *                                              which rolls everything back (EXECUTE-6)
     * @throws NullPointerException                 if any argument is {@code null}
     */
    public @NotNull IdempotentResponse execute(
            @NotNull String routeId,
            @NotNull String scope,
            @NotNull UUID key,
            @NotNull Duration keep,
            @NotNull String target,
            byte @NotNull [] body,
            @NotNull Supplier<@NotNull IdempotentResponse> route) {
        Objects.requireNonNull(routeId, "routeId");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(keep, "keep");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(route, "route");
        String fingerprint = HexFormat.of().formatHex(fingerprint(target, body));
        return executeWith(routeId, scope, key, keep, fingerprint, route);
    }

    /**
     * The form of {@link #execute(String, String, UUID, Duration, String, byte[], Supplier)} without a
     * request fingerprint (WEB-IDEMPOTENCY-FINGERPRINT-8): nothing derived from the request target or body is
     * computed or stored; the record holds the constant marker of 32 zero bytes (FINGERPRINT-9). A committed,
     * unexpired record of the same route, scope and key is replayed whatever it holds and whatever the body
     * is, and {@link KekropIdempotencyKeyReusedException} is never thrown (FINGERPRINT-10). All other
     * behaviour is that of the form with a fingerprint.
     *
     * <p>Why it exists: a body that carries a secret must not leave even a digest behind (FINGERPRINT-7).
     *
     * @param routeId the route, for example {@code "POST /orders"}
     * @param scope   whose key it is, for example the authenticated user; never part of the response
     * @param key     the client's Idempotency-Key
     * @param keep    how long the record is kept: at least 1 millisecond, and short enough that the
     *                keep-until instant is representable (a {@code timestamptz} and an {@code interval})
     * @param route   the route invocation, run inside the transaction; must not return {@code null}
     * @return the stored response of an earlier call with {@code replayed()} true, or the response of
     *         {@code route} with {@code replayed()} false (EXECUTE-10)
     * @throws KekropIdempotencyInProgressException if the wait for the first call outlasted the configured
     *                                              timeout (WAIT-3)
     * @throws KekropIdempotencyCookieException     if the response of {@code route} carries {@code Set-Cookie}
     *                                              (HEADERS-4); everything is rolled back
     * @throws KekropIdempotencyException           if {@code keep} is not representable (below 1
     *                                              millisecond or too long) or {@code route} returned
     *                                              {@code null}
     * @throws KekropDatabaseException              on a database failure, and when a transaction of any
     *                                              kind, ordinary or joinable, is already bound to the
     *                                              calling thread (WEB-IDEMPOTENCY-EXECUTE-9): the call
     *                                              cannot run inside another transaction; also when
     *                                              {@code route} returned normally after a transaction
     *                                              it opened had failed inside the joined transaction,
     *                                              which rolls everything back (EXECUTE-6)
     * @throws NullPointerException                 if any argument is {@code null}
     */
    public @NotNull IdempotentResponse execute(
            @NotNull String routeId,
            @NotNull String scope,
            @NotNull UUID key,
            @NotNull Duration keep,
            @NotNull Supplier<@NotNull IdempotentResponse> route) {
        Objects.requireNonNull(routeId, "routeId");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(keep, "keep");
        Objects.requireNonNull(route, "route");
        return executeWith(routeId, scope, key, keep, null, route);
    }

    /**
     * The shared body of both forms; a {@code null} {@code fingerprint} is the form without one. The
     * parameters and throws are those of the public forms, and {@link KekropIdempotencyKeyReusedException} is
     * thrown only for a non-{@code null} {@code fingerprint}.
     */
    private @NotNull IdempotentResponse executeWith(
            @NotNull String routeId,
            @NotNull String scope,
            @NotNull UUID key,
            @NotNull Duration keep,
            @Nullable String fingerprint,
            @NotNull Supplier<IdempotentResponse> route) {
        long keepMillis = representableKeepMillis(keep);
        // A joinableTransaction(...) nested in a joinable one would join it, so the refusal of a
        // bound
        // transaction is checked here, before anything is claimed (WEB-IDEMPOTENCY-EXECUTE-9).
        if (database.isTransactionBound()) {
            throw new KekropDatabaseException(
                    "The idempotent execute operation cannot run inside a transaction already bound to the "
                            + "calling thread, joinable or not (WEB-IDEMPOTENCY-EXECUTE-9).");
        }
        IdempotentResponse response =
                database.joinableTransaction(
                        () -> claimAndRun(routeId, scope, key, keepMillis, fingerprint, route));
        // The callback never returns null (it throws instead), so a null here is a broken
        // transaction layer.
        return Objects.requireNonNull(response, "the idempotent transaction returned no response");
    }

    /**
     * The request fingerprint (WEB-IDEMPOTENCY-FINGERPRINT-2): SHA-256 over the 8-byte big-endian length of
     * the UTF-8 target, the UTF-8 target and the body. The length prefix keeps the encoding unambiguous.
     */
    private static byte @NotNull [] fingerprint(@NotNull String target, byte @NotNull [] body) {
        byte[] targetBytes = target.getBytes(StandardCharsets.UTF_8);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(ByteBuffer.allocate(Long.BYTES).putLong(targetBytes.length).array());
            digest.update(targetBytes);
            digest.update(body);
            return digest.digest();
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 is required of every Java platform, so this cannot happen.
            throw new IllegalStateException("The platform has no SHA-256 digest.", e);
        }
    }

    /**
     * Deletes every record whose keep-until has passed and no other row (WEB-IDEMPOTENCY-CLEANUP-1), in
     * batches of {@value #CLEANUP_BATCH_SIZE} rows, each batch its own statement, until a batch deletes
     * fewer rows than that. Idempotent, so every node may run it at once (CLEANUP-3).
     *
     * @return how many rows were deleted
     * @throws KekropDatabaseException on a database failure
     */
    public int deleteExpired() {
        return deleteExpired(CLEANUP_BATCH_SIZE);
    }

    /** {@link #deleteExpired()} with an explicit batch size; the seam that lets a test use a small batch. */
    int deleteExpired(int batchSize) {
        int total = 0;
        int deleted;
        do {
            // The row identity is the unique key, so the batch is found through an index, not by
            // ctid.
            // Two guards keep a live row from ever being deleted: SKIP LOCKED passes over a row a
            // claim
            // is replacing right now (an open transaction holds it), and the outer predicate
            // repeats the
            // expiry test, so a row whose lock was taken between the batch selection and the delete
            // is
            // re-checked against its new version under READ COMMITTED and survives once it is live
            // again.
            deleted =
                    database.execute(
                            "DELETE FROM "
                                    + table
                                    + " WHERE keep_until <= clock_timestamp() "
                                    + "AND (route, scope, key) IN (SELECT route, scope, key FROM "
                                    + table
                                    + " WHERE keep_until <= clock_timestamp() LIMIT ? FOR UPDATE SKIP LOCKED)",
                            batchSize);
            total += deleted;
        } while (deleted >= batchSize);
        return total;
    }

    /**
     * The keep in milliseconds, after checking that it and the keep-until instant it implies are
     * representable.
     */
    private static long representableKeepMillis(@NotNull Duration keep) {
        long millis;
        try {
            millis = keep.toMillis();
        } catch (ArithmeticException e) {
            throw tooLongKeep(keep, e);
        }
        if (millis < 1) {
            throw new KekropIdempotencyException(
                    "The keep duration of an idempotency record must be at least "
                            + "1 millisecond, got "
                            + keep
                            + ".");
        }
        if (millis > MAX_KEEP_MILLIS) {
            throw tooLongKeep(keep, null);
        }
        boolean beyondTimestamp;
        try {
            beyondTimestamp = Instant.now().plusMillis(millis).isAfter(TIMESTAMPTZ_MAX);
        } catch (DateTimeException | ArithmeticException e) {
            throw tooLongKeep(keep, e);
        }
        if (beyondTimestamp) {
            throw tooLongKeep(keep, null);
        }
        return millis;
    }

    private static @NotNull KekropIdempotencyException tooLongKeep(
            @NotNull Duration keep, @Nullable Throwable cause) {
        return new KekropIdempotencyException(
                "The keep duration "
                        + keep
                        + " of an idempotency record is too "
                        + "long: the keep-until instant must be representable as a PostgreSQL timestamptz.",
                cause);
    }

    private @NotNull IdempotentResponse claimAndRun(
            @NotNull String routeId,
            @NotNull String scope,
            @NotNull UUID key,
            long keepMillis,
            @Nullable String fingerprint,
            @NotNull Supplier<IdempotentResponse> route) {
        boolean claimed =
                claim(
                        routeId,
                        scope,
                        key,
                        keepMillis,
                        fingerprint == null ? NO_FINGERPRINT_MARKER_HEX : fingerprint);
        if (!claimed) {
            return readStored(routeId, scope, key, fingerprint);
        }
        IdempotentResponse response = route.get();
        if (response == null) {
            // Rolls back the claim: a route with no response has nothing to replay.
            throw new KekropIdempotencyException(
                    "The route '"
                            + routeId
                            + "' returned no response; an "
                            + "idempotent route must return an IdempotentResponse.");
        }
        if (StoredHeaders.hasSetCookie(response.headers())) {
            // Replaying a cookie would hand one client's cookie to every client repeating the key,
            // and
            // dropping it would answer differently from the first call; the throw rolls back the
            // claim and
            // the route's own effect (HEADERS-4).
            LOG.error(
                    "The route '"
                            + routeId
                            + "' returned a response with Set-Cookie; an idempotent route "
                            + "must not set cookies, so the response is refused and everything rolled back.");
            throw new KekropIdempotencyCookieException(
                    "The response of route '"
                            + routeId
                            + "' carries "
                            + "Set-Cookie; a route that sets a cookie must not use the idempotency store.");
        }
        Map<String, List<String>> stored = StoredHeaders.storable(response.headers());
        StoredHeaders.requireStorable(routeId, stored);
        database.execute(
                "UPDATE "
                        + table
                        + " SET status = ?, response_body = ?, "
                        + "response_headers = ?::jsonb WHERE route = ? AND scope = ? AND key = ?",
                response.status(),
                response.body(),
                StoredHeaders.toJson(stored),
                routeId,
                scope,
                key);
        // The result is what the record holds, so a first call and its replay carry the same
        // headers.
        return new IdempotentResponse(response.status(), response.body(), stored, false);
    }

    /**
     * Inserts the (route, scope, key) row with no response yet. A conflicting row that has expired is
     * replaced in the same statement; a conflicting unexpired one is left alone and the call is a replay.
     * While another open transaction holds the conflicting insert, the statement waits on the unique index
     * until that transaction ends, for at most the configured wait (WAIT-1, WAIT-3).
     *
     * <p>Two statements: one reads the previous {@code lock_timeout} and applies the wait in the same
     * statement, the other inserts and puts the previous value back, so the route's own statements are not
     * bound by the wait (WAIT-4).
     *
     * @return {@code true} when this call owns the key and must run the route, {@code false} for a replay
     */
    private boolean claim(
            @NotNull String routeId,
            @NotNull String scope,
            @NotNull UUID key,
            long keepMillis,
            @NotNull String fingerprint) {
        // The timeout is transaction-local (set_config(..., true)), so it ends with the
        // transaction. The
        // CTE is MATERIALIZED and read before set_config runs in the lateral subquery, which fixes
        // the
        // order: the previous value is read first. In a plain select list the order is not
        // guaranteed.
        List<KekropRow> previous =
                database.query(
                        "WITH prev AS MATERIALIZED "
                                + "(SELECT current_setting('lock_timeout') AS value) "
                                + "SELECT prev.value AS value FROM prev, LATERAL (SELECT set_config('lock_timeout', ?, true)) s",
                        waitTimeoutMillis + "ms");
        String previousLockTimeout =
                Objects.requireNonNull(
                        previous.getFirst().getString("value"), "previous lock_timeout");
        List<KekropRow> result;
        try {
            // The INSERT is a data-modifying CTE and the restoring set_config sits in the outer
            // select
            // over the count of what it wrote, so the restore runs after the insert, even a waiting
            // one,
            // has finished, and in the same round-trip; on a replay the insert writes no row and
            // the
            // restore still runs.
            result =
                    database.query(
                            "WITH claimed AS (INSERT INTO "
                                    + table
                                    + " (route, scope, key, request_fingerprint, created_at, keep_until) "
                                    + "VALUES (?, ?, ?, decode(?, 'hex'), clock_timestamp(), "
                                    + "clock_timestamp() + (?::double precision * interval '1 millisecond')) "
                                    + "ON CONFLICT (route, scope, key) DO UPDATE SET status = NULL, "
                                    + "response_body = NULL, response_headers = NULL, "
                                    + "request_fingerprint = EXCLUDED.request_fingerprint, "
                                    + "created_at = EXCLUDED.created_at, keep_until = EXCLUDED.keep_until "
                                    + "WHERE "
                                    + table
                                    + ".keep_until <= EXCLUDED.created_at RETURNING 1) "
                                    + "SELECT c.written AS written, set_config('lock_timeout', ?, true) AS restored "
                                    + "FROM (SELECT count(*) AS written FROM claimed) c",
                            routeId,
                            scope,
                            key,
                            fingerprint,
                            (double) keepMillis,
                            previousLockTimeout);
        } catch (KekropDatabaseException e) {
            if (isLockTimeout(e)) {
                // The first call is still open after the whole wait: refuse; the thrown exception
                // rolls
                // this transaction back and nothing is stored for this call.
                LOG.info(
                        "Idempotency key claim for route '"
                                + routeId
                                + "' timed out after "
                                + waitTimeoutMillis
                                + " ms: the first call with the key is still in progress.");
                throw new KekropIdempotencyInProgressException(
                        "A request with the same Idempotency-Key is "
                                + "still being processed; retry later.",
                        e);
            }
            throw e;
        }
        Long written = result.getFirst().getLong("written");
        return written != null && written == 1L;
    }

    private @NotNull IdempotentResponse readStored(
            @NotNull String routeId,
            @NotNull String scope,
            @NotNull UUID key,
            @Nullable String fingerprint) {
        // The digest is compared inside the database: the row access layer has no bytea getter. A
        // record
        // holding the marker matches every fingerprint (FINGERPRINT-11); a call without a
        // fingerprint
        // compares nothing (FINGERPRINT-10), so the result is ignored for it below.
        List<KekropRow> rows =
                database.query(
                        "SELECT status, response_body, response_headers::text AS headers, "
                                + "(request_fingerprint = decode(?, 'hex') OR request_fingerprint = decode(?, 'hex')) "
                                + "AS same_request FROM "
                                + table
                                + " WHERE route = ? AND scope = ? AND key = ?",
                        fingerprint == null ? NO_FINGERPRINT_MARKER_HEX : fingerprint,
                        NO_FINGERPRINT_MARKER_HEX,
                        routeId,
                        scope,
                        key);
        if (rows.size() != 1 || rows.getFirst().getInteger("status") == null) {
            // A committed row always carries its response; anything else means the table was edited
            // by hand.
            throw new KekropIdempotencyException(
                    "The stored idempotency record of route '"
                            + routeId
                            + "' has no response; the table '"
                            + table
                            + "' was changed outside the store.");
        }
        KekropRow row = rows.getFirst();
        if (fingerprint != null && !Boolean.TRUE.equals(row.getBoolean("same_request"))) {
            // The route is not run and the row is untouched; the throw ends the transaction
            // (FINGERPRINT-3).
            throw new KekropIdempotencyKeyReusedException(
                    "The Idempotency-Key was already used with a "
                            + "different request (target or body) on route '"
                            + routeId
                            + "'.");
        }
        Integer status = row.getInteger("status");
        String headers = row.getString("headers");
        return new IdempotentResponse(
                Objects.requireNonNull(status),
                row.getString("response_body"),
                headers == null ? Map.of() : StoredHeaders.fromJson(headers),
                true);
    }

    private void createTableIfAbsent() {
        database.transaction(() -> {
            // Serializes several nodes starting at once; the lock ends with this transaction.
            database.query(
                    "SELECT pg_advisory_xact_lock(?) IS NULL AS locked", CREATE_TABLE_LOCK_KEY);
            database.execute(
                    "CREATE TABLE IF NOT EXISTS "
                            + table
                            + " ("
                            + "route text NOT NULL, "
                            + "scope text NOT NULL, "
                            + "key uuid NOT NULL, "
                            + "status integer, "
                            + "response_body text, "
                            + "response_headers jsonb, "
                            + "request_fingerprint bytea NOT NULL, "
                            + "created_at timestamptz NOT NULL, "
                            + "keep_until timestamptz NOT NULL, "
                            + "UNIQUE (route, scope, key))");
            // Lets the cleanup find expired rows without reading the whole table.
            database.execute(
                    "CREATE INDEX IF NOT EXISTS "
                            + table
                            + "_keep_until_idx ON "
                            + table
                            + " (keep_until)");
        });
    }

    /** Whether a database failure is the expiry of {@code lock_timeout}, found anywhere in its cause chain. */
    private static boolean isLockTimeout(@NotNull Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql
                    && SQLSTATE_LOCK_NOT_AVAILABLE.equals(sql.getSQLState())) {
                return true;
            }
        }
        return false;
    }
}
