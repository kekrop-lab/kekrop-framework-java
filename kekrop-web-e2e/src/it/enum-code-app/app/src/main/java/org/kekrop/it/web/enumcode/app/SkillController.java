package org.kekrop.it.web.enumcode.app;

import java.util.List;

import org.jetbrains.annotations.NotNull;
import org.kekrop.it.web.enumcode.domain.Skill;
import org.kekrop.web.Body;
import org.kekrop.web.Get;
import org.kekrop.web.Post;
import org.kekrop.web.Route;

/** The routes of the sandbox; every handler echoes the Java names it bound, so a test sees what reached the method. */
@Route("/skills")
public final class SkillController {

    private SkillController() {
    }

    /** {@code POST /skills/card}: returns the bound card, so the JSON is written back by code. */
    @Post("/card")
    public static @NotNull SkillCard card(@NotNull @Body SkillCard body) {
        return body;
    }

    /** {@code GET /skills/{skill}/{level}}: echoes {@code skill:level} by Java name. */
    @Get("/{skill}/{level}")
    public static @NotNull String byPath(@NotNull SkillPath path) {
        return path.skill().name() + ":" + path.level().name();
    }

    /** {@code GET /skills}: echoes {@code skill:skills:level:preferred} by Java name, {@code -} for an absent value. */
    @Get
    public static @NotNull String search(@NotNull SkillQuery query) {
        Skill skill = query.skill();
        List<Skill> skills = query.skills();
        return (skill == null ? "-" : skill.name()) + ":" + skills.stream().map(Skill::name).toList() + ":"
                + (query.level() == null ? "-" : query.level().name()) + ":" + query.preferred().name();
    }
}
