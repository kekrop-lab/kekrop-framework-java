### WEB-CLIENTIP-1 — @ClientIp is a parameter-level marker with no members
- **kind:** req

`@ClientIp` targets only `PARAMETER`, has `RetentionPolicy.CLASS` and declares no member. A build-time handler reads it once and generates the binding code; the runtime never reads it.

### WEB-CLIENTIP-2 — By default the client address is the socket peer address, which nobody but the transport layer can forge
- **kind:** info
- **depends:** WEB-CORE-PROXY-1

With `web.trusted-proxies` empty (the default) a `@ClientIp` parameter is always the socket-level peer address and no configuration changes that. Behind a reverse proxy the real client address arrives, if at all, in `X-Forwarded-For` or the RFC 7239 `Forwarded` header, a value anybody can forge because it is ordinary client-controlled request data unless something in front of the application overwrites it. The framework never substitutes it silently.

### WEB-CLIENTIP-3 — Configuring web.trusted-proxies lets a forwarding header from a trusted peer supply the resolved client address
- **kind:** info
- **depends:** WEB-CORE-PROXY-3, WEB-CORE-PROXY-5

Only when the socket peer is itself trusted is a forwarding header consulted; an unparseable header, or a peer that is not trusted, falls back to the socket peer address unchanged, never a partial guess. The resolution rule (which header, which hop) is WEB-CORE-PROXY-3 to WEB-CORE-PROXY-5.

### WEB-CLIENTIP-4 — The annotation has no trust member: which peers are trusted is a deployment-topology fact declared once for the application
- **kind:** info

There is deliberately no per-annotation trust flag on `@ClientIp`; trust is declared once through `web.trusted-proxies`, never decided ad hoc at each annotated parameter. The deployment-topology setting lives in `kekrop-web-core`.

### WEB-CLIENTIP-5 — X-Forwarded-Proto is distrusted like any forwarded header and is honoured only from a trusted peer
- **kind:** info
- **depends:** WEB-CORE-CORS-15

The same forwarded-header distrust is applied framework-wide to `X-Forwarded-Proto`: the socket-handshake `Origin` check compares the `Origin` scheme with the forwarded scheme only when the socket peer is trusted, because the value is forgeable otherwise (WEB-CORE-CORS-15).

### WEB-CLIENTIP-6 — Naming the wrong peer as trusted lets a client spoof its own address
- **kind:** info
- **depends:** WEB-CLIENTIP-3

`web.trusted-proxies` must name only a proxy that itself overwrites, never merely appends to, the forwarding header before passing a request on; naming a peer that does not do this lets any client behind it forge whatever client address it likes.
