package org.kekrop.it.idempotent;

import java.util.concurrent.TimeUnit;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Body;
import org.kekrop.web.Idempotent;
import org.kekrop.web.KekropConflictException;
import org.kekrop.web.MaxBodySize;
import org.kekrop.web.Patch;
import org.kekrop.web.Post;
import org.kekrop.web.Put;
import org.kekrop.web.Response;
import org.kekrop.web.Route;
import org.kekrop.web.Status;

/**
 * The {@code @Idempotent} routes of the sandbox. Each creates (or renames) a row in {@code e2e_order}, so a
 * suite counts rows to see whether a route ran. All are static: a controller is a routing table.
 */
@Route("/orders")
public final class OrderController {

    private OrderController() {
    }

    /** The main route: scope is the user (an interceptor value implementing {@code IdempotencyScope}), key required. */
    @Post
    @Status(201)
    @Idempotent
    public static @NotNull Response<OrderResponse> create(@Authenticated @NotNull Caller caller,
                                                          @NotNull @Body OrderRequest body) {
        return Orders.insert(caller.user(), body.name());
    }

    /** No scope-producing interceptor, so the scope is the route; the key is optional. */
    @Post("/optional")
    @Status(201)
    @Idempotent(required = false)
    public static @NotNull Response<OrderResponse> createOptional(@NotNull @Body OrderRequest body) {
        return Orders.insert("anonymous", body.name());
    }

    /** No scope-producing interceptor and a required key: two callers with one key meet one record. */
    @Post("/shared")
    @Status(201)
    @Idempotent
    public static @NotNull Response<OrderResponse> createShared(@NotNull @Body OrderRequest body) {
        return Orders.insert("anonymous", body.name());
    }

    /** The request fingerprint written out as on: a key reused with another body is refused with 422. */
    @Post("/fingerprinted")
    @Status(201)
    @Idempotent(requestFingerprint = true)
    public static @NotNull Response<OrderResponse> createFingerprinted(@NotNull @Body OrderRequest body) {
        return Orders.insert("anonymous", body.name());
    }

    /** The request fingerprint off: a repeated key replays whatever the body is, and nothing of it is stored. */
    @Post("/unfingerprinted")
    @Status(201)
    @Idempotent(requestFingerprint = false)
    public static @NotNull Response<OrderResponse> createUnfingerprinted(@NotNull @Body OrderRequest body) {
        return Orders.insert("anonymous", body.name());
    }

    /** The request fingerprint off on a multipart body, which a route with the fingerprint on cannot take. */
    @Post("/upload")
    @Status(201)
    @Idempotent(requestFingerprint = false)
    public static @NotNull Response<OrderResponse> createFromUpload(@NotNull @Body UploadForm form) {
        return Orders.insert("anonymous", form.title + ":" + form.file.fileName());
    }

    /** A one-hour keep. */
    @Post("/short")
    @Status(201)
    @Idempotent(keep = "PT1H")
    public static @NotNull Response<OrderResponse> createShort(@NotNull @Body OrderRequest body) {
        return Orders.insert("anonymous", body.name());
    }

    /** Writes the row, then fails on its first run only. */
    @Post("/flaky")
    @Status(201)
    @Idempotent
    public static @NotNull Response<OrderResponse> createFlaky(@NotNull @Body OrderRequest body) {
        Response<OrderResponse> created = Orders.insert("anonymous", body.name());
        if (Probes.FLAKY_RUNS.getAndIncrement() == 0) {
            throw new IllegalStateException("the first run fails after it wrote its row");
        }
        return created;
    }

    /** Writes the row, then throws a {@code @StatusCode(409)} exception on its first run only. */
    @Post("/conflicting")
    @Status(201)
    @Idempotent
    public static @NotNull Response<OrderResponse> createConflicting(@NotNull @Body OrderRequest body)
            throws KekropConflictException {
        Response<OrderResponse> created = Orders.insert("anonymous", body.name());
        if (Probes.CONFLICT_RUNS.getAndIncrement() == 0) {
            throw new KekropConflictException("the first run conflicts after it wrote its row");
        }
        return created;
    }

    /** Writes the row and sets a cookie, which the store refuses at run time. */
    @Post("/cookie")
    @Status(201)
    @Idempotent
    public static @NotNull Response<OrderResponse> createWithCookie(@NotNull @Body OrderRequest body) {
        return Orders.insertWithCookie("anonymous", body.name());
    }

    /** Writes the row, then holds its transaction open until the suite releases it. */
    @Post("/slow")
    @Status(201)
    @Idempotent
    public static @NotNull Response<OrderResponse> createSlow(@NotNull @Body OrderRequest body)
            throws InterruptedException {
        Response<OrderResponse> created = Orders.insert("anonymous", body.name());
        Probes.SLOW_STARTED.get().countDown();
        Probes.SLOW_RELEASE.get().await(30, TimeUnit.SECONDS);
        return created;
    }

    /** A body cap far below the default one. */
    @Post("/capped")
    @Status(201)
    @MaxBodySize(64)
    @Idempotent
    public static @NotNull Response<OrderResponse> createCapped(@NotNull @Body OrderRequest body) {
        return Orders.insert("anonymous", body.name());
    }

    /** A {@code @Patch} route, whose route id carries the path template as written. */
    @Patch("/{id}")
    @Idempotent
    public static @NotNull OrderResponse rename(@NotNull IdPath path, @NotNull @Body OrderRequest body) {
        return Orders.rename(path.id(), body.name());
    }

    /**
     * A {@code @Put} route guarded by {@code If-Match} (WEB-E2E-IDEMPOTENT-3): the body replaces the name when
     * the header matches the current tag of the row by strong comparison and bumps the tag; otherwise it throws
     * {@code 412}. The tag is {@code "v<id>-<version>"}.
     */
    @Put("/{id}")
    @Idempotent
    public static @NotNull OrderResponse replace(@NotNull IdPath path, @NotNull MatchHeaders headers,
                                                 @NotNull @Body OrderRequest body) throws StaleEntityTag {
        return Orders.replaceIfMatch(path.id(), headers.ifMatch(), body.name());
    }
}
