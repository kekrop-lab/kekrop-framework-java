package org.kekrop.it.web;

import java.io.Serial;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.ErrorCode;
import org.kekrop.web.KekropWebException;
import org.kekrop.web.StatusCode;

/**
 * A SECOND, differently-coded {@code 409} exception declared ALONGSIDE {@link DuplicateItemNameException}
 * in {@link ItemController#create}'s own {@code throws} clause — the 2+-declared-throwables shape,
 * proves that two different {@code 409}
 * exceptions on one route are distinguishable by {@code code}. Thrown for the deliberate {@code
 * "reserved"} sentinel, sibling to {@link ItemController#create}'s own {@code "duplicate"} sentinel.
 * Declaring 2+ throwables on one route method previously crashed real codegen with a {@code
 * NullPointerException} at {@code java.lang.Throwable} (WEB-E2E-SAMPLE-24).
 */
@StatusCode(409)
@ErrorCode("RESERVED_ITEM_NAME")
public final class ReservedItemNameException extends KekropWebException {

    @Serial
    private static final long serialVersionUID = 1L;

    ReservedItemNameException(@NotNull String name) {
        super("The item name \"" + name + "\" is reserved.");
    }
}
