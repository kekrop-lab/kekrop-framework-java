package org.kekrop.database.handler.fixture;

import java.util.ArrayList;
import java.util.List;
import org.kekrop.database.BeforeUpdate;
import org.kekrop.database.TableSuperclass;

/**
 * "the no-suppression argument for {@code @BeforeUpdate} holds in
 * practice, not merely by construction": this donor's own {@code @BeforeUpdate} hook is deliberately
 * named {@code onUpdate} — the EXACT SAME method name {@code SameNameBeforeUpdateEntity#onUpdate(SameNameBeforeUpdateEntity)} uses ({@code private}, inaccessible from here). {@code
 * buildKekropHookGlue} is never handed the override-suppression
 * flag for {@code @BeforeUpdate} (always {@code false}, per its own Javadoc: two classes' own
 * {@code @BeforeUpdate} hooks can never share a descriptor, since each one's sole parameter is always
 * typed to ITS OWN declaring class). A name collision alone must never suppress either side — both must
 * fire, base first.
 */
@TableSuperclass
public class SameNameBeforeUpdateDonor {

    @SuppressWarnings("unused")
    final List<String> updateLog = new ArrayList<>();

    @BeforeUpdate
    private void onUpdate(SameNameBeforeUpdateDonor old) {
        updateLog.add("donor");
    }
}
