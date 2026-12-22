package org.kekrop.it.web.enumcode.app;

import java.util.List;

import org.jetbrains.annotations.NotNull;
import org.kekrop.it.web.enumcode.domain.Level;
import org.kekrop.it.web.enumcode.domain.Skill;

/** The JSON DTO: both enums as record components, the coded one also as a {@code List} element. */
public record SkillCard(@NotNull Skill skill, @NotNull Level level, @NotNull List<Skill> extras) {
}
