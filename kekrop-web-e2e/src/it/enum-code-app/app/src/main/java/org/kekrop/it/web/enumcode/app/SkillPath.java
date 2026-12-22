package org.kekrop.it.web.enumcode.app;

import org.jetbrains.annotations.NotNull;
import org.kekrop.it.web.enumcode.domain.Level;
import org.kekrop.it.web.enumcode.domain.Skill;
import org.kekrop.web.PathGroup;

/** Path parameters of {@code /skills/{skill}/{level}}: the coded enum and the plain one. */
@PathGroup
public interface SkillPath {

    @NotNull Skill skill();

    @NotNull Level level();
}
