package org.kekrop.it.web.enumcode.domain;

import org.kekrop.enum_.code.Code;

/** An enum with wire codes on two constants and none on the third, which therefore goes by its Java name. */
public enum Skill {

    @Code("sleightOfHand")
    SLEIGHT_OF_HAND,

    @Code("skill.athletics")
    ATHLETICS,

    STEALTH
}
