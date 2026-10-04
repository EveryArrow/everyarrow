package com.everyarrow.eventengine.plugins.console.domain;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class DataModelDdlParser {
    private static final Pattern CREATE_TABLE_PATTERN = Pattern.compile(
            "(?is)^create\\s+table\\s+(?:if\\s+not\\s+exists\\s+)?((?:\"?[a-zA-Z0-9_]+\"?\\.)?\"?[a-zA-Z0-9_]+\"?)\\s*\\((.*)\\)\\s*(?:partition\\s+by\\s+.+)?$");
    private static final Pattern PRIMARY_KEY_PATTERN = Pattern.compile("(?is)primary\\s+key\\s*\\(([^)]+)\\)");
    private static final Pattern UNIQUE_PATTERN = Pattern.compile("(?is)unique\\s*\\(([^)]+)\\)");
    private static final Pattern FOREIGN_KEY_PATTERN = Pattern.compile(
            "(?is)(?:constraint\\s+\"?[a-zA-Z0-9_]+\"?\\s+)?foreign\\s+key\\s*\\(([^)]+)\\)\\s+references\\s+((?:\"?[a-zA-Z0-9_]+\"?\\.)?\"?[a-zA-Z0-9_]+\"?)(?:\\s*\\(([^)]+)\\))?");
    private static final Pattern INLINE_REFERENCES_PATTERN = Pattern.compile(
            "(?is)references\\s+((?:\"?[a-zA-Z0-9_]+\"?\\.)?\"?[a-zA-Z0-9_]+\"?)(?:\\s*\\(([^)]+)\\))?");
    private static final Pattern SEARCH_PATH_PATTERN = Pattern.compile(
            "(?is)^set\\s+(?:local\\s+)?search_path\\s*(?:to|=)\\s*(\"?[a-zA-Z0-9_]+\"?)");

    private DataModelDdlParser() {
    }

    public static ParseResult parse(String dialect, String ddlText) {
        String normalizedDialect = normalizeDialect(dialect);
        String defaultSchema = defaultSchema(normalizedDialect);
        List<String> statements = splitTopLevelStatements(stripComments(ddlText == null ? "" : ddlText));
        JsonArray tables = new JsonArray();
        JsonArray fieldMetadata = new JsonArray();
        List<String> errors = new ArrayList<>();
        Set<String> seenTables = new LinkedHashSet<>();
        boolean sawCreateTableLikeStatement = false;

        for (String statement : statements) {
            String trimmed = statement.trim();
            if (trimmed.isBlank()) {
                continue;
            }

            String lowerStatement = trimmed.toLowerCase(Locale.ROOT);
            Matcher searchPathMatcher = SEARCH_PATH_PATTERN.matcher(trimmed);
            if (searchPathMatcher.find()) {
                defaultSchema = normalizeIdentifier(searchPathMatcher.group(1));
                continue;
            }
            if (!lowerStatement.startsWith("create table") && !lowerStatement.startsWith("create temporary table")) {
                continue;
            }

            sawCreateTableLikeStatement = true;

            Matcher createMatcher = CREATE_TABLE_PATTERN.matcher(trimmed);
            if (!createMatcher.matches()) {
                if (!isIgnorableTopLevelStatement(trimmed)) {
                    errors.add("Could not parse CREATE TABLE statement: " + summarize(trimmed));
                }
                continue;
            }

            String rawQualifiedName = createMatcher.group(1);
            String body = createMatcher.group(2);
            QualifiedName tableName = parseQualifiedName(rawQualifiedName, defaultSchema);
            String tableKey = tableName.schema + "." + tableName.name;
            if (!seenTables.add(tableKey.toLowerCase(Locale.ROOT))) {
                errors.add("Duplicate table definition: " + tableKey);
                continue;
            }

            JsonObject table = new JsonObject();
            table.addProperty("schema", tableName.schema);
            table.addProperty("name", tableName.name);
            table.addProperty("full_name", tableKey);

            JsonArray columns = new JsonArray();
            JsonArray primaryKey = new JsonArray();
            JsonArray foreignKeys = new JsonArray();
            JsonArray uniqueConstraints = new JsonArray();
            Map<String, JsonObject> columnsByName = new LinkedHashMap<>();

            List<String> parts = splitTopLevelByComma(body);
            int position = 1;
            for (String part : parts) {
                String item = part.trim();
                if (item.isBlank()) {
                    continue;
                }

                String lower = item.toLowerCase(Locale.ROOT);
                if (lower.startsWith("primary key") || lower.startsWith("constraint ") && lower.contains(" primary key")) {
                    Matcher pkMatcher = PRIMARY_KEY_PATTERN.matcher(item);
                    if (pkMatcher.find()) {
                        for (String pkColumn : splitIdentifierList(pkMatcher.group(1))) {
                            primaryKey.add(pkColumn);
                        }
                    } else {
                        errors.add("Could not parse primary key clause for table " + tableKey + ": " + summarize(item));
                    }
                    continue;
                }

                if (lower.startsWith("foreign key") || lower.startsWith("constraint ") && lower.contains(" foreign key")) {
                    Matcher fkMatcher = FOREIGN_KEY_PATTERN.matcher(item);
                    if (fkMatcher.find()) {
                        foreignKeys.add(buildForeignKey(
                                splitIdentifierList(fkMatcher.group(1)),
                                parseQualifiedName(fkMatcher.group(2), defaultSchema),
                                fkMatcher.group(3) == null
                                        ? List.of()
                                        : splitIdentifierList(fkMatcher.group(3))));
                    } else {
                        errors.add("Could not parse foreign key clause for table " + tableKey + ": " + summarize(item));
                    }
                    continue;
                }

                if (lower.startsWith("unique") || lower.startsWith("constraint ") && lower.contains(" unique")) {
                    Matcher uniqueMatcher = UNIQUE_PATTERN.matcher(item);
                    if (uniqueMatcher.find()) {
                        addUniqueConstraint(uniqueConstraints, splitIdentifierList(uniqueMatcher.group(1)));
                    } else {
                        errors.add("Could not parse unique constraint for table "
                                + tableKey + ": " + summarize(item));
                    }
                    continue;
                }

                if (isIgnorableTableClause(lower)) {
                    continue;
                }

                JsonObject column = parseColumn(item, tableName.schema, tableName.name, position++, defaultSchema);
                String columnName = column.get("name").getAsString();
                if (columnsByName.putIfAbsent(columnName.toLowerCase(Locale.ROOT), column) != null) {
                    errors.add("Duplicate column '" + columnName + "' in table " + tableKey);
                    continue;
                }
                columns.add(column);

                JsonObject field = new JsonObject();
                field.addProperty("position", column.get("position").getAsInt());
                field.addProperty("table_schema", tableName.schema);
                field.addProperty("table_name", tableName.name);
                field.addProperty("name", columnName);
                field.addProperty("label", columnName);
                field.addProperty("type_name", column.get("type").getAsString());
                field.addProperty("nullable", column.get("nullable").getAsBoolean());
                if (column.has("default_expression")) {
                    field.addProperty("default_expression", column.get("default_expression").getAsString());
                }
                fieldMetadata.add(field);

                if (column.get("primary_key").getAsBoolean()) {
                    primaryKey.add(columnName);
                }
                if (column.get("unique").getAsBoolean()) {
                    addUniqueConstraint(uniqueConstraints, List.of(columnName));
                }

                if (column.has("references")) {
                    QualifiedName refTable = parseQualifiedName(column.getAsJsonObject("references").get("table").getAsString(), defaultSchema);
                    List<String> referenceColumns = column.getAsJsonObject("references").has("column")
                            ? List.of(column.getAsJsonObject("references").get("column").getAsString())
                            : List.of();
                    foreignKeys.add(buildForeignKey(List.of(columnName), refTable, referenceColumns));
                }
            }

            validateTable(tableKey, columnsByName, primaryKey, uniqueConstraints, foreignKeys, errors);

            table.add("columns", columns);
            table.add("primary_key", dedupeJsonArray(primaryKey));
            table.add("unique_constraints", uniqueConstraints);
            table.add("foreign_keys", foreignKeys);
            tables.add(table);
        }

        resolveImplicitReferenceColumns(tables, errors);

        JsonObject definition = new JsonObject();
        definition.addProperty("dialect", normalizedDialect);
        definition.add("tables", tables);

        if (!sawCreateTableLikeStatement) {
            errors.add("No CREATE TABLE statements were found in the supplied DDL.");
        }

        return new ParseResult(errors.isEmpty(), errors, definition, fieldMetadata);
    }

    private static void validateTable(String tableKey,
                                      Map<String, JsonObject> columnsByName,
                                      JsonArray primaryKey,
                                      JsonArray uniqueConstraints,
                                      JsonArray foreignKeys,
                                      List<String> errors) {
        for (int i = 0; i < primaryKey.size(); i++) {
            String pkColumn = primaryKey.get(i).getAsString();
            if (!columnsByName.containsKey(pkColumn.toLowerCase(Locale.ROOT))) {
                errors.add("Primary key column '" + pkColumn + "' does not exist in table " + tableKey);
            }
        }

        for (JsonElement uniqueElement : uniqueConstraints) {
            JsonArray uniqueColumns = uniqueElement.getAsJsonArray();
            for (JsonElement uniqueColumn : uniqueColumns) {
                String columnName = uniqueColumn.getAsString();
                if (!columnsByName.containsKey(columnName.toLowerCase(Locale.ROOT))) {
                    errors.add("Unique constraint column '" + columnName
                            + "' does not exist in table " + tableKey);
                }
            }
        }

        for (int i = 0; i < foreignKeys.size(); i++) {
            JsonObject fk = foreignKeys.get(i).getAsJsonObject();
            JsonArray columns = fk.getAsJsonArray("columns");
            for (int j = 0; j < columns.size(); j++) {
                String fkColumn = columns.get(j).getAsString();
                if (!columnsByName.containsKey(fkColumn.toLowerCase(Locale.ROOT))) {
                    errors.add("Foreign key column '" + fkColumn + "' does not exist in table " + tableKey);
                }
            }
        }
    }

    private static void resolveImplicitReferenceColumns(JsonArray tables, List<String> errors) {
        Map<String, JsonObject> tablesByName = new LinkedHashMap<>();
        for (JsonElement tableElement : tables) {
            JsonObject table = tableElement.getAsJsonObject();
            tablesByName.put(
                    (table.get("schema").getAsString() + "." + table.get("name").getAsString())
                            .toLowerCase(Locale.ROOT),
                    table);
        }

        for (JsonElement tableElement : tables) {
            JsonObject table = tableElement.getAsJsonObject();
            for (JsonElement foreignKeyElement : table.getAsJsonArray("foreign_keys")) {
                JsonObject references = foreignKeyElement.getAsJsonObject().getAsJsonObject("references");
                if (!references.getAsJsonArray("columns").isEmpty()) {
                    continue;
                }

                String targetKey = (references.get("schema").getAsString() + "."
                        + references.get("table").getAsString()).toLowerCase(Locale.ROOT);
                JsonObject target = tablesByName.get(targetKey);
                if (target == null || target.getAsJsonArray("primary_key").isEmpty()) {
                    errors.add("Could not infer referenced primary key for " + targetKey);
                    continue;
                }
                references.add("columns", target.getAsJsonArray("primary_key").deepCopy());
            }
        }
    }

    private static JsonObject parseColumn(String item,
                                          String schema,
                                          String table,
                                          int position,
                                          String defaultSchema) {
        int firstSpace = findFirstWhitespaceOutsideParens(item);
        if (firstSpace < 0) {
            throw new IllegalArgumentException("Could not parse column definition: " + item);
        }

        String rawName = item.substring(0, firstSpace).trim();
        String remainder = item.substring(firstSpace).trim();
        String lower = remainder.toLowerCase(Locale.ROOT);

        int typeEnd = findTypeBoundary(lower);
        String rawType = typeEnd >= 0 ? remainder.substring(0, typeEnd).trim() : remainder.trim();

        JsonObject column = new JsonObject();
        column.addProperty("schema", schema);
        column.addProperty("table", table);
        column.addProperty("position", position);
        column.addProperty("name", normalizeIdentifier(rawName));
        column.addProperty("type", rawType);
        boolean isPrimaryKey = lower.contains("primary key");
        boolean isUnique = indexOfOutsideParens(lower, " unique") >= 0;
        boolean isNotNull = lower.contains("not null") || isPrimaryKey;
        column.addProperty("nullable", !isNotNull);
        column.addProperty("primary_key", isPrimaryKey);
        column.addProperty("unique", isUnique);
        String defaultExpression = parseDefaultExpression(remainder, lower);
        if (defaultExpression != null) {
            column.addProperty("default_expression", defaultExpression);
        }

        Matcher referenceMatcher = INLINE_REFERENCES_PATTERN.matcher(remainder);
        if (referenceMatcher.find()) {
            JsonObject references = new JsonObject();
            QualifiedName refTable = parseQualifiedName(referenceMatcher.group(1), defaultSchema);
            references.addProperty("table", refTable.schema + "." + refTable.name);
            if (referenceMatcher.group(2) != null) {
                references.addProperty("column", normalizeIdentifier(referenceMatcher.group(2)));
            }
            column.add("references", references);
        }

        return column;
    }

    private static String parseDefaultExpression(String remainder, String lower) {
        int marker = indexOfOutsideParens(lower, " default ");
        if (marker < 0) {
            return null;
        }

        int start = marker + " default ".length();
        int end = remainder.length();
        for (String constraint : List.of(
                "not null",
                "null",
                "primary key",
                "references",
                "constraint",
                "unique",
                "check",
                "generated",
                "collate")) {
            int boundary = indexOfClauseKeyword(lower.substring(start), constraint);
            if (boundary >= 0) {
                end = Math.min(end, start + boundary);
            }
        }

        String expression = remainder.substring(start, end).trim();
        return expression.isBlank() ? null : expression;
    }

    private static int findTypeBoundary(String lower) {
        List<String> markers = List.of(
                "not null",
                "null",
                "primary key",
                "references",
                "constraint",
                "default",
                "unique",
                "check",
                "generated",
                "collate"
        );
        int boundary = -1;
        for (String marker : markers) {
            int idx = indexOfClauseKeyword(lower, marker);
            if (idx >= 0 && (boundary < 0 || idx < boundary)) {
                boundary = idx;
            }
        }
        return boundary;
    }

    private static int indexOfClauseKeyword(String text, String keyword) {
        int depth = 0;
        boolean singleQuote = false;
        boolean doubleQuote = false;
        for (int i = 0; i <= text.length() - keyword.length(); i++) {
            char c = text.charAt(i);
            char next = i + 1 < text.length() ? text.charAt(i + 1) : '\0';
            if (c == '\'' && !doubleQuote) {
                if (singleQuote && next == '\'') {
                    i++;
                    continue;
                }
                singleQuote = !singleQuote;
            } else if (c == '"' && !singleQuote) {
                doubleQuote = !doubleQuote;
            } else if (!singleQuote && !doubleQuote && c == '(') {
                depth++;
            } else if (!singleQuote && !doubleQuote && c == ')') {
                depth = Math.max(0, depth - 1);
            }

            if (depth != 0 || singleQuote || doubleQuote || !text.regionMatches(true, i, keyword, 0, keyword.length())) {
                continue;
            }

            char before = i == 0 ? '\0' : text.charAt(i - 1);
            int afterIndex = i + keyword.length();
            char after = afterIndex >= text.length() ? '\0' : text.charAt(afterIndex);
            boolean startsClause = i == 0 || Character.isWhitespace(before);
            boolean endsKeyword = after == '\0' || Character.isWhitespace(after) || after == '(';
            if (startsClause && endsKeyword) {
                return i;
            }
        }
        return -1;
    }

    private static int indexOfOutsideParens(String text, String needle) {
        int depth = 0;
        boolean singleQuote = false;
        boolean doubleQuote = false;
        for (int i = 0; i <= text.length() - needle.length(); i++) {
            char c = text.charAt(i);
            char next = i + 1 < text.length() ? text.charAt(i + 1) : '\0';
            if (c == '\'' && !doubleQuote) {
                if (singleQuote && next == '\'') {
                    i++;
                    continue;
                }
                singleQuote = !singleQuote;
            } else if (c == '"' && !singleQuote) {
                doubleQuote = !doubleQuote;
            } else if (!singleQuote && !doubleQuote && c == '(') {
                depth++;
            } else if (!singleQuote && !doubleQuote && c == ')') {
                depth = Math.max(0, depth - 1);
            }
            if (!singleQuote && !doubleQuote && depth == 0
                    && text.regionMatches(true, i, needle, 0, needle.length())) {
                return i;
            }
        }
        return -1;
    }

    private static int findFirstWhitespaceOutsideParens(String text) {
        int depth = 0;
        boolean inQuote = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') {
                inQuote = !inQuote;
            }
            if (!inQuote) {
                if (c == '(') {
                    depth++;
                } else if (c == ')') {
                    depth = Math.max(0, depth - 1);
                } else if (depth == 0 && Character.isWhitespace(c)) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static JsonObject buildForeignKey(List<String> columns, QualifiedName referencesTable, List<String> referenceColumns) {
        JsonObject fk = new JsonObject();
        JsonArray columnsArray = new JsonArray();
        columns.forEach(columnsArray::add);
        fk.add("columns", columnsArray);

        JsonObject references = new JsonObject();
        references.addProperty("schema", referencesTable.schema);
        references.addProperty("table", referencesTable.name);
        JsonArray referenceColumnsArray = new JsonArray();
        referenceColumns.forEach(referenceColumnsArray::add);
        references.add("columns", referenceColumnsArray);
        fk.add("references", references);
        return fk;
    }

    private static JsonArray dedupeJsonArray(JsonArray source) {
        JsonArray result = new JsonArray();
        Set<String> seen = new LinkedHashSet<>();
        for (int i = 0; i < source.size(); i++) {
            String value = source.get(i).getAsString();
            if (seen.add(value.toLowerCase(Locale.ROOT))) {
                result.add(value);
            }
        }
        return result;
    }

    private static void addUniqueConstraint(JsonArray constraints, List<String> columns) {
        JsonArray candidate = new JsonArray();
        columns.forEach(candidate::add);
        String signature = candidate.toString().toLowerCase(Locale.ROOT);
        for (JsonElement existing : constraints) {
            if (existing.toString().toLowerCase(Locale.ROOT).equals(signature)) {
                return;
            }
        }
        constraints.add(candidate);
    }

    private static List<String> splitTopLevelStatements(String ddl) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int depth = 0;
        boolean singleQuote = false;
        boolean doubleQuote = false;

        for (int i = 0; i < ddl.length(); i++) {
            char c = ddl.charAt(i);
            if (c == '\'' && !doubleQuote) {
                singleQuote = !singleQuote;
            }
            if (c == '"' && !singleQuote) {
                doubleQuote = !doubleQuote;
            }
            if (!singleQuote && !doubleQuote) {
                if (c == '(') {
                    depth++;
                } else if (c == ')') {
                    depth = Math.max(0, depth - 1);
                } else if (c == ';' && depth == 0) {
                    statements.add(current.toString());
                    current.setLength(0);
                    continue;
                }
            }
            current.append(c);
        }
        if (!current.toString().trim().isBlank()) {
            statements.add(current.toString());
        }
        return statements;
    }

    private static List<String> splitTopLevelByComma(String body) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int depth = 0;
        int bracketDepth = 0;
        boolean singleQuote = false;
        boolean doubleQuote = false;

        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (c == '\'' && !doubleQuote) {
                singleQuote = !singleQuote;
            }
            if (c == '"' && !singleQuote) {
                doubleQuote = !doubleQuote;
            }
            if (!singleQuote && !doubleQuote) {
                if (c == '(') {
                    depth++;
                } else if (c == ')') {
                    depth = Math.max(0, depth - 1);
                } else if (c == '[') {
                    bracketDepth++;
                } else if (c == ']') {
                    bracketDepth = Math.max(0, bracketDepth - 1);
                } else if (c == ',' && depth == 0 && bracketDepth == 0) {
                    parts.add(current.toString());
                    current.setLength(0);
                    continue;
                }
            }
            current.append(c);
        }
        if (!current.toString().trim().isBlank()) {
            parts.add(current.toString());
        }
        return parts;
    }

    private static List<String> splitIdentifierList(String raw) {
        List<String> values = new ArrayList<>();
        for (String part : splitTopLevelByComma(raw)) {
            values.add(normalizeIdentifier(part));
        }
        return values;
    }

    private static List<String> jsonArrayToList(JsonArray array) {
        List<String> result = new ArrayList<>();
        for (int i = 0; i < array.size(); i++) {
            result.add(array.get(i).getAsString());
        }
        return result;
    }

    private static QualifiedName parseQualifiedName(String raw, String defaultSchema) {
        String cleaned = raw.trim();
        String[] pieces = cleaned.split("\\.");
        if (pieces.length == 1) {
            return new QualifiedName(defaultSchema, normalizeIdentifier(pieces[0]));
        }
        return new QualifiedName(normalizeIdentifier(pieces[0]), normalizeIdentifier(pieces[1]));
    }

    private static String normalizeIdentifier(String raw) {
        String cleaned = raw.trim();
        if (cleaned.startsWith("\"") && cleaned.endsWith("\"") && cleaned.length() >= 2) {
            cleaned = cleaned.substring(1, cleaned.length() - 1);
        }
        return cleaned.trim();
    }

    private static String normalizeDialect(String dialect) {
        if (dialect == null || dialect.isBlank()) {
            return "postgresql";
        }
        String normalized = dialect.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "postgres", "postgresql" -> "postgresql";
            case "mysql" -> "mysql";
            case "mssql", "sqlserver", "sql_server" -> "mssql";
            default -> normalized;
        };
    }

    private static String defaultSchema(String dialect) {
        return switch (normalizeDialect(dialect)) {
            case "mssql" -> "dbo";
            default -> "public";
        };
    }

    private static boolean isIgnorableTopLevelStatement(String statement) {
        String lower = statement.trim().toLowerCase(Locale.ROOT);
        return lower.startsWith("create index")
                || lower.startsWith("create unique index")
                || lower.startsWith("create extension")
                || lower.startsWith("create type")
                || lower.startsWith("create domain")
                || lower.startsWith("drop schema")
                || lower.startsWith("drop table")
                || lower.startsWith("drop type")
                || lower.startsWith("set search_path")
                || lower.startsWith("set local")
                || lower.startsWith("comment on ")
                || lower.startsWith("create or replace function")
                || lower.startsWith("create function")
                || lower.startsWith("create trigger")
                || lower.startsWith("alter table")
                || lower.startsWith("create policy")
                || lower.startsWith("create schema")
                || lower.matches("(?is)^create\\s+table\\s+.+\\s+partition\\s+of\\s+.+$")
                || lower.startsWith("import foreign schema")
                || lower.startsWith("create server")
                || lower.startsWith("create user mapping")
                || lower.startsWith("create materialized view")
                || lower.startsWith("refresh materialized view")
                || lower.startsWith("select ");
    }

    private static boolean isIgnorableTableClause(String lower) {
        return lower.startsWith("constraint ")
                || lower.startsWith("check ")
                || lower.startsWith("check(")
                || lower.startsWith("unique ")
                || lower.startsWith("exclude ");
    }

    private static String stripComments(String ddl) {
        StringBuilder result = new StringBuilder();
        boolean singleQuote = false;
        boolean doubleQuote = false;
        boolean lineComment = false;
        boolean blockComment = false;

        for (int i = 0; i < ddl.length(); i++) {
            char c = ddl.charAt(i);
            char next = i + 1 < ddl.length() ? ddl.charAt(i + 1) : '\0';

            if (lineComment) {
                if (c == '\n') {
                    lineComment = false;
                    result.append(c);
                }
                continue;
            }

            if (blockComment) {
                if (c == '*' && next == '/') {
                    blockComment = false;
                    i++;
                }
                continue;
            }

            if (!singleQuote && !doubleQuote) {
                if (c == '-' && next == '-') {
                    lineComment = true;
                    i++;
                    continue;
                }
                if (c == '/' && next == '*') {
                    blockComment = true;
                    i++;
                    continue;
                }
            }

            if (c == '\'' && !doubleQuote) {
                singleQuote = !singleQuote;
            } else if (c == '"' && !singleQuote) {
                doubleQuote = !doubleQuote;
            }

            result.append(c);
        }

        return result.toString();
    }

    private static String summarize(String statement) {
        String compact = statement.replaceAll("\\s+", " ").trim();
        return compact.length() > 120 ? compact.substring(0, 117) + "..." : compact;
    }

    public record ParseResult(boolean valid, List<String> errors, JsonObject modelDefinition, JsonArray fieldMetadata) {
    }

    private record QualifiedName(String schema, String name) {
    }
}
