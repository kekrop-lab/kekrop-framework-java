package org.kekrop.it.web;

import org.kekrop.web.PatchField;

/**
 * A JSON Merge Patch body: every member is a {@link PatchField}, so a request can leave a member out, send
 * {@code null} for it, or send a value, and the route tells the three apart.
 */
public record HeroChangesRequest(PatchField<String> name, PatchField<String> title, PatchField<Integer> level) {
}
