/**
 * The {@code kekrop-web} boxed feature's user-facing api module ({@code WEB-STRUCTURE-1}): the
 * whole public surface a controller author compiles
 * against — routing ({@link org.kekrop.web.Route @Route}, the seven verb annotations), parameter
 * groups ({@link org.kekrop.web.PathGroup @PathGroup}/{@link org.kekrop.web.QueryGroup @QueryGroup}/
 * {@link org.kekrop.web.HeaderGroup @HeaderGroup}/{@link org.kekrop.web.CookieGroup @CookieGroup}),
 * member-level binding ({@link org.kekrop.web.Query @Query}/{@link org.kekrop.web.Header @Header}/
 * {@link org.kekrop.web.Cookie @Cookie}/{@link org.kekrop.web.Body @Body}/
 * {@link org.kekrop.web.ClientIp @ClientIp}), status mapping ({@link org.kekrop.web.Status @Status}/
 * {@link org.kekrop.web.StatusCode @StatusCode}), generated-documentation prose ({@link
 * org.kekrop.web.Doc @Doc}/{@link org.kekrop.web.Example @Example}), the small contract types both
 * the generated dispatcher and the runtime rely on ({@link org.kekrop.web.Response}, {@link
 * org.kekrop.web.ResponseCookie}, {@link org.kekrop.web.UploadedFile}, {@link
 * org.kekrop.web.DownloadFile}), the ready-made exceptions, and the {@link
 * org.kekrop.web.Interceptor} SPI, and the WebSocket half's own annotation surface ({@link
 * org.kekrop.web.Socket @Socket}, {@link org.kekrop.web.OnOpen @OnOpen}/{@link
 * org.kekrop.web.OnMessage @OnMessage}/{@link org.kekrop.web.OnClose @OnClose}, {@link
 * org.kekrop.web.ToSender @ToSender}/{@link org.kekrop.web.ToAddress @ToAddress}).
 *
 * <p>No logic lands here — only the contract. No routing, no JSON, no HTTP server: everything a user
 * writes against lives here, and {@code kekrop-web-handler} reads it at build time to generate the
 * dispatcher {@code kekrop-web-core}'s runtime calls ({@code WEB-STRUCTURE-2}).
 */
package org.kekrop.web;
