package org.kekrop.it.web.bad;

import org.kekrop.enum_.code.Code;

/** Deliberately broken fixture: two constants carry the same code. */
public enum Trick {

    @Code("trick")
    SLEIGHT,

    @Code("trick")
    CARD_TRICK
}
