package org.kekrop.it.se.strictmode;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.core.KekropDatabase;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * QA gap-probe: the standing end-to-end oracle for a {@code rename-table}
 * change-log entry, through the real declarative YAML + build + {@code KekropDatabase.open(...)} path —
 * the same "the entries the Task itself lists" scope the sibling sandboxes already cover for
 * {@code rename-column}/{@code change-type}/{@code add-column}, extended to the fourth declarative shape
 * the README documents ({@code kekrop-database/README.md} § "Writing an entry") but this rig had not yet
 * exercised: {@link SeEvoWidgetRenamed} maps to the table's NEW name; the pre-existing physical table
 * under the OLD name already holds rows the entry must preserve across the rename.
 */
@ExtendWith(SchemaResetExtension.class)
class SeEvoWidgetRenamedIT {

    // Pins DATABASE-E2E-EVOLUTION-14
    @Test
    void renameTableEntryPreservesRowsUnderTheNewPhysicalName(@NotNull Connection rawConnection) throws SQLException {
        String oldTable = SeEvoDatabaseConfigs.widgetLegacyPhysicalTableName();
        String newTable = SeEvoDatabaseConfigs.widgetRenamedPhysicalTableName();
        try (Statement statement = rawConnection.createStatement()) {
            statement.execute("CREATE TABLE " + oldTable + " (id bigint GENERATED ALWAYS AS IDENTITY "
                    + "PRIMARY KEY, label varchar(100) NOT NULL, version bigint)");
            statement.execute("INSERT INTO " + oldTable + " (label) VALUES ('alpha'), ('bravo')");
        }

        try (KekropDatabase ignored = KekropDatabase.open(SeEvoDatabaseConfigs.strict("se_evo_widget_renamed"))) {
            // Reconciliation ran on open(); nothing further to do here.
        }

        assertThat(tableExists(rawConnection, oldTable))
                .as("the old physical table must no longer exist after the rename").isFalse();
        assertThat(labels(rawConnection, newTable))
                .as("every pre-existing row must survive the rename under the new physical name")
                .containsExactlyInAnyOrder("alpha", "bravo");
    }

    private static boolean tableExists(@NotNull Connection connection, @NotNull String tableName) throws SQLException {
        String sql = "SELECT EXISTS (SELECT 1 FROM information_schema.tables "
                + "WHERE table_schema = 'public' AND table_name = ?)";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tableName);
            try (ResultSet resultSet = statement.executeQuery()) {
                resultSet.next();
                return resultSet.getBoolean(1);
            }
        }
    }

    private static @NotNull List<@NotNull String> labels(@NotNull Connection connection, @NotNull String tableName)
            throws SQLException {
        List<String> labels = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT label FROM " + tableName)) {
            while (resultSet.next()) {
                labels.add(resultSet.getString("label"));
            }
        }
        return labels;
    }
}
