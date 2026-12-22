package org.kekrop.it.web;

import org.jetbrains.annotations.Nullable;

/** The nested record of {@link HeroSheetRequest}: an optional integer member. */
public record AbilityScoresRequest(@Nullable Integer strength) {
}
