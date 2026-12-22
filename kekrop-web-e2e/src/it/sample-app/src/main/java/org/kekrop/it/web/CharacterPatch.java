package org.kekrop.it.web;

import org.jetbrains.annotations.Nullable;
import org.kekrop.web.StrictBody;

/**
 * A strict JSON request body: a member it does not declare is refused instead of ignored.
 *
 * @param name the new name, absent when the patch leaves it alone
 */
@StrictBody
public record CharacterPatch(@Nullable String name) {
}
