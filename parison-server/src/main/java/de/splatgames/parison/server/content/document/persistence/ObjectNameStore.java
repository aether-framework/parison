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

package de.splatgames.parison.server.content.document.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Repository;

/**
 * Reads and writes the name index of the objects of documents stored in parts, table {@code object_name}, and which
 * documents it describes completely, table {@code object_name_indexed}.
 *
 * <p>Every row describes one object of one bucket. A row with the empty object id ({@link #MARKER}) marks a bucket
 * whose content, or one of whose objects, could not be read; a search never finds it and counts it as skipped.
 *
 * <p>A search runs with a statement timeout of {@value #SEARCH_TIMEOUT_SECONDS} seconds, so a search that the
 * database cannot answer quickly ends instead of holding a connection. Every method runs in the caller's
 * transaction. The store is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class ObjectNameStore {

    /**
     * The object id of a row that marks a bucket that could not be read in full.
     */
    public static final String MARKER = "";

    /**
     * How long the database may take for one search, in seconds.
     */
    public static final int SEARCH_TIMEOUT_SECONDS = 5;

    /**
     * The most part keys one statement names.
     */
    static final int KEYS_PER_QUERY = 500;

    /**
     * The columns of a row.
     */
    private static final String COLUMNS = "document_id, part_key, object_id, kind, layer, x, y, name, object_type, "
            + "display_name, search_text";

    /**
     * Adds a row.
     */
    private static final String INSERT = "insert into object_name (" + COLUMNS + ") values (:document, :key, :id, "
            + ":kind, :layer, :x, :y, :name, :type, :display, :text)";

    /**
     * Removes the rows of some buckets.
     */
    private static final String DELETE_KEYS = "delete from object_name where document_id = :document and part_key in "
            + "(:keys)";

    /**
     * Removes every row of a document.
     */
    private static final String DELETE_ALL = "delete from object_name where document_id = :document";

    /**
     * The rows of one kind of a document, every layer.
     */
    private static final String OF_KIND = " from object_name where document_id = :document and kind = :kind";

    /**
     * The rows of one kind of a document in some layers.
     */
    private static final String OF_LAYERS = OF_KIND + " and layer in (:layers)";

    /**
     * What a search reads of a matching row.
     */
    private static final String FOUND = "select layer, object_id, name, object_type, display_name, x, y";

    /**
     * Narrows the rows to the matching objects and orders them as the answer.
     */
    private static final String MATCHING = " and search_text like :pattern escape '!' order by layer, object_id "
            + "limit :limit";

    /**
     * Narrows the rows to the markers of buckets that could not be read in full.
     */
    private static final String MARKERS = " and object_id = ''";

    /**
     * Runs the statements.
     */
    @NotNull
    private final NamedParameterJdbcTemplate jdbc;

    /**
     * Runs the searches, with their statement timeout.
     */
    @NotNull
    private final NamedParameterJdbcTemplate searches;

    /**
     * Creates the store.
     *
     * @param jdbc runs the statements
     * @throws NullPointerException     if {@code jdbc} is {@code null}
     * @throws IllegalArgumentException if {@code jdbc} has no data source
     */
    public ObjectNameStore(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        if (!(jdbc.getJdbcOperations() instanceof final JdbcTemplate shared) || shared.getDataSource() == null) {
            throw new IllegalArgumentException("The name index needs a JDBC template with a data source");
        }
        final JdbcTemplate timed = new JdbcTemplate(Objects.requireNonNull(shared.getDataSource()));
        timed.setQueryTimeout(SEARCH_TIMEOUT_SECONDS);
        this.searches = new NamedParameterJdbcTemplate(timed);
    }

    /**
     * Returns the statement timeout of searches.
     *
     * @return the timeout in seconds
     */
    public int searchTimeoutSeconds() {
        return ((JdbcTemplate) this.searches.getJdbcOperations()).getQueryTimeout();
    }

    /**
     * Replaces the rows of some buckets of a document.
     *
     * @param documentId the document
     * @param keys       the keys of the buckets whose rows are replaced, or {@code null} to replace every row of the
     *                   document
     * @param rows       the new rows, each of one of those buckets
     * @throws NullPointerException if {@code documentId} or {@code rows} is {@code null}
     */
    public void replace(@NotNull final UUID documentId,
                        @Nullable final Collection<String> keys,
                        @NotNull final Collection<Row> rows) {
        Objects.requireNonNull(documentId, "documentId");
        if (keys == null) {
            this.jdbc.update(DELETE_ALL, new MapSqlParameterSource("document", documentId));
        } else {
            final List<String> list = List.copyOf(keys);
            for (int from = 0; from < list.size(); from += KEYS_PER_QUERY) {
                this.jdbc.update(DELETE_KEYS, new MapSqlParameterSource("document", documentId).addValue("keys",
                        list.subList(from, Math.min(list.size(), from + KEYS_PER_QUERY))));
            }
        }
        final List<SqlParameterSource> inserts = new ArrayList<>(rows.size());
        for (final Row row : rows) {
            inserts.add(new MapSqlParameterSource("document", documentId).addValue("key", row.partKey())
                    .addValue("id", row.objectId()).addValue("kind", row.kind()).addValue("layer", row.layer())
                    .addValue("x", row.x()).addValue("y", row.y()).addValue("name", row.name())
                    .addValue("type", row.type()).addValue("display", row.displayName())
                    .addValue("text", row.searchText()));
        }
        if (!inserts.isEmpty()) {
            this.jdbc.batchUpdate(INSERT, inserts.toArray(SqlParameterSource[]::new));
        }
    }

    /**
     * Returns the mark of a document's index.
     *
     * @param documentId the document
     * @return the mark, or {@code null} if the index does not describe the document completely
     * @throws NullPointerException if {@code documentId} is {@code null}
     */
    @Nullable
    public String markOf(@NotNull final UUID documentId) {
        final List<String> marks = this.jdbc.queryForList("select mark from object_name_indexed where document_id = "
                + ":document", new MapSqlParameterSource("document", Objects.requireNonNull(documentId,
                "documentId")), String.class);
        return marks.isEmpty() ? null : marks.getFirst();
    }

    /**
     * Records that the index describes a document completely.
     *
     * @param documentId the document
     * @param mark       the rules it was indexed by
     * @throws NullPointerException if an argument is {@code null}
     */
    public void mark(@NotNull final UUID documentId, @NotNull final String mark) {
        final MapSqlParameterSource parameters = new MapSqlParameterSource("document", Objects.requireNonNull(
                documentId, "documentId")).addValue("mark", Objects.requireNonNull(mark, "mark"));
        this.jdbc.update("delete from object_name_indexed where document_id = :document", parameters);
        this.jdbc.update("insert into object_name_indexed (document_id, mark) values (:document, :mark)",
                parameters);
    }

    /**
     * Finds the objects of one kind of a document whose search text matches a pattern.
     *
     * @param documentId the document
     * @param kind       the object kind
     * @param layers     the layers to search, at most {@value #KEYS_PER_QUERY} and not empty, or {@code null} for
     *                   every layer
     * @param pattern    the {@code LIKE} pattern over the folded search text, with {@code !} as escape character
     * @param limit      the most rows to read
     * @return the matching objects, by layer and then by object id
     * @throws NullPointerException if {@code documentId}, {@code kind} or {@code pattern} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Hit> search(@NotNull final UUID documentId,
                            @NotNull final String kind,
                            @Nullable final Collection<String> layers,
                            @NotNull final String pattern,
                            final int limit) {
        final MapSqlParameterSource parameters = filter(documentId, kind, layers)
                .addValue("pattern", Objects.requireNonNull(pattern, "pattern")).addValue("limit", limit);
        return List.copyOf(this.searches.query(FOUND + (layers == null ? OF_KIND : OF_LAYERS) + MATCHING,
                parameters, (result, row) -> hit(result)));
    }

    /**
     * Counts the buckets of one kind of a document that the index could not read in full.
     *
     * @param documentId the document
     * @param kind       the object kind
     * @param layers     the layers, as for {@link #search}, or {@code null} for every layer
     * @return the number of such buckets
     * @throws NullPointerException if {@code documentId} or {@code kind} is {@code null}
     */
    public int skipped(@NotNull final UUID documentId,
                       @NotNull final String kind,
                       @Nullable final Collection<String> layers) {
        final Integer count = this.searches.queryForObject("select count(*)" + (layers == null ? OF_KIND
                : OF_LAYERS) + MARKERS, filter(documentId, kind, layers), Integer.class);
        return count == null ? 0 : count;
    }

    /**
     * Builds the parameters of the document, the kind and the layers.
     *
     * @param documentId the document
     * @param kind       the object kind
     * @param layers     the layers, or {@code null} for every layer
     * @return the parameters
     */
    @NotNull
    private static MapSqlParameterSource filter(@NotNull final UUID documentId,
                                                @NotNull final String kind,
                                                @Nullable final Collection<String> layers) {
        final MapSqlParameterSource parameters = new MapSqlParameterSource("document", Objects.requireNonNull(
                documentId, "documentId")).addValue("kind", Objects.requireNonNull(kind, "kind"));
        if (layers != null) {
            if (layers.isEmpty() || layers.size() > KEYS_PER_QUERY) {
                throw new IllegalArgumentException("A search names 1 to " + KEYS_PER_QUERY + " layers");
            }
            parameters.addValue("layers", List.copyOf(layers));
        }
        return parameters;
    }

    /**
     * Reads a found object.
     *
     * @param result the result set at the row
     * @return the object
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static Hit hit(@NotNull final ResultSet result) throws SQLException {
        final double x = result.getDouble("x");
        final boolean noX = result.wasNull();
        final double y = result.getDouble("y");
        final boolean noY = result.wasNull();
        return new Hit(Objects.requireNonNull(result.getString("layer")),
                Objects.requireNonNull(result.getString("object_id")), result.getString("name"),
                result.getString("object_type"), result.getString("display_name"), noX ? 0 : x, noY ? 0 : y);
    }

    /**
     * One row of the index.
     *
     * @param partKey     the bucket's key
     * @param objectId    the object's id, or {@link #MARKER} for a bucket that could not be read in full
     * @param kind        the bucket's object kind
     * @param layer       the bucket's layer
     * @param x           the anchor's x, or {@code null} on a marker row
     * @param y           the anchor's y, or {@code null} on a marker row
     * @param name        the object's name, or {@code null}
     * @param type        the object's class, or {@code null}
     * @param displayName the object's display name, or {@code null}
     * @param searchText  the folded text a search compares, or {@code null} on a marker row
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Row(@NotNull String partKey,
                      @NotNull String objectId,
                      @NotNull String kind,
                      @NotNull String layer,
                      @Nullable Double x,
                      @Nullable Double y,
                      @Nullable String name,
                      @Nullable String type,
                      @Nullable String displayName,
                      @Nullable String searchText) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a required component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Row {
            Objects.requireNonNull(partKey, "partKey");
            Objects.requireNonNull(objectId, "objectId");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(layer, "layer");
        }

        /**
         * Returns the row that marks a bucket that could not be read in full.
         *
         * @param partKey the bucket's key
         * @param kind    the bucket's object kind
         * @param layer   the bucket's layer
         * @return the row
         */
        @NotNull
        public static Row marker(@NotNull final String partKey,
                                 @NotNull final String kind,
                                 @NotNull final String layer) {
            return new Row(partKey, MARKER, kind, layer, null, null, null, null, null, null);
        }
    }

    /**
     * One object a search found, as the index describes it.
     *
     * @param layer       the layer the object lies in
     * @param id          the object's id
     * @param name        the object's name, or {@code null}
     * @param type        the object's class, or {@code null}
     * @param displayName the object's display name, or {@code null}
     * @param x           the anchor's x
     * @param y           the anchor's y
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Hit(@NotNull String layer,
                      @NotNull String id,
                      @Nullable String name,
                      @Nullable String type,
                      @Nullable String displayName,
                      double x,
                      double y) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a required component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Hit {
            Objects.requireNonNull(layer, "layer");
            Objects.requireNonNull(id, "id");
        }
    }
}
