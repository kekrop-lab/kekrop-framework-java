package org.kekrop.web.core.document;

import org.jetbrains.annotations.NotNull;

/**
 * One raw API-document fragment — {@code name} identifies its own origin for an error message (the
 * classpath resource path in production, an arbitrary label in a {@link FragmentMerger} unit test),
 * {@code content} is its own UTF-8 JSON bytes, unparsed ({@code WEB-CORE-DOCUMENT-8}).
 *
 * @param name    an identifier naming this fragment's own origin, never {@code null}
 * @param content the fragment's own JSON bytes, UTF-8 encoded, never {@code null}
 */
record Fragment(@NotNull String name, byte @NotNull [] content) {}
