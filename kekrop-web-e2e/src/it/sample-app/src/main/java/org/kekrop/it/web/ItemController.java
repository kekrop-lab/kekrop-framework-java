package org.kekrop.it.web;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.jetbrains.annotations.NotNull;
import org.kekrop.paging.KekropPage;
import org.kekrop.web.Body;
import org.kekrop.web.Get;
import org.kekrop.web.KekropNotFoundException;
import org.kekrop.web.Post;
import org.kekrop.web.Response;
import org.kekrop.web.ResponseCookie;
import org.kekrop.web.Route;
import org.kekrop.web.Status;

/**
 * The main item-routing controller: proves path/query/header/cookie group binding, a JSON
 * body in and out, {@code Response<T>} headers and an outbound cookie, an exception mapped to its own
 * {@code @StatusCode} (RFC 7807 error body), and — carrying both {@code @Get} and {@code @Post} — the
 * two-verbs-one-controller shape. additionally proves the machine-readable
 * {@code code}/{@code errors} half of end to end: a consumer exception's own {@code
 * @ErrorCode} and a MULTI-violation list ({@link #rejectPassword}, the headline example),
 * and a genuinely unmapped exception that still carries violations, proving the {@code 500} path never
 * leaks them ({@link #create}'s own {@code "boom"} sentinel, {@link UnmappedViolationCarryingException}).
 * Rework round 2, once fixed the {@code kekrop-web-handler} exception-hierarchy-walk defect
 * that previously blocked both, additionally proves: the status-derived fallback for an exception with
 * no {@code @ErrorCode} anywhere in its hierarchy ({@link #blocked}, {@link BlockedItemNameException});
 * and two different {@code 409} exceptions on the same route distinguishable by {@code code} ({@link
 * #create}'s own {@code "reserved"} sentinel, {@link ReservedItemNameException}, declared alongside
 * {@link DuplicateItemNameException}) — see WEB-E2E-SAMPLE-24.
 * {@link #page} additionally proves {@code PageQuery}'s own "extension" usage
 * form, its generated {@code 422} validity check, and the {@code KekropPage<ItemResponse>} -&gt; {@code
 * ItemResponsePage} OpenAPI schema (the naming rule), end to end against a real generated
 * dispatcher — see WEB-E2E-SAMPLE-1 and the following facts for the scenario list.
 *
 * <p>Every handler method is {@code static}: a controller is a routing table, never instantiated.
 */
@Route("/items")
public final class ItemController {

    /**
     * The fixture rows {@link #page} paginates over — three, so a default {@code size=25} request
     * returns all of them on page 0 while a {@code page=1} request returns none, the empty-page scenario
     * that the paging suite checks.
     */
    private static final @NotNull List<ItemResponse> PAGED_ITEMS = List.of(
            new ItemResponse(1, "item-1"), new ItemResponse(2, "item-2"), new ItemResponse(3, "item-3"));

    /**
     * Bumped exactly once per successful {@link #page} invocation. A {@code page}/{@code size} validity
     * violation is refused entirely inside the generated dispatcher, before this method is ever reached
     * — this counter is how the IT suite proves that, rather
     * than merely inferring it from the response status.
     */
    public static final @NotNull AtomicInteger PAGE_ROUTE_INVOCATIONS = new AtomicInteger();

    private ItemController() {
    }

    /**
     * {@code GET /items/{id}}: a path-group-bound route, JSON out. {@code id == 0} is the deliberate
     * "unknown item" sentinel, proving an exception's own {@code @StatusCode} maps to its response.
     *
     * <p>{@code KekropNotFoundException} is declared in {@code throws} even though it is unchecked —
     * {@code DispatcherGenerator} maps a thrown exception to its own {@code @StatusCode} only via the
     * method's own build-time-read {@code throws} clause (never by inspecting the opaque method body),
     * per this generator's own javadoc.
     */
    @Get("/{id}")
    public static @NotNull Item get(@NotNull IdPath id) throws KekropNotFoundException {
        long value = id.id();
        if (value == 0) {
            throw new KekropNotFoundException("No item with id " + value + ".");
        }
        return new Item(value, "item-" + value);
    }

    /**
     * {@code GET /items}: a query-group-bound route (mandatory-with-default {@code limit}, optional
     * {@code filter}) returning a JSON array.
     */
    @Get
    public static @NotNull List<Item> list(@NotNull ItemQuery query) {
        String suffix = query.filter() == null ? "" : "-" + query.filter();
        return List.of(new Item(1, "item-1" + suffix), new Item(2, "item-2" + suffix)).subList(0, query.limit() < 2 ? 1 : 2);
    }

    /**
     * {@code GET /items/{id}/echo}: binds all four parameter sources (path, query, header, cookie) in
     * one request.
     */
    @Get("/{id}/echo")
    public static @NotNull EchoResult echo(@NotNull IdPath id, @NotNull ItemQuery query,
                                            @NotNull EchoHeaders headers, @NotNull EchoCookies cookies) {
        return new EchoResult(id.id(), query.filter(), query.limit(), headers.echo(), cookies.session());
    }

    /**
     * {@code POST /items}: a JSON body in, a {@code Response<Item>} out — proves a repeated header and
     * an outbound cookie (secure defaults) both survive, and the declared {@code @Status(201)}. {@code
     * DuplicateItemNameException} and {@code ReservedItemNameException} are both declared in {@code
     * throws} for the identical reason {@link #get} declares {@code KekropNotFoundException} — an
     * unchecked exception still needs the build-time-read {@code throws} clause for {@code
     * DispatcherGenerator} to map it. Declaring TWO throwables here proves
     * that (two different {@code 409}s on one route, distinguishable by {@code code}) — a shape that
     * previously crashed real codegen until it was fixed.
     *
     * <p>{@code name == "duplicate"} is the deliberate "already exists" sentinel, proving {@link
     * DuplicateItemNameException}'s own {@code @ErrorCode} and violation list end to end —
     * mirroring {@link #get}'s own {@code id == 0} sentinel for the {@code 404} path. {@code name ==
     * "reserved"} is its sibling sentinel for {@link ReservedItemNameException}'s own, DIFFERENT {@code
     * @ErrorCode}, proving the two {@code 409} exceptions are distinguishable on this same route.
     *
     * <p>{@code name == "boom"} throws {@link UnmappedViolationCarryingException} — deliberately NOT declared in {@code throws}, since the whole point of that
     * fixture is being genuinely unmapped, so it falls through to {@code kekrop-web-core}'s own generic
     * {@code 500} path. An undeclared throwable never joins this route's own build-time throwable set,
     * so it is safe to add here alongside the two declared throwables above.
     */
    @Post
    @Status(201)
    public static @NotNull Response<Item> create(@NotNull @Body ItemRequest body)
            throws DuplicateItemNameException, ReservedItemNameException {
        String name = body.name();
        if ("duplicate".equals(name)) {
            throw new DuplicateItemNameException(name);
        }
        if ("reserved".equals(name)) {
            throw new ReservedItemNameException(name);
        }
        if ("boom".equals(name)) {
            throw new UnmappedViolationCarryingException("internal secret that must never reach the client");
        }
        Item created = new Item(42, name);
        return Response.of(created)
                .header("X-Created-Id", String.valueOf(created.id()))
                .cookie(ResponseCookie.builder("session", "created-42").build());
    }

    /**
     * {@code POST /items/passwords}: a dedicated route existing solely to prove {@link
     * PasswordRejectedException}'s own {@code @ErrorCode} and TWO-violation list end to end — kept off {@link #create}'s own
     * {@code throws} clause since this fixture's whole point is a MULTI-violation list, a different
     * scenario from the 2+-throwables shape {@link #create} itself now proves. Unconditionally rejects.
     */
    @Post("/passwords")
    public static @NotNull Item rejectPassword(@NotNull @Body ItemRequest body) throws PasswordRejectedException {
        throw new PasswordRejectedException();
    }

    /**
     * {@code POST /items/blocked}: a dedicated route existing solely to prove the status-derived
     * fallback code for an exception with no {@code @ErrorCode} anywhere in its hierarchy — kept off {@link #create}'s own {@code
     * throws} clause so this fallback-resolution scenario is never entangled with the catch-ordering
     * scenario {@link #create} itself now proves. Unconditionally rejects.
     */
    @Post("/blocked")
    public static @NotNull Item blocked(@NotNull @Body ItemRequest body) throws BlockedItemNameException {
        throw new BlockedItemNameException();
    }

    /**
     * {@code GET /items/paged}: {@code ItemListQuery} (a consumer group {@code extends PageQuery}, the
     * "extension" usage form) bound and paginated over {@link #PAGED_ITEMS}, returning a real
     * {@code KekropPage<ItemResponse>} built in this route. A {@code page}/{@code
     * size} that fails {@code PageQuery}'s own validity check never reaches this method at all — the
     * generated dispatcher answers {@code 422} directly — so {@link #PAGE_ROUTE_INVOCATIONS}
     * is the IT suite's own proof this method was never entered on that path.
     */
    @Get("/paged")
    public static @NotNull KekropPage<ItemResponse> page(@NotNull ItemListQuery query) {
        PAGE_ROUTE_INVOCATIONS.incrementAndGet();
        int from = Math.min(query.page() * query.size(), PAGED_ITEMS.size());
        int to = Math.min(from + query.size(), PAGED_ITEMS.size());
        return new KekropPage<>(PAGED_ITEMS.subList(from, to), PAGED_ITEMS.size());
    }
}
