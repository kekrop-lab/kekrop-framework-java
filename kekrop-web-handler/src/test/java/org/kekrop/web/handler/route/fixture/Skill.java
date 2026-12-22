package org.kekrop.web.handler.route.fixture;

import org.kekrop.enum_.code.Code;

/** Enum-code oracle fixture: two constants with a code that differs from the Java name, one without. */
public enum Skill {
    @Code("sleightOfHand")
    SLEIGHT_OF_HAND,
    @Code("skill.athletics")
    ATHLETICS,
    PERCEPTION
}
