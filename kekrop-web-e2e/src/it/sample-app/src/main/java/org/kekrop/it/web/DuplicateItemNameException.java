package org.kekrop.it.web;

import java.io.Serial;
import java.util.List;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.ErrorCode;
import org.kekrop.web.KekropViolation;
import org.kekrop.web.KekropWebException;
import org.kekrop.web.StatusCode;

/**
 * A consumer-declared exception proving the whole chain end to end against a real generated
 * dispatcher: its own {@code @ErrorCode} (closer than any inherited one would be) and a
 * fixed violation list, both carried unchanged from {@link KekropWebException#errors()} into the real
 * HTTP response body. Thrown by {@link ItemController#create} for the deliberate {@code "duplicate"}
 * sentinel item name — mirroring {@link ItemController#get}'s own {@code id == 0} sentinel for the
 * {@code 404} path.
 */
@StatusCode(409)
@ErrorCode("DUPLICATE_ITEM_NAME")
public final class DuplicateItemNameException extends KekropWebException {

    @Serial
    private static final long serialVersionUID = 1L;

    DuplicateItemNameException(@NotNull String name) {
        super("An item named \"" + name + "\" already exists.", List.of(KekropViolation.of("ALREADY_EXISTS", "name")));
    }
}
