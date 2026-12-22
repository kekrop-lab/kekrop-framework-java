package org.kekrop.it.web;

import org.jetbrains.annotations.Nullable;

/** A JSON request body whose every member is optional: a type mismatch is the only way to refuse it. */
public record HeroSheetRequest(@Nullable String name, @Nullable AbilityScoresRequest abilityScores) {
}
