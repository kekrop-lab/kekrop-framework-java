### DATABASE-TESTKIT-ENVIRONMENT-1 — Each value resolves independently from its named variable, then from its binding's default
- **kind:** req

`EnvironmentDatabaseProvider` takes three `Binding`s (JDBC URL, user, password; the last two may be `null`), each a variable name paired with a default. Per binding it reads the named variable and, if that is unset, uses the binding's default; if the default is absent the value is absent. A set variable wins over the default, and the three values resolve independently of one another, so the URL can come from the environment while the user comes from its default. `acquire()` returns a `ConnectionSettings` of the three results.

### DATABASE-TESTKIT-ENVIRONMENT-2 — A blank value counts as unset on both sources, the variable and the default
- **kind:** req
- **depends:** DATABASE-TESTKIT-ENVIRONMENT-1

A variable that is empty or whitespace-only falls back to the binding's default. A default that is itself blank is treated as absent, so the value resolves to nothing. A blank default is the worse mistake: it would make the provider claim availability with no database behind it. An empty string is never a usable URL, user or password, and a declared-but-empty CI variable is the common shape of this mistake.

### DATABASE-TESTKIT-ENVIRONMENT-3 — Availability is decided by the JDBC URL alone and a missing user is legitimate
- **kind:** req
- **depends:** DATABASE-TESTKIT-ENVIRONMENT-1

`isAvailable()` is `true` exactly when the URL binding resolves to a non-blank value. With no URL the provider is unavailable whatever the user and password resolve to. With a URL and no user or password it is available and `acquire()` returns `null` for the missing credentials, because credentials may live in the URL or the setup may use trust authentication.

### DATABASE-TESTKIT-ENVIRONMENT-4 — Acquiring without an available URL throws a KekropTestkitException carrying the remedy
- **kind:** req
- **depends:** DATABASE-TESTKIT-ENVIRONMENT-3

`acquire()` called when no URL resolves throws `KekropTestkitException` whose message starts "No JDBC URL is available: " followed by the provider's `remedy()`. The selector never does this (it asks `isAvailable()` first); the addressed message is for a direct caller.

### DATABASE-TESTKIT-ENVIRONMENT-5 — The remedy names only the variables that were configured
- **kind:** req
- **depends:** DATABASE-TESTKIT-ENVIRONMENT-3

`remedy()` reads "set <URL variable>" and, when a user binding exists, " (and <user variable>" plus "/<password variable>" when a password binding exists, then ")", followed by "to point at a running database, or give the testkit a default JDBC URL so it has one without the environment". A variable that was never bound is not mentioned.

### DATABASE-TESTKIT-ENVIRONMENT-6 — A Binding with a blank variable name is refused
- **kind:** req

An `EnvironmentDatabaseProvider.Binding` throws `KekropTestkitException` when its variable name is blank, with a message telling the caller to name the variable their own project uses. The default value may be `null`.

### DATABASE-TESTKIT-ENVIRONMENT-7 — The environment provider identifies itself as "environment" and owns nothing
- **kind:** req

The environment provider identifies itself as "environment", the token that names it in the selector's failure message, and owns nothing: closing it is a no-op, since the database it points at was provisioned by someone else (a manually started container, a CI service, a shared stand) and is theirs to stop.

### DATABASE-TESTKIT-ENVIRONMENT-8 — Variables are read through a caller-replaceable lookup, and a null answer means unset
- **kind:** req

`EnvironmentDatabaseProvider.EnvironmentLookup` maps a variable name to its value or `null`. The fixture's builder defaults it to `System::getenv`, and `environment(...)` replaces it, so a caller keeping settings in a properties file or a build parameter supplies its own lookup. The lookup is public because a JVM cannot modify its own process environment, so a caller needs a programmatic override.
