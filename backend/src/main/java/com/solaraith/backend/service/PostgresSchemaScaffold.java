package com.solaraith.backend.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class PostgresSchemaScaffold {
    enum Type {
        UUID("uuid"), TEXT("text"), INTEGER("integer"), BIGINT("bigint"),
        DECIMAL("numeric"), BOOLEAN("boolean"), TIMESTAMP_WITH_TIME_ZONE("timestamptz"), DATE("date");

        private final String sql;
        Type(String sql) { this.sql = sql; }
    }

    record Column(String name, Type type, boolean nullable) {}
    record ForeignKey(List<String> columns, String table, List<String> target) {}
    record Table(String name, List<Column> columns, List<String> primaryKey,
            List<List<String>> unique, List<ForeignKey> foreignKeys) {}

    private PostgresSchemaScaffold() {}

    static String render(List<Table> tables) {
        if (tables.isEmpty()) throw new IllegalArgumentException("Structured database schema must have tables.");
        var names = new LinkedHashMap<String, Table>();
        var columns = new LinkedHashMap<String, Map<String, Column>>();
        for (Table table : tables) {
            identifier(table.name());
            if (names.putIfAbsent(table.name(), table) != null) throw new IllegalArgumentException("Duplicate table.");
            var fields = new LinkedHashMap<String, Column>();
            for (Column column : table.columns()) {
                identifier(column.name());
                if (fields.putIfAbsent(column.name(), column) != null || column.type() == null) {
                    throw new IllegalArgumentException("Duplicate or untyped column.");
                }
            }
            if (fields.isEmpty()) throw new IllegalArgumentException("Table needs typed columns.");
            columns.put(table.name(), fields);
            checkKeys(fields, table.primaryKey());
            if (table.primaryKey().stream().anyMatch(name -> fields.get(name).nullable())) {
                throw new IllegalArgumentException("Primary-key columns must declare non-nullability.");
            }
            table.unique().forEach(key -> checkKeys(fields, key));
        }

        var result = new StringBuilder();
        for (Table table : tables) {
            var definitions = new ArrayList<String>();
            table.columns().forEach(column -> definitions.add("  " + quoted(column.name()) + " " + column.type().sql
                    + (column.nullable() ? "" : " NOT NULL")));
            definitions.add("  PRIMARY KEY (" + identifiers(table.primaryKey()) + ")");
            table.unique().forEach(key -> definitions.add("  UNIQUE (" + identifiers(key) + ")"));
            result.append("CREATE TABLE ").append(quoted(table.name())).append(" (\n")
                    .append(String.join(",\n", definitions)).append("\n);\n\n");
        }
        for (Table table : tables) {
            for (ForeignKey key : table.foreignKeys()) {
                Table target = names.get(key.table());
                if (target == null || key.columns().size() != key.target().size()) {
                    throw new IllegalArgumentException("Foreign key references a missing table or mismatched arity.");
                }
                var sourceColumns = columns.get(table.name());
                var targetColumns = columns.get(target.name());
                checkKeys(sourceColumns, key.columns());
                checkKeys(targetColumns, key.target());
                if (!target.primaryKey().equals(key.target()) && !target.unique().contains(key.target())) {
                    throw new IllegalArgumentException("Foreign key must reference a declared primary or unique key.");
                }
                for (int index = 0; index < key.columns().size(); index++) {
                    if (sourceColumns.get(key.columns().get(index)).type() != targetColumns.get(key.target().get(index)).type()) {
                        throw new IllegalArgumentException("Foreign-key column types must match.");
                    }
                }
                result.append("ALTER TABLE ").append(quoted(table.name())).append(" ADD FOREIGN KEY (")
                        .append(identifiers(key.columns())).append(") REFERENCES ").append(quoted(target.name()))
                        .append(" (").append(identifiers(key.target())).append(");\n");
            }
        }
        return result.toString();
    }

    private static void checkKeys(Map<String, Column> fields, List<String> key) {
        if (key.isEmpty() || new HashSet<>(key).size() != key.size() || !fields.keySet().containsAll(key)) {
            throw new IllegalArgumentException("Constraint references duplicate or unknown columns.");
        }
    }

    private static String identifiers(List<String> names) {
        return names.stream().map(PostgresSchemaScaffold::quoted)
                .collect(java.util.stream.Collectors.joining(", "));
    }

    private static String quoted(String name) {
        return "\"" + name + "\"";
    }

    private static void identifier(String value) {
        if (value == null || !value.matches("[a-z_][a-z_0-9]{0,62}")) {
            throw new IllegalArgumentException("Invalid PostgreSQL identifier.");
        }
    }
}
