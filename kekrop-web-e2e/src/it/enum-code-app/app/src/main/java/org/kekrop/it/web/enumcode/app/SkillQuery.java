package org.kekrop.it.web.enumcode.app;

import java.util.List;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.it.web.enumcode.domain.Level;
import org.kekrop.it.web.enumcode.domain.Skill;
import org.kekrop.web.Query;
import org.kekrop.web.QueryGroup;

/** Query parameters: a coded enum, a {@code List} of it, a plain enum and a default given by code. */
@QueryGroup
public interface SkillQuery {

    @Query
    @Nullable Skill skill();

    @Query
    @NotNull List<Skill> skills();

    @Query
    @Nullable Level level();

    @Query(def = "skill.athletics")
    @NotNull Skill preferred();
}
