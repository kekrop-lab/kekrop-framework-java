package org.kekrop.database.handler.fixture;

import java.util.ArrayList;
import java.util.List;
import org.kekrop.database.BeforeInsert;
import org.kekrop.database.TableSuperclass;

/**
 * scope item 4 ("an overridden hook fires exactly once"): a donor whose own
 * {@code @BeforeInsert} hook, {@link #stamp}, is deliberately {@code protected} — non-{@code private},
 * so a subclass CAN genuinely override it (JVMS 5.4.5) — and later overridden by {@link
 * OverriddenHookEntity#stamp}, which redeclares {@code @BeforeInsert} on the SAME name and (zero-
 * argument) descriptor. {@link #overrideLog} is the shared oracle: it must record the OVERRIDE's own
 * marker exactly ONCE, never the base donor's marker and never twice.
 */
@TableSuperclass
public class OverriddenHookDonor {

    @SuppressWarnings("unused")
    final List<String> overrideLog = new ArrayList<>();

    @BeforeInsert
    protected void stamp() {
        overrideLog.add("donor");
    }
}
