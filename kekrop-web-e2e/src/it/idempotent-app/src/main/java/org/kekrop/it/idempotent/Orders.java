package org.kekrop.it.idempotent;

import java.util.List;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.raw.KekropRow;
import org.kekrop.web.EntityTags;
import org.kekrop.web.Response;
import org.kekrop.web.ResponseCookie;

/**
 * The one side effect of the sample routes: a row in {@code e2e_order}, written through the default
 * {@link KekropDatabase}, so it joins the transaction the idempotency store has open around the route.
 * The suites create the table before each test.
 */
final class Orders {

    static final @NotNull String TABLE = "e2e_order";

    private Orders() {
    }

    /** Inserts a row and answers it with a {@code Location} and an {@code ETag}, as a creating route does. */
    static @NotNull Response<OrderResponse> insert(@NotNull String owner, @NotNull String name) {
        List<KekropRow> rows = KekropDatabase.get().query(
                "INSERT INTO " + TABLE + " (owner, name) VALUES (?, ?) RETURNING id", owner, name);
        Long id = rows.getFirst().getLong("id");
        return Response.of(new OrderResponse(id, name))
                .header("Location", "/orders/" + id)
                .header("ETag", "\"v" + id + "\"");
    }

    /** {@link #insert} that also asks the client to store a cookie, which an idempotent route may not do. */
    static @NotNull Response<OrderResponse> insertWithCookie(@NotNull String owner, @NotNull String name) {
        return insert(owner, name).cookie(ResponseCookie.builder("session", "s-" + name).build());
    }

    /** Renames the row, answering it; the id is not checked, a missing row answers the new name with id 0. */
    static @NotNull OrderResponse rename(long id, @NotNull String name) {
        KekropDatabase.get().execute("UPDATE " + TABLE + " SET name = ? WHERE id = ?", name, id);
        return new OrderResponse(id, name);
    }

    /** The current entity tag of a row, in wire form. */
    static @NotNull String tagOf(long id, int version) {
        return "\"v" + id + "-" + version + "\"";
    }

    /**
     * Renames the row when {@code ifMatch} strongly matches its current tag and bumps its version; throws
     * {@link StaleEntityTag} (412) when it does not, or when there is no such row.
     */
    static @NotNull OrderResponse replaceIfMatch(long id, @Nullable String ifMatch, @NotNull String name)
            throws StaleEntityTag {
        List<KekropRow> rows = KekropDatabase.get().query("SELECT version FROM " + TABLE + " WHERE id = ?", id);
        if (rows.isEmpty()
                || !EntityTags.matchesStrong(ifMatch, tagOf(id, rows.getFirst().getInteger("version")))) {
            throw new StaleEntityTag("If-Match does not match the current tag of order " + id);
        }
        KekropDatabase.get().execute("UPDATE " + TABLE + " SET name = ?, version = version + 1 WHERE id = ?",
                name, id);
        return new OrderResponse(id, name);
    }
}
