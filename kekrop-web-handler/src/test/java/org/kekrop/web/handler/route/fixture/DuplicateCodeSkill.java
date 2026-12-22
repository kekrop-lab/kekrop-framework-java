package org.kekrop.web.handler.route.fixture;

import org.kekrop.enum_.code.Code;

/** Enum-code oracle fixture: two constants with one code. */
public enum DuplicateCodeSkill {
    @Code("dup")
    ATHLETICS,
    @Code("dup")
    ACROBATICS,
    PERCEPTION
}
