package org.kekrop.it.outcome;

import org.kekrop.web.KekropRefusal;

/** What a slot route refuses with: a slot someone holds, or a closed venue; both are {@code 409}. */
public sealed interface SlotRefusal extends KekropRefusal permits SlotTaken, SlotClosed {
}
