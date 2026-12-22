package org.kekrop.web;

import org.jetbrains.annotations.NotNull;

/**
 * A refusal a route returns instead of throwing ({@code WEB-REFUSAL-1}): a typed non-2xx answer carried by
 * {@link Outcome#refuse(KekropRefusal)}. A consumer's refusal is a record implementing this interface,
 * directly or through its own sealed interface, annotated with {@link StatusCode @StatusCode} and
 * {@link ErrorCode @ErrorCode} like a thrown exception class ({@code WEB-REFUSAL-2}). The record components
 * become the extra members of the problem body.
 *
 * <p>This interface carries neither annotation; they sit on each refusal type. It cannot require a record,
 * so the build rejects any other implementing type used as the refusal of an {@code Outcome}
 * ({@code WEB-HANDLER-OUTCOME-2}). Because {@code detail} is a member of the problem body itself, no record
 * component may be named {@code detail} ({@code WEB-HANDLER-OUTCOME-8}): the record implements
 * {@link #detail()} as an explicit method.
 */
public interface KekropRefusal {

    /**
     * The problem {@code detail} text of this refusal: its own text, never taken from an annotation, so that
     * each refusal says what went wrong for this request. Read when the body is built.
     *
     * @return the detail text, never {@code null} or blank; a {@code null} or blank value is a defect of the
     *         route and answers the generic {@code 500}
     */
    @NotNull
    String detail();
}
