package org.kekrop.database.handler.fixture;

import java.util.ArrayList;
import java.util.List;
import org.kekrop.database.BeforeInsert;
import org.kekrop.database.TableSuperclass;

/**
 * The {@code public} branch of the full override matrix. {@code
 * isGenuineHookOverride} takes the SAME code path for {@code PROTECTED} and {@code PUBLIC} (both are
 * always inherited/overridable, in-package or cross-package alike), but the {@code AccessLevel} value
 * itself was never exercised at {@code PUBLIC} anywhere in this suite until now.
 */
@TableSuperclass
public class PublicHookDonor {

    @SuppressWarnings("unused")
    public final List<String> stampLog = new ArrayList<>();

    @BeforeInsert
    public void stamp() {
        stampLog.add("donor");
    }
}
