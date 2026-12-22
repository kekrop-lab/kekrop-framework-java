### WEB-CORE-PROXY-1 — With no trusted proxy configured the client address is always the socket peer and no scheme is resolved
- **kind:** req

`web.trusted-proxies` (the member `trustedProxies`) is a comma-separated list of IPv4 and IPv6 addresses and CIDR ranges and is empty by default. A `TrustedProxyResolver` built from the empty list trusts no address, so `resolve(...)` returns the socket peer address and a `null` scheme and ignores every forwarding header. A socket peer that is not itself trusted gets the same result under any configuration.

### WEB-CORE-PROXY-2 — A trusted-proxy entry is validated when the configuration is built and a bad entry names itself
- **kind:** req

`TrustedProxyResolver.validate(list)` and the resolver's constructor parse every entry as one IPv4 or IPv6 literal, optionally followed by `/<prefix>` (0 to 32 for IPv4, 0 to 128 for IPv6); an entry that is not an address, a prefix that is not an integer, or a prefix out of range for the address family throws `KekropWebCoreException` `trusted-proxy entry '<entry>' is not a valid IP address or CIDR (IPv4/IPv6).` with the cause attached. `KekropWebConfig`'s constructor calls the same parsing, so the failure surfaces at startup naming the entry.

### WEB-CORE-PROXY-3 — A trusted peer's forwarding header is walked right to left and the first untrusted address is the client
- **kind:** req

For a trusted peer `resolve(peer, forwarded, xForwardedFor, xForwardedProto)` uses `Forwarded` (RFC 7239) whenever it is present at all, never combined with `X-Forwarded-For`, and otherwise `X-Forwarded-For`. The chosen header's address values are walked right to left, skipping every trusted address; the first untrusted one is the client; if every value is trusted the leftmost is used. A header that is present but does not parse into a clean address list (an empty list, a value that is not an IPv4 or IPv6 literal, an obfuscated or `unknown` node identifier, a malformed `Forwarded` element) falls back to the socket peer wholesale, with no scheme: never a partial guess.

### WEB-CORE-PROXY-4 — The effective scheme comes from the hop closest to the server and only from a trusted peer, independently of any address value
- **kind:** req
- **depends:** WEB-CORE-CORS-9

The scheme is the `proto` parameter of the last `Forwarded` element when `Forwarded` is present (and then `X-Forwarded-Proto` is not read), otherwise the last comma-separated value of `X-Forwarded-Proto`; it is `null` when the peer is untrusted, when none was declared, or when the chosen address header was malformed. It is never conditioned on an address-forwarding value also being present: a trusted peer sending a bare `X-Forwarded-Proto`, or a `Forwarded` whose elements carry `proto=` but no `for=` at all, still gets its scheme honoured, with the client address left at the socket peer.

### WEB-CORE-PROXY-5 — Forwarded elements are parsed case-insensitively with optional quoting and bracketed or ported node identifiers
- **kind:** req
- **depends:** WEB-CORE-PROXY-3

Elements are separated by commas and parameters by semicolons; parameter names are case-insensitive and a value may be double-quoted. A `for` value may be a bracketed IPv6 literal (anything after the closing bracket, such as a port, is ignored), an address with exactly one colon (the port is stripped) or a bare literal. If some elements carry `for` and others do not, the header does not parse into a clean list and the peer address is used wholesale (WEB-CORE-PROXY-3).

### WEB-CORE-PROXY-6 — X-Forwarded-Host is never read
- **kind:** req

Host spoofing is its own risk and out of scope. Neither the resolver's signature nor the handlers pass the header.

### WEB-CORE-PROXY-7 — Every instance of a repeated forwarding header is combined, never just the first
- **kind:** req
- **depends:** WEB-CORE-REQUEST-11

`RequestDispatchHandler` and `SocketDispatchHandler` read `Forwarded`, `X-Forwarded-For` and `X-Forwarded-Proto` through a small `combinedHeaderValue` helper built on `HttpFields#getCSV(name, false)`, which flattens every field instance into one ordered comma-separated list per RFC 7230's list grammar (a comma inside a quoted `for="..."` is not a separator), joined back with `, ` before it reaches `resolve`. A client sending the header twice, a forged instance plus whatever the trusted proxy genuinely appended, would otherwise have its forged instance read as the only one, a silent partial guess failing open. The helper is duplicated in the two handlers, the same small-helper call as WEB-CORE-REQUEST-11.

### WEB-CORE-PROXY-8 — LiteralAddress parses only literal IPv4 and IPv6 text and never performs a DNS lookup
- **kind:** req

It never calls `InetAddress#getByName`, which falls back to a real DNS lookup for anything it cannot parse as a literal: a bad entry or a malformed header value must fail fast and locally, never trigger a network call at startup validation or request handling. The accepted character set is ASCII only: a digit is `0-9`, a hexadecimal digit is `0-9a-fA-F`, and no Unicode digit (Arabic-Indic, fullwidth) or fullwidth letter is accepted. IPv4 is exactly four dot-separated octets of one to three ASCII digits with value up to 255 and no leading zero except the single digit `0` (an octet such as `01` is rejected). IPv6 is colon-separated groups of one to four ASCII hexadecimal digits with no sign (`+1` and `-0` are rejected), at most one `::` that stands for at least one group, and an optional `%zone` suffix that is ignored. Any other text is not a literal and parses to `null`. The IPv4-mapped textual form (`::ffff:192.0.2.1`) is not supported and is unparseable.

### WEB-CORE-PROXY-9 — A proxy range matches an address of the same family whose leading prefix bits equal the network's
- **kind:** req

`isTrusted(address)` is `false` for text that is not a literal address and never matches across address families; a single address entry is a range with the full prefix length.

### WEB-CORE-PROXY-10 — Jetty's ForwardedRequestCustomizer is not used because it applies a forwarded header unconditionally
- **kind:** info

The system does not use Jetty's `ForwardedRequestCustomizer`: it has no trusted-peer list of its own, which is exactly the forgery risk the resolver closes. The resolver is the framework's own small class in the pure package `org.kekrop.web.core.proxy` (no Jetty type, unit-testable like `CorsPolicy`).

### WEB-CORE-PROXY-11 — The resolver is built once in prepare and the request carries the resolved values, resolved exactly once
- **kind:** info

`KekropWeb#prepare` builds one `TrustedProxyResolver` from the configured list and shares it between both handlers; nothing is rebuilt per request or handshake. `remoteAddress()` (what a generated `@ClientIp` binding reads) returns the resolved address, and `scheme()` the resolved scheme or `null`; the socket half reuses the resolution already computed for the `Origin` check, never a second call.

### WEB-CORE-PROXY-13 — The Secure-cookie decision is unchanged and the resolved scheme feeds only the socket Origin check
- **kind:** info
- **depends:** WEB-CORE-DISPATCH-12, WEB-CORE-CORS-15

`Secure` is decided by the cookie's own setting and `web.secure-cookies-relaxed` only. The resolved scheme is read by `SocketOriginPolicy` (WEB-CORE-CORS-15) and nowhere else.
