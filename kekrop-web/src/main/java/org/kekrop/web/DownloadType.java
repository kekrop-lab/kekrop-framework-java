package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Names the media types in which a route that returns a {@link DownloadFile} answers, for the generated
 * OpenAPI document ({@code WEB-DOC-19}). The type of a download is set imperatively at run time, so the
 * build cannot derive it.
 *
 * <p><b>Where it goes.</b> On a route method (one carrying {@code @Get}, {@code @Post}, ...) whose result is
 * a {@code DownloadFile}: returned directly, or as the body of {@code Response<DownloadFile>} or
 * {@code Outcome<DownloadFile, R>}. Anywhere else the build fails. Example:
 * {@code @DownloadType({"image/jpeg", "image/png"})}.
 *
 * <p><b>Default.</b> Without the annotation the document names the single type
 * {@code application/octet-stream}. Either way the answer is described as a binary body, never as JSON.
 *
 * <p><b>Documentation only, no runtime effect.</b> The generated dispatcher never reads this annotation;
 * the {@code Content-Type} sent is always the one the returned {@code DownloadFile} names, and the two are
 * not compared. Retained at {@link RetentionPolicy#CLASS} like {@link ResponseHeader}.
 *
 * <p>Which misuse fails the build is the generator's behaviour: see {@code WEB-HANDLER-OPENAPI-27} to
 * {@code WEB-HANDLER-OPENAPI-32}.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.CLASS)
public @interface DownloadType {

    /**
     * The media types, each a well-formed {@code type/subtype} without parameters or wildcards, none a
     * duplicate of another ignoring case, at least one. Each becomes one key of the success response's
     * {@code content}, in this order.
     *
     * @return the media types of the answer
     */
    String[] value();
}
