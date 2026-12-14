package com.adelylria.ringlog.database;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/** Widens the event type CHECK without reclassifying existing controls. */
public final class V8ToV9AutocontrolMigration implements SqlTransactionalMigration {
    private static final String OLD_TYPES = "event_type IN ('RINGING', 'CONTROL', 'RECOVERY')";
    private static final String NEW_TYPES = "event_type IN ('RINGING', 'CONTROL', 'AUTOCONTROL', 'RECOVERY')";

    @Override public int fromSchema() { return 8; }
    @Override public int targetSchema() { return 9; }
    @Override public boolean rebuildsReferencedTable() { return true; }

    @Override
    public void migrate(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            String definition = eventDefinition(statement);
            if (definition.contains(NEW_TYPES)) return;
            if (!definition.contains(OLD_TYPES)) {
                throw new SQLException("No se reconoce la restricción de tipos de registro.");
            }
            try (ResultSet keys = statement.executeQuery("PRAGMA foreign_keys")) {
                if (connection.getAutoCommit() || !keys.next() || keys.getInt(1) != 0) {
                    throw new SQLException("No se puede sustituir la tabla de registros de forma segura.");
                }
            }

            // Older upgrades appended columns in a different order. Reuse the exact
            // definition so the copy preserves every column and constraint in place.
            List<String> objects = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery("""
                    SELECT sql FROM sqlite_master WHERE tbl_name = 'bird_event'
                        AND type IN ('index', 'trigger') AND sql IS NOT NULL
                    """)) {
                while (rows.next()) objects.add(rows.getString(1));
            }
            statement.execute("CREATE TABLE bird_event_v9 " + definition.replace(OLD_TYPES, NEW_TYPES));
            // Preserve the high-water mark even if the last records were deleted.
            statement.executeUpdate("""
                    INSERT INTO sqlite_sequence(name, seq)
                    SELECT 'bird_event_v9', seq FROM sqlite_sequence WHERE name = 'bird_event'
                    """);
            statement.executeUpdate("INSERT INTO bird_event_v9 SELECT * FROM bird_event");
            statement.execute("DROP TABLE bird_event");
            statement.execute("ALTER TABLE bird_event_v9 RENAME TO bird_event");
            for (String sql : objects) statement.execute(sql);
        }
    }

    private static String eventDefinition(Statement statement) throws SQLException {
        try (ResultSet row = statement.executeQuery("""
                SELECT sql FROM sqlite_master WHERE type = 'table' AND name = 'bird_event'
                """)) {
            if (!row.next()) throw new SQLException("Falta la tabla de registros.");
            String sql = row.getString(1);
            return sql.substring(sql.indexOf('('));
        }
    }
}
