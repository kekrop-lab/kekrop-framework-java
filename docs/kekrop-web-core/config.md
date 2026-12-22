### WEB-CORE-CONFIG-1 — KekropWebConfig is the immutable, validated settings object of the web runtime, read by KekropWebConfigLoader
- **kind:** req
- **depends:** WEB-CORE-CONFIG-4, WEB-CORE-CONFIG-5, WEB-CORE-CONFIG-6, WEB-CORE-CONFIG-9

The web settings are read by `KekropWebConfigLoader` from the configuration source (WEB-CORE-CONFIG-9). The settings object, `KekropWebConfig` (package `org.kekrop.web.core.config`), is immutable and validated when it is created (WEB-CORE-CONFIG-4 to WEB-CORE-CONFIG-6).

### WEB-CORE-CONFIG-2 — Every member has a documented default, so an application runs with no kekrop.properties at all
- **kind:** req

The `DEFAULT_*` constants are: port `8080`; per-file upload limit 10 MiB and per-request upload limit 50 MiB; CORS allowed origins and exposed headers empty, credentials `false`, max age `3600` seconds, wildcard-with-credentials guard `false`; Secure-cookie relaxation `false`; access log enabled with level `BASIC` (`AccessLogLevel` is `BASIC` or `DETAILED`); generated API document served over HTTP `false`; document title `API` and version `unversioned`; non-multipart body cap 1 MiB; Jetty limits `minThreads 8`, `maxThreads 200`, `idleTimeoutSeconds 30`, `maxHeaderSizeBytes 8192`, `maxConnections 0` (no limit); minimum request body data rate `1024` bytes per second (`0` disables it); page-size maximum `100`; trusted proxies empty. With no property file and no environment variable `KekropWebConfigLoader.load` returns a config whose every member equals its constant. The five Jetty defaults are Jetty's own out-of-the-box values, so a consumer supplying none sees no behaviour change.

### WEB-CORE-CONFIG-3 — The page-size maximum defaults to 100 and may not be lower than 25, PageQuery's own default size
- **kind:** req
- **depends:** WEB-PAGE-3, WEB-CORE-PROBLEM-14

`pageSizeMax` follows the load-bearing-defaults rule (`DEFAULT_PAGE_SIZE_MAX` is `100`) and is read from `web.page-size-max`. The constructor rejects a value below `MIN_PAGE_SIZE_MAX` (`25`) with a `KekropWebCoreException` naming the value, because a lower maximum would make a request that omits `size` fail its own check; the minimum itself is accepted. `PageQuery` itself runs no code (WEB-PAGE-3); this member and `PageQueryValidator` (WEB-CORE-PROBLEM-14) are the runtime half.

### WEB-CORE-CONFIG-4 — The constructor rejects a bad port or upload limit with a KekropWebCoreException naming the value
- **kind:** req

`port` must be `0` (any free port) or in `1..65535`; `maxUploadSizePerFileBytes` and `maxUploadSizePerRequestBytes` must be strictly positive and the per-request limit at least the per-file limit (a request could otherwise never carry one file at the per-file limit). Validation lives in the record so a bad value never surfaces later as a Jetty or Jackson bind error.

### WEB-CORE-CONFIG-5 — The constructor rejects a negative CORS max age, a blank origin and the wildcard with credentials unless the guard flag is set
- **kind:** req

`corsMaxAgeSeconds` must not be negative; no allowed-origin entry may be `null` or blank; `*` in the allowed origins together with `corsAllowCredentials = true` is rejected unless `corsAllowWildcardWithCredentials` is `true`, because the CORS specification forbids browsers from honouring the combination. The failure message names the offending value.

### WEB-CORE-CONFIG-6 — The constructor rejects a non-positive body cap or Jetty limit, a minimum above the maximum, a negative connection limit, a negative minimum data rate and an invalid trusted proxy
- **kind:** req
- **depends:** WEB-CORE-PROXY-2

`maxBodySizeBytes`, `minThreads`, `maxThreads`, `idleTimeoutSeconds` and `maxHeaderSizeBytes` must be strictly positive; `minThreads` must not exceed `maxThreads` (equal is accepted); `maxConnections` must not be negative (`0` means unlimited); `minRequestDataRateBytesPerSecond` must not be negative (`0` disables the check); no `trustedProxies` entry may be `null` or blank and each must be a valid IPv4 or IPv6 address or CIDR range (WEB-CORE-PROXY-2). Every failure is a `KekropWebCoreException` naming the value.

### WEB-CORE-CONFIG-7 — The config holds immutable copies of its lists
- **kind:** req
- **depends:** WEB-CORE-CONFIG-1

`corsAllowedOrigins`, `corsExposedHeaders` and `trustedProxies` are held as immutable copies, so later mutation of the caller's list does not change the config.

### WEB-CORE-CONFIG-8 — Three security settings default to the safe value rather than the permissive one
- **kind:** info

`corsAllowWildcardWithCredentials` (a `*` origin with credentialed CORS is unsafe by the CORS specification's own reasoning, so the constructor rejects it unless the flag is set), `secureCookiesRelaxed` (every cookie keeps Secure unless relaxed for local development) and `apiDocumentServedOverHttp` (serving the generated API document is an explicit opt-in) all default to `false`.

### WEB-CORE-CONFIG-9 — KekropWebConfigLoader reads every web.* key from the shared config source and falls back to the default for an absent key
- **kind:** req
- **depends:** LIFECYCLE-CONFIG-1, WEB-CORE-CONFIG-15

The prefix is `web` and the keys are `port`, `max-upload-size-per-file-bytes`, `max-upload-size-per-request-bytes`, `cors-allowed-origins`, `cors-exposed-headers`, `cors-allow-credentials`, `cors-max-age-seconds`, `cors-allow-wildcard-with-credentials`, `secure-cookies-relaxed`, `access-log-enabled`, `access-log-level`, `api-document-http-enabled` (the member `apiDocumentServedOverHttp`), `api-document-title`, `api-document-version`, `max-body-size-bytes`, `min-threads`, `max-threads`, `idle-timeout-seconds`, `max-header-size-bytes`, `max-connections`, `min-request-data-rate-bytes-per-second`, `page-size-max` and `trusted-proxies`. Precedence is the config source's own (LIFECYCLE-CONFIG-1); the value forms are WEB-CORE-CONFIG-15.

### WEB-CORE-CONFIG-10 — The loader resolves against the process environment or against an explicit environment map
- **kind:** req
- **depends:** LIFECYCLE-CONFIG-13

The loader resolves the configuration against the real process environment or, through a public overload, against an explicit environment map (public because `KekropWebModule`'s environment-explicit config resolution crosses the package boundary). Neither returns an absent config: unlike a database URL, every web member has a default.

### WEB-CORE-CONFIG-11 — The module declares every web.* key it reads in a config-key descriptor whose defaults equal the DEFAULT constants
- **kind:** req
- **depends:** LIFECYCLE-DESCRIPTOR-1

`META-INF/kekrop/config-descriptor.properties` declares exactly the keys `KekropWebConfigLoader` reads, each with a non-blank type and description, a default equal to the matching `KekropWebConfig.DEFAULT_*` constant and `secret=false` (no web key is secret). The two document keys declare `API` and `unversioned`. The three list keys declare a blank default, which is legitimate; `web.access-log-level`'s default is written lower-case (`basic`) as a user types it, since the loader accepts the level case-insensitively.

### WEB-CORE-CONFIG-12 — The loader is built on KekropConfigSource and never reads Properties on its own, and emits no startup line of its own
- **kind:** info

It only maps its own `web.<key>` names (dash-separated) to a parsed value and lets the record's constructor validate it. The config source already logs the one startup-resolution line; the loader emits no second one.
### WEB-CORE-CONFIG-14 — web.api-document-title defaults to API and web.api-document-version to unversioned, and a blank value is a configuration error naming the key
- **kind:** req
- **depends:** WEB-CORE-CONFIG-2, WEB-CORE-CONFIG-9, WEB-CORE-DOCUMENT-21

`KekropWebConfig` carries the title and the version of the generated API documents (WEB-CORE-DOCUMENT-21). Key `web.api-document-title` defaults to `API`; `web.api-document-version` defaults to `unversioned`. An absent key takes the default and an override is reflected unchanged. A blank or whitespace-only value, in the constructor or from the loader, is a `KekropWebCoreException` naming the key, never silently replaced by the default. Neither value is secret.

### WEB-CORE-CONFIG-15 — The loader parses each web.* value by its form and a wrong form is a KekropWebCoreException naming the key and the raw value
- **kind:** req
- **depends:** WEB-CORE-CONFIG-9

Numbers are trimmed integers; booleans are trimmed `true` or `false` ignoring case; the access-log level is trimmed and case-insensitive; the three list keys are comma-separated, trimmed, empty tokens dropped. A wrong form throws `KekropWebCoreException` naming the key and the raw value; a value the constructor rejects propagates that rejection.

### WEB-CORE-CONFIG-16 — KekropWebConfig.builder() sets only the members a caller varies, and every unset member takes its documented default
- **kind:** req
- **depends:** WEB-CORE-CONFIG-1, WEB-CORE-CONFIG-2, WEB-CORE-CONFIG-4, WEB-CORE-CONFIG-5, WEB-CORE-CONFIG-6, WEB-CORE-CONFIG-7

`KekropWebConfig.builder()` returns a new `KekropWebConfig.Builder` with one setter per record component, named exactly like the component and returning the builder. A member never set takes its `DEFAULT_*` constant (WEB-CORE-CONFIG-2), so `builder().build()` equals a config of all documented defaults and a single setter changes only its own member. `build()` creates the record through the canonical constructor, so every validation of WEB-CORE-CONFIG-4, WEB-CORE-CONFIG-5 and WEB-CORE-CONFIG-6 applies unchanged and an invalid value fails with the same `KekropWebCoreException`, naming the value. A list setter copies its argument (WEB-CORE-CONFIG-7), so later mutation of the caller's list changes neither the builder nor a config already built. `build()` may be called more than once and each call returns an independent immutable config. The builder is not thread-safe.

### WEB-CORE-CONFIG-17 — The canonical constructor of KekropWebConfig stays public and keeps all validation
- **kind:** info
- **depends:** WEB-CORE-CONFIG-16

A record's canonical constructor cannot be less accessible than the record, so the public canonical constructor remains next to the builder (WEB-CORE-CONFIG-16) and is neither deprecated nor a second validation path: the builder delegates to it. A caller outside the validation tests of the config package builds a config through the builder, so adding a component edits only `KekropWebConfig`, its loader and its descriptor.

### WEB-CORE-CONFIG-18 — corsExposedHeaders defaults to empty and the constructor rejects a null, blank, non-token or wildcard entry naming the value
- **kind:** req
- **depends:** WEB-CORE-CONFIG-2, WEB-CORE-CONFIG-5, WEB-CORE-CONFIG-7, WEB-CORE-CONFIG-9, WEB-CORE-CONFIG-11, WEB-CORE-CONFIG-16, WEB-CORE-CORS-17

`KekropWebConfig#corsExposedHeaders()` is the list of response header names a browser script may read from a cross-origin response (WEB-CORE-CORS-17), read from key `web.cors-exposed-headers` and set by the builder setter `corsExposedHeaders` (WEB-CORE-CONFIG-16). Its default is an empty list, also declared as the blank default of the key in the config-key descriptor (WEB-CORE-CONFIG-11). The constructor rejects with a `KekropWebCoreException` naming the value every entry that is `null`, blank, not a valid HTTP field name (an RFC 9110 token) or the literal `*`. `*` is refused because it is not a wildcard on a credentialed request, so its meaning would depend on `corsAllowCredentials` (WEB-CORE-CONFIG-5).
