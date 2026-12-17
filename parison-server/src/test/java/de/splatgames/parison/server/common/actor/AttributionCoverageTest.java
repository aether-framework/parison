/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.parison.server.common.actor;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Set;
import java.util.stream.Stream;
import java.util.TreeMap;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Finds every place in the server's sources that writes a table with agent columns, and checks that each one writes
 * them.
 *
 * <p>The tables are read from the schema migration: every table it creates with an {@code agent_connection_id}
 * column, so a table that gains the columns later is covered without touching this test. The SQL is assembled from
 * the sources: every string literal that starts an {@code insert into} or {@code update} statement, with the
 * constants it concatenates resolved within its file and the fragments of {@link Attribution}. The rules:
 * <ul>
 *   <li>an insert into such a table names the three agent columns, and an {@code insert ... select} copies them;</li>
 *   <li>an update that writes the row's person writes the agent columns as well;</li>
 *   <li>an entity mapped to such a table maps the three columns, and every assignment of its person field is
 *       followed by the call that stamps them;</li>
 *   <li>every such table is written somewhere the scan sees, so a scan that stops finding statements fails too.</li>
 * </ul>
 * A statement that cannot be assembled fails the test rather than pass unseen.
 *
 * <p>The rules are also run against small invented sources, so a rule that stops matching fails as well.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AttributionCoverageTest {

    /**
     * The production sources of the server, relative to the module directory the tests run in.
     */
    private static final Path SOURCES = Path.of("src", "main", "java", "de", "splatgames", "parison", "server");

    /**
     * The migration that creates the schema.
     */
    private static final Path MIGRATION = Path.of("src", "main", "resources", "db", "migration",
            "V1__parison_schema.sql");

    /**
     * The class that holds the shared SQL fragments.
     */
    private static final Path FRAGMENTS = SOURCES.resolve(Path.of("common", "actor", "Attribution.java"));

    /**
     * A table the migration creates, with its column definitions up to the closing parenthesis on its own line.
     */
    private static final Pattern CREATED_TABLE = Pattern.compile(
            "^CREATE TABLE (\\w+) \\((.*?)^\\);", Pattern.CASE_INSENSITIVE | Pattern.MULTILINE | Pattern.DOTALL);

    /**
     * The agent connection column among a table's column definitions.
     */
    private static final Pattern AGENT_COLUMN = Pattern.compile("^\\s+agent_connection_id\\s",
            Pattern.CASE_INSENSITIVE | Pattern.MULTILINE);

    /**
     * A constant of type {@code String} and its initializer.
     */
    private static final Pattern CONSTANT = Pattern.compile(
            "static\\s+final\\s+String\\s+(\\w+)\\s*=\\s*((?:\"(?:[^\"\\\\]|\\\\.)*\"|[^;\"])+);");

    /**
     * One token of a string expression: a literal, a name, a plus or anything else.
     */
    private static final Pattern TOKEN = Pattern.compile(
            "\\s*(?:(\"(?:[^\"\\\\]|\\\\.)*\")|([A-Za-z_][\\w.]*)(\\s*\\()?|(\\+)|(.))", Pattern.DOTALL);

    /**
     * The start of a statement that writes, inside a string literal.
     */
    private static final Pattern WRITE_START = Pattern.compile("\"\\s*(insert\\s+into|update)\\s",
            Pattern.CASE_INSENSITIVE);

    /**
     * An insert: table, column list, rest.
     */
    private static final Pattern INSERT = Pattern.compile(
            "^\\s*insert\\s+into\\s+(\\w+)\\s*\\(([^)]*)\\)(.*)$", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    /**
     * An update: table, the assignments.
     */
    private static final Pattern UPDATE = Pattern.compile(
            "^\\s*update\\s+(\\w+)\\s+(?:\\w+\\s+)?set\\s+(.*?)(?:\\swhere\\s.*)?$",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    /**
     * An assignment of a person column in an update.
     */
    private static final Pattern PERSON_ASSIGNMENT = Pattern.compile(
            "(?:^|[\\s,.])(updated_by|user_id|author_id|created_by|updatedBy|userId|authorId|createdBy)\\s*=",
            Pattern.CASE_INSENSITIVE);

    /**
     * The table an entity maps.
     */
    private static final Pattern ENTITY_TABLE = Pattern.compile("@Table\\(name\\s*=\\s*\"(\\w+)\"");

    /**
     * An assignment of an entity's person field.
     */
    private static final Pattern ENTITY_PERSON = Pattern.compile(
            "^\\s*(\\w+)\\.(updatedBy|userId|authorId) = .*;\\s*$");

    /**
     * The three agent columns.
     */
    private static final List<String> COLUMNS = List.of("agent_connection_id", "agent_name", "agent_call_id");

    /**
     * The tables with agent columns.
     */
    private static Set<String> tables;

    /**
     * The shared fragments of {@link Attribution} by qualified name.
     */
    private static Map<String, String> fragments;

    /**
     * Reads the migration and the fragments.
     *
     * @throws IOException if a file cannot be read
     */
    @BeforeAll
    static void read() throws IOException {
        tables = new TreeSet<>();
        final Matcher matcher = CREATED_TABLE.matcher(Files.readString(MIGRATION, StandardCharsets.UTF_8));
        while (matcher.find()) {
            if (AGENT_COLUMN.matcher(matcher.group(2)).find()) {
                tables.add(matcher.group(1).toLowerCase(Locale.ROOT));
            }
        }
        fragments = new HashMap<>();
        constants(Files.readString(FRAGMENTS, StandardCharsets.UTF_8), Map.of())
                .forEach((name, value) -> fragments.put("Attribution." + name, value));
    }

    @Test
    @DisplayName("the schema gives twenty tables agent columns, the trash copies included")
    void findsTheTables() {
        assertThat(tables).hasSize(20).contains("document", "content_change", "document_part_revision",
                "document_stroke", "document_comment", "folder", "folder_deletion", "asset", "asset_revision",
                "trashed_document", "trashed_asset", "owed_following");
    }

    @Test
    @DisplayName("every statement and entity that writes a table with agent columns writes them")
    void everyWritePathWritesTheAgent() throws IOException {
        final List<String> problems = new ArrayList<>();
        final Set<String> written = new TreeSet<>();
        try (Stream<Path> files = Files.walk(SOURCES)) {
            for (final Path file : files.filter(path -> path.toString().endsWith(".java")).sorted().toList()) {
                final String name = SOURCES.relativize(file).toString().replace('\\', '/');
                final String source = Files.readString(file, StandardCharsets.UTF_8);
                problems.addAll(check(name, source, written));
            }
        }
        assertThat(problems).as("write paths that lose the agent").isEmpty();
        assertThat(written).as("tables with agent columns the scan saw written").containsAll(tables);
    }

    @Test
    @DisplayName("the rules catch an insert, a copy, an update and an entity that forget the agent")
    void rulesCatchForgottenAgents() {
        final Set<String> written = new TreeSet<>();
        assertThat(check("Bad.java", """
                class Bad {
                    private static final String COLUMNS = "id, user_id";
                    void a() { jdbc.update("insert into content_change (" + COLUMNS + ") values (:id, :user)"); }
                }
                """, written)).singleElement().asString().contains("content_change");
        assertThat(check("Copy.java", """
                class Copy {
                    void a() { jdbc.update("insert into trashed_folder (id, agent_connection_id, agent_name, "
                            + "agent_call_id) select id, null, null, null from folder"); }
                }
                """, written)).singleElement().asString().contains("does not copy");
        assertThat(check("Update.java", """
                class Update {
                    void a() { jdbc.update("update asset set name = :name, updated_by = :by where id = :id"); }
                }
                """, written)).singleElement().asString().contains("asset");
        assertThat(check("Unknown.java", """
                class Unknown {
                    void a() { jdbc.update("insert into document (" + columns() + ") values (:id)"); }
                }
                """, written)).singleElement().asString().contains("cannot be read");
        assertThat(check("Entity.java", """
                @Table(name = "folder")
                class Entity {
                    @Column(name = "agent_connection_id") private UUID a;
                    @Column(name = "agent_name") private String b;
                    @Column(name = "agent_call_id") private UUID c;
                    void a() {
                        this.updatedBy = user;
                        this.name = name;
                    }
                }
                """, written)).singleElement().asString().contains("stamp");
        assertThat(check("Good.java", """
                class Good {
                    private static final String COLUMNS = "id, user_id, " + Attribution.COLUMNS;
                    void a() { jdbc.update("insert into content_change (" + COLUMNS + ") values (:id, :user, "
                            + Attribution.VALUES + ")"); }
                    void b() { jdbc.update("update asset set updated_by = :by, " + Attribution.ASSIGN
                            + " where id = :id"); }
                    void c() { jdbc.update("insert into trashed_asset (deletion_id, " + COLUMNS + ") select :d, "
                            + COLUMNS + " from asset"); }
                }
                """, written)).isEmpty();
        assertThat(written).contains("content_change", "asset", "trashed_asset");
    }

    /**
     * Checks one source.
     *
     * @param name    the source's path, for the messages
     * @param source  the source
     * @param written collects the tables with agent columns the source writes
     * @return the problems, empty if there are none
     */
    @NotNull
    private static List<String> check(@NotNull final String name,
                                      @NotNull final String source,
                                      @NotNull final Set<String> written) {
        final List<String> problems = new ArrayList<>();
        final Map<String, String> constants = new HashMap<>(fragments);
        constants.putAll(constants(source, fragments));
        final Matcher start = WRITE_START.matcher(source);
        while (start.find()) {
            final String sql = expression(source, start.start(), constants);
            final int line = lineOf(source, start.start());
            if (sql == null) {
                if (mentionsAgentTable(source, start.start())) {
                    problems.add(name + ":" + line + ": a write to a table with agent columns cannot be read");
                }
                continue;
            }
            final Matcher insert = INSERT.matcher(sql);
            if (insert.matches()) {
                final String table = insert.group(1).toLowerCase(Locale.ROOT);
                if (!tables.contains(table)) {
                    continue;
                }
                written.add(table);
                if (!COLUMNS.stream().allMatch(column -> insert.group(2).contains(column))) {
                    problems.add(name + ":" + line + ": an insert into " + table + " does not name the agent "
                            + "columns: " + sql);
                }
                final String rest = insert.group(3);
                final int select = rest.toLowerCase(Locale.ROOT).indexOf("select ");
                if (select >= 0 && !COLUMNS.stream().allMatch(column -> rest.substring(select).contains(column))) {
                    problems.add(name + ":" + line + ": a copy into " + table + " does not copy the agent columns: "
                            + sql);
                }
                continue;
            }
            final Matcher update = UPDATE.matcher(sql);
            if (update.matches()) {
                final String table = update.group(1).toLowerCase(Locale.ROOT);
                if (tables.contains(table) && PERSON_ASSIGNMENT.matcher(update.group(2)).find()) {
                    written.add(table);
                    if (!update.group(2).contains("agent_connection_id")) {
                        problems.add(name + ":" + line + ": an update of " + table + " writes the person but not "
                                + "the agent: " + sql);
                    }
                }
            }
        }
        final Matcher entity = ENTITY_TABLE.matcher(source);
        if (entity.find() && tables.contains(entity.group(1))) {
            final String table = entity.group(1);
            written.add(table);
            for (final String column : COLUMNS) {
                if (!source.contains("@Column(name = \"" + column + "\"")) {
                    problems.add(name + ": the entity of " + table + " does not map " + column);
                }
            }
            final String[] lines = source.split("\n", -1);
            for (int index = 0; index < lines.length; index++) {
                final Matcher assignment = ENTITY_PERSON.matcher(lines[index]);
                final String stamp = assignment.matches() ? assignment.group(1) + ".attribute(" + assignment.group(1)
                        + "." + assignment.group(2) + ")" : "";
                if (assignment.matches() && (index + 1 >= lines.length || !lines[index + 1].contains(stamp))) {
                    problems.add(name + ":" + (index + 1) + ": the entity of " + table + " assigns its person "
                            + "without the stamp of the agent columns after it");
                }
            }
        }
        return problems;
    }

    /**
     * Tells whether a statement that could not be read names a table with agent columns right after its start.
     *
     * @param source the source
     * @param start  where the statement's literal starts
     * @return {@code true} if it does
     */
    private static boolean mentionsAgentTable(@NotNull final String source, final int start) {
        final Matcher table = Pattern.compile("\"\\s*(?:insert\\s+into|update)\\s+(\\w+)", Pattern.CASE_INSENSITIVE)
                .matcher(source);
        return table.find(start) && tables.contains(table.group(1).toLowerCase(Locale.ROOT));
    }

    /**
     * Collects the string constants of a source, resolving the names they concatenate.
     *
     * @param source the source
     * @param known  values of names outside the source
     * @return the constants that could be resolved, by simple name
     */
    @NotNull
    private static Map<String, String> constants(@NotNull final String source,
                                                 @NotNull final Map<String, String> known) {
        final Map<String, String> found = new TreeMap<>();
        final Map<String, String> pending = new TreeMap<>();
        final Matcher matcher = CONSTANT.matcher(source);
        while (matcher.find()) {
            pending.put(matcher.group(1), matcher.group(2));
        }
        boolean progress = true;
        while (progress && !pending.isEmpty()) {
            progress = false;
            for (final Map.Entry<String, String> entry : List.copyOf(pending.entrySet())) {
                final Map<String, String> names = new HashMap<>(known);
                names.putAll(found);
                final String value = expression(entry.getValue(), 0, names);
                if (value != null) {
                    found.put(entry.getKey(), value);
                    pending.remove(entry.getKey());
                    progress = true;
                }
            }
        }
        return found;
    }

    /**
     * Assembles the string expression that starts at an offset: literals and names joined by {@code +}.
     *
     * @param source the source
     * @param start  where the expression's first token starts
     * @param names  the values of the names it may concatenate
     * @return the value, or {@code null} if a part of it is no literal and no known name
     */
    @Nullable
    private static String expression(@NotNull final String source,
                                     final int start,
                                     @NotNull final Map<String, String> names) {
        final StringBuilder value = new StringBuilder();
        final Matcher token = TOKEN.matcher(source);
        int position = start;
        boolean expectOperand = true;
        while (token.find(position) && token.start() == position) {
            position = token.end();
            if (expectOperand) {
                if (token.group(1) != null) {
                    value.append(unquote(token.group(1)));
                } else if (token.group(2) != null && token.group(3) == null && names.containsKey(token.group(2))) {
                    value.append(names.get(token.group(2)));
                } else {
                    return null;
                }
                expectOperand = false;
            } else if (token.group(4) != null) {
                expectOperand = true;
            } else {
                break;
            }
        }
        return expectOperand ? null : value.toString();
    }

    /**
     * Reads the text of a Java string literal.
     *
     * @param literal the literal with its quotes
     * @return its text
     */
    @NotNull
    private static String unquote(@NotNull final String literal) {
        return literal.substring(1, literal.length() - 1).replace("\\\"", "\"").replace("\\\\", "\\");
    }

    /**
     * Returns the line of an offset.
     *
     * @param source the source
     * @param offset the offset
     * @return the line, from 1
     */
    private static int lineOf(@NotNull final String source, final int offset) {
        int line = 1;
        for (int index = 0; index < offset; index++) {
            if (source.charAt(index) == '\n') {
                line++;
            }
        }
        return line;
    }
}
