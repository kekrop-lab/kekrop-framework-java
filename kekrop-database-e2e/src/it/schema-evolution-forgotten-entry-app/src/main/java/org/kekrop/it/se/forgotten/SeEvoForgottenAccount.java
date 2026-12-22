package org.kekrop.it.se.forgotten;

import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * The build-time forgotten-entry oracle's own negative fixture. The sealed {@code
 * v1.yaml} beside this class (produced for real, offline, via {@code mvn kekrop:seal-schema-changes})
 * declares a {@code status} column; this class has since renamed it to {@code state} with NO covering
 * change-log entry in {@code current.yaml} (deliberately left empty) — {@code ForgottenEntryOracle}
 * must fail THIS build at {@code process-classes}, naming the suggested {@code
 * rename-column} entry text, exactly the "forgotten entry" scenario own Definition of Done
 * names.
 */
@Table(name = "se_evo_forgotten_account")
public class SeEvoForgottenAccount implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 40, notNull = true)
    private String state;

    /**
     * The no-arg constructor {@code kekropFromRow} instantiates through when hydrating a
     * row read back from the database.
     */
    public SeEvoForgottenAccount() {
    }

    public @Nullable String getState() {
        return state;
    }

    public void setState(@Nullable String state) {
        this.state = state;
    }
}
