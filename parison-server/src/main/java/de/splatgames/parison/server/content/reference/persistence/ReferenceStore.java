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

package de.splatgames.parison.server.content.reference.persistence;

import de.splatgames.parison.module.api.reference.ReferenceKind;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Repository;

/**
 * Stores the index of references: the rows of {@code reference} and the marks of {@code reference_indexed}.
 *
 * <p>Statements are plain SQL that run on PostgreSQL and on H2 in PostgreSQL mode. Lists of ids and keys are sent in
 * pieces of {@value #PIECE}, below every driver's limit on bound parameters. The store applies no access rules; the
 * services filter what it returns by folder access.
 *
 * <p>The store is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class ReferenceStore {

    /**
     * The part key of the rows the comments on a document hold. They are written apart from the document's content,
     * so a replacement of every row of a document leaves them alone.
     */
    public static final String COMMENTS = "@comments";

    /**
     * How many ids or keys one statement binds at most.
     */
    static final int PIECE = 1000;

    /**
     * The columns of a use: the reference's target and revision with the document that holds it.
     */
    private static final String USE = "r.target_id, r.revision, d.id, d.folder_id, d.name, d.module_id, d.type_name";

    /**
     * Runs the statements.
     */
    @NotNull
    private final NamedParameterJdbcTemplate jdbc;

    /**
     * Creates the store.
     *
     * @param jdbc runs the statements
     * @throws NullPointerException if {@code jdbc} is {@code null}
     */
    public ReferenceStore(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Replaces the rows of a document, or of some of its parts, writing only the rows that changed.
     *
     * <p>Rows are compared by their place (part key and path): a place whose reference stayed is not touched, a place
     * that lost its reference or got another one is deleted, and a new or changed one is inserted. Before inserting,
     * the files the new rows point at are locked ({@link #lockFiles}), so a deletion of such a file that runs at the
     * same time either sees these rows or deletes the file before this save can use it; documents that new rows hold
     * are locked the same way ({@link #lockDocuments}).
     *
     * @param projectId  the document's project
     * @param documentId the document
     * @param partKeys   the part keys whose rows are replaced, or {@code null} for every row of the document's content,
     *                   which leaves the rows of its comments ({@value #COMMENTS}) alone
     * @param rows       the new rows; each one's part key must be among {@code partKeys} unless that is {@code null}
     * @param fileKind   the kind id of file references, whose targets are locked
     * @param holding    the kind ids of references that hold documents, whose targets are locked too
     * @return the documents the new rows hold that no row held before and that the project does not have
     */
    @NotNull
    @Unmodifiable
    public Set<UUID> replace(@NotNull final UUID projectId,
                        @NotNull final UUID documentId,
                        @Nullable final Collection<String> partKeys,
                        @NotNull final List<Row> rows,
                        @NotNull final String fileKind,
                        @NotNull final Set<String> holding) {
        return this.replaceRows(projectId, documentId, this.rowsOf(documentId, partKeys), rows, fileKind, holding);
    }

    /**
     * Replaces every row of a document's content as {@link #replace} does, but fails instead of waiting when another
     * transaction holds a file or document the new rows point at.
     *
     * @param projectId  the document's project
     * @param documentId the document
     * @param rows       the new rows
     * @param fileKind   the kind id of file references, whose targets are locked
     * @param holding    the kind ids of references that hold documents, whose targets are locked too
     * @return the documents the new rows hold that no row held before and that the project does not have
     * @throws CannotAcquireLockException if another transaction holds a target
     */
    @NotNull
    @Unmodifiable
    public Set<UUID> replaceAtOnce(@NotNull final UUID projectId,
                                   @NotNull final UUID documentId,
                                   @NotNull final List<Row> rows,
                                   @NotNull final String fileKind,
                                   @NotNull final Set<String> holding) {
        return this.replaceRows(projectId, documentId, this.rowsOf(documentId, null), rows, fileKind, holding, false);
    }

    /**
     * Replaces rows the caller has read, writing only the rows that changed, as {@link #replace} does.
     *
     * <p>For a caller that read the rows with {@link #ofContent} and holds the document's lock, so they stay what it
     * read.
     *
     * @param projectId  the document's project
     * @param documentId the document
     * @param known      every row the replaced parts have now
     * @param rows       their new rows
     * @param fileKind   the kind id of file references, whose targets are locked
     * @param holding    the kind ids of references that hold documents, whose targets are locked too
     * @return the documents the new rows hold that no row held before and that the project does not have
     */
    @NotNull
    @Unmodifiable
    public Set<UUID> replaceRows(@NotNull final UUID projectId,
                            @NotNull final UUID documentId,
                            @NotNull final List<Row> known,
                            @NotNull final List<Row> rows,
                            @NotNull final String fileKind,
                            @NotNull final Set<String> holding) {
        return this.replaceRows(projectId, documentId, known, rows, fileKind, holding, true);
    }

    /**
     * Replaces rows the caller has read.
     *
     * @param projectId  the document's project
     * @param documentId the document
     * @param known      every row the replaced parts have now
     * @param rows       their new rows
     * @param fileKind   the kind id of file references, whose targets are locked
     * @param holding    the kind ids of references that hold documents, whose targets are locked too
     * @param waiting    whether a target another transaction holds is waited for; otherwise it is a failure
     * @return the documents the new rows hold that no row held before and that the project does not have
     * @throws CannotAcquireLockException if another transaction holds a target and it is not waited for
     */
    @NotNull
    @Unmodifiable
    private Set<UUID> replaceRows(@NotNull final UUID projectId,
                                  @NotNull final UUID documentId,
                                  @NotNull final List<Row> known,
                                  @NotNull final List<Row> rows,
                                  @NotNull final String fileKind,
                                  @NotNull final Set<String> holding,
                                  final boolean waiting) {
        final Map<String, Row> before = new HashMap<>();
        for (final Row row : known) {
            before.put(place(row), row);
        }
        final List<Row> added = new ArrayList<>();
        final Set<String> kept = new HashSet<>();
        for (final Row row : rows) {
            final String place = place(row);
            if (row.equals(before.get(place))) {
                kept.add(place);
            } else {
                added.add(row);
            }
        }
        final List<SqlParameterSource> deletions = new ArrayList<>();
        before.forEach((place, row) -> {
            if (!kept.contains(place)) {
                deletions.add(new MapSqlParameterSource("document", documentId).addValue("part", row.partKey())
                        .addValue("path", row.path()));
            }
        });
        if (!deletions.isEmpty()) {
            this.jdbc.batchUpdate("delete from reference where document_id = :document and part_key = :part and "
                    + "path = :path", deletions.toArray(SqlParameterSource[]::new));
        }
        if (added.isEmpty()) {
            return Set.of();
        }
        final List<UUID> files = new ArrayList<>();
        final Set<UUID> held = new HashSet<>();
        for (final Row row : added) {
            final UUID document = holding.contains(row.kind()) ? uuidOrNull(ReferenceKind.documentOf(row.target()))
                    : null;
            if (document != null) {
                held.add(document);
            }
            if (row.kind().equals(fileKind)) {
                final UUID file = uuidOrNull(row.target());
                if (file != null) {
                    files.add(file);
                }
            }
        }
        this.lock("asset", projectId, files, waiting);
        final Set<UUID> missing = new HashSet<>(held);
        missing.removeAll(this.lock("document", projectId, held, waiting));
        known.forEach(row -> missing.remove(uuidOrNull(ReferenceKind.documentOf(row.target()))));
        final SqlParameterSource[] batch = added.stream().map(row -> new MapSqlParameterSource()
                .addValue("project", projectId).addValue("document", documentId).addValue("part", row.partKey())
                .addValue("path", row.path()).addValue("kind", row.kind()).addValue("target", row.target())
                .addValue("revision", row.revision())).toArray(SqlParameterSource[]::new);
        this.jdbc.batchUpdate("insert into reference (project_id, document_id, part_key, path, target_kind, "
                + "target_id, revision) values (:project, :document, :part, :path, :kind, :target, :revision)", batch);
        return Set.copyOf(missing);
    }

    /**
     * Replaces the rows of some comments of a document: the rows below {@code /<comment>/} of the part key
     * {@value #COMMENTS} go, and the new rows of those comments come in.
     *
     * <p>Only the comments named are touched, so a change of one comment costs the same however many comments the
     * document has. Unlike {@link #replace}, the files the new rows point at are not locked: an image a comment shows
     * does not keep its file from being deleted, so there is no deletion to wait for, and a lock taken after the
     * document's would run against a deletion, which locks the files first.
     *
     * @param projectId  the document's project
     * @param documentId the document
     * @param comments   the comments whose rows are replaced
     * @param rows       their new rows, each of part key {@value #COMMENTS} below the path of one of them
     */
    public void replaceComments(@NotNull final UUID projectId,
                                @NotNull final UUID documentId,
                                @NotNull final Collection<UUID> comments,
                                @NotNull final List<Row> rows) {
        if (comments.isEmpty()) {
            return;
        }
        this.jdbc.batchUpdate("delete from reference where document_id = :document and part_key = :part and path "
                + "like :prefix", comments.stream().map(comment -> new MapSqlParameterSource("document", documentId)
                .addValue("part", COMMENTS).addValue("prefix", "/" + comment + "/%"))
                .toArray(SqlParameterSource[]::new));
        if (rows.isEmpty()) {
            return;
        }
        this.jdbc.batchUpdate("insert into reference (project_id, document_id, part_key, path, target_kind, "
                + "target_id, revision) values (:project, :document, :part, :path, :kind, :target, :revision)",
                rows.stream().map(row -> new MapSqlParameterSource().addValue("project", projectId)
                        .addValue("document", documentId).addValue("part", row.partKey()).addValue("path", row.path())
                        .addValue("kind", row.kind()).addValue("target", row.target())
                        .addValue("revision", row.revision())).toArray(SqlParameterSource[]::new));
    }

    /**
     * Locks the rows of some files until the transaction ends, in id order, so every path that locks several files
     * locks them in the same order.
     *
     * <p>A save locks the files its new references point at, and a deletion locks the files it deletes before it looks
     * for their uses; whichever comes second waits for the first to commit, and then sees what it wrote.
     *
     * @param projectId the project
     * @param files     the files; ids of files that do not exist are passed over
     */
    public void lockFiles(@NotNull final UUID projectId, @NotNull final Collection<UUID> files) {
        this.lock("asset", projectId, files, true);
    }

    /**
     * Locks the rows of some documents until the transaction ends, in id order.
     *
     * <p>A save locks the documents its new references hold, and a deletion locks those it takes before it looks for
     * what holds them; whichever comes second waits for the first to commit, and then sees what it wrote.
     *
     * @param projectId the project
     * @param documents the documents; ids of documents that do not exist are passed over
     * @return the ids of the documents that exist
     */
    @NotNull
    @Unmodifiable
    public Set<UUID> lockDocuments(@NotNull final UUID projectId, @NotNull final Collection<UUID> documents) {
        return this.lock("document", projectId, documents, true);
    }

    /**
     * Locks rows of a project until the transaction ends, in id order.
     *
     * @param table     the table, {@code asset} or {@code document}
     * @param projectId the project
     * @param ids       the ids of the rows; those that do not exist are passed over
     * @param waiting   whether a row another transaction holds is waited for; otherwise it is a failure
     * @return the ids of the rows that exist
     * @throws CannotAcquireLockException if another transaction holds a row and it is not waited for
     */
    @NotNull
    @Unmodifiable
    private Set<UUID> lock(@NotNull final String table, @NotNull final UUID projectId,
                           @NotNull final Collection<UUID> ids, final boolean waiting) {
        final Set<UUID> found = new HashSet<>();
        for (final List<UUID> piece : pieces(List.copyOf(new TreeSet<>(ids)))) {
            final MapSqlParameterSource values = new MapSqlParameterSource("project", projectId).addValue("ids", piece);
            final String rows = "select id from " + table + " where project_id = :project and id in (:ids) order by id";
            found.addAll(this.jdbc.queryForList(rows + (waiting ? " for update" : " for update skip locked"), values,
                    UUID.class));
            if (!waiting && !found.containsAll(this.jdbc.queryForList(rows, values, UUID.class))) {
                throw new CannotAcquireLockException("Another transaction holds a row of " + table);
            }
        }
        return Set.copyOf(found);
    }

    /**
     * Tells whether any document refers to an element of a document, with a reference of any kind.
     *
     * @param projectId  the project
     * @param documentId the document that holds the element
     * @param element    the element's id
     * @return {@code true} if a reference names the element
     */
    public boolean refersToElement(@NotNull final UUID projectId,
                                   @NotNull final UUID documentId,
                                   @NotNull final String element) {
        return !this.jdbc.queryForList("select document_id from reference where project_id = :project and target_id = "
                + ":target fetch first 1 rows only", new MapSqlParameterSource("project", projectId)
                .addValue("target", documentId.toString() + ReferenceKind.ELEMENT_SEPARATOR + element),
                UUID.class).isEmpty();
    }

    /**
     * Lists the targets of a kind that documents in the trash use.
     *
     * @param projectId the project
     * @param kind      the kind
     * @param targets   the targets to look at
     * @return those of {@code targets} that a document in the trash refers to
     */
    @NotNull
    @Unmodifiable
    public Set<String> trashedTargets(@NotNull final UUID projectId,
                                      @NotNull final String kind,
                                      @NotNull final Collection<String> targets) {
        return this.trashedTargets(projectId, kind, targets, true);
    }

    /**
     * Lists the targets of a kind that documents in the trash use, with or without the images of their comments.
     *
     * @param projectId the project
     * @param kind      the kind
     * @param targets   the targets to look at
     * @param comments  whether the rows of comments ({@value #COMMENTS}) count as uses
     * @return those of {@code targets} that a document in the trash refers to
     */
    @NotNull
    @Unmodifiable
    public Set<String> trashedTargets(@NotNull final UUID projectId,
                                      @NotNull final String kind,
                                      @NotNull final Collection<String> targets,
                                      final boolean comments) {
        final Set<String> found = new HashSet<>();
        for (final List<String> piece : pieces(List.copyOf(targets))) {
            found.addAll(this.jdbc.queryForList("select distinct target_id from trashed_reference where project_id = "
                    + ":project and target_kind = :kind and target_id in (:targets)" + (comments ? ""
                    : " and part_key <> :comments"), new MapSqlParameterSource("project", projectId)
                    .addValue("kind", kind).addValue("targets", piece).addValue("comments", COMMENTS), String.class));
        }
        return Set.copyOf(found);
    }

    /**
     * Counts the documents that use one target of a kind, those in the trash included while they can still be
     * restored, whoever may see them; the rows of comments ({@value #COMMENTS}) do not count as uses.
     *
     * <p>A document counts once, however often it uses the target and also if it lies in the trash more than once. A
     * document of a deletion made at or before {@code restorable} counts no longer, since it cannot come back.
     *
     * @param projectId  the project
     * @param kind       the target's kind
     * @param target     the target
     * @param restorable the moment after which a deletion can still be undone
     * @return the number of documents
     */
    public int userCount(@NotNull final UUID projectId, @NotNull final String kind, @NotNull final String target,
                         @NotNull final Instant restorable) {
        final Integer count = this.jdbc.queryForObject("select count(*) from (select document_id from reference "
                + "where project_id = :project and target_kind = :kind and target_id = :target and part_key <> "
                + ":comments union select t.document_id from trashed_reference t join folder_deletion d on d.id = "
                + "t.deletion_id and d.deleted_at > :restorable where t.project_id = :project and t.target_kind = "
                + ":kind and t.target_id = :target and t.part_key <> :comments) users",
                new MapSqlParameterSource("project", projectId).addValue("kind", kind).addValue("target", target)
                        .addValue("comments", COMMENTS)
                        .addValue("restorable", OffsetDateTime.ofInstant(restorable, ZoneOffset.UTC)), Integer.class);
        return count == null ? 0 : count;
    }

    /**
     * Lists, for some targets, the documents that use them, each pair once.
     *
     * @param projectId the project
     * @param kind      the targets' kind
     * @param targets   the targets
     * @return one use per target and document, with no revision, ordered by target and document name
     */
    @NotNull
    @Unmodifiable
    public List<Use> users(@NotNull final UUID projectId,
                           @NotNull final String kind,
                           @NotNull final Collection<String> targets) {
        return this.users(projectId, kind, targets, true);
    }

    /**
     * Lists, for some targets, the documents that use them, each pair once, with or without the images of their
     * comments.
     *
     * @param projectId the project
     * @param kind      the targets' kind
     * @param targets   the targets
     * @param comments  whether the rows of comments ({@value #COMMENTS}) count as uses
     * @return one use per target and document, with no revision, ordered by target and document name
     */
    @NotNull
    @Unmodifiable
    public List<Use> users(@NotNull final UUID projectId,
                           @NotNull final String kind,
                           @NotNull final Collection<String> targets,
                           final boolean comments) {
        final List<Use> uses = new ArrayList<>();
        for (final List<String> piece : pieces(List.copyOf(targets))) {
            uses.addAll(this.jdbc.query("select distinct r.target_id, d.id, d.folder_id, d.name, d.module_id, "
                    + "d.type_name from reference r join document d on d.id = r.document_id where r.project_id = "
                    + ":project and r.target_kind = :kind and r.target_id in (:targets)" + (comments ? ""
                    : " and r.part_key <> :comments") + " order by r.target_id, d.name, d.id",
                    new MapSqlParameterSource("project", projectId).addValue("kind", kind)
                    .addValue("targets", piece).addValue("comments", COMMENTS), (row, number) -> new Use(
                    row.getString(1), null, row.getObject(2, UUID.class), row.getObject(3, UUID.class),
                    row.getString(4), row.getString(5), row.getString(6))));
        }
        return List.copyOf(uses);
    }

    /**
     * Reads the rows of a document's content, without those of its comments ({@value #COMMENTS}).
     *
     * @param documentId the document
     * @return the rows, by part key and path
     */
    @NotNull
    @Unmodifiable
    public List<Row> ofContent(@NotNull final UUID documentId) {
        return this.ofDocument(documentId).stream().filter(row -> !row.partKey().equals(COMMENTS)).toList();
    }

    /**
     * Reads the rows of a document, or of some of its parts.
     *
     * @param documentId the document
     * @param partKeys   the part keys, or {@code null} for every row but the comments'
     * @return the rows
     */
    @NotNull
    private List<Row> rowsOf(@NotNull final UUID documentId, @Nullable final Collection<String> partKeys) {
        if (partKeys == null) {
            return this.ofContent(documentId);
        }
        final List<Row> rows = new ArrayList<>();
        for (final List<String> piece : pieces(List.copyOf(partKeys))) {
            rows.addAll(this.jdbc.query("select part_key, path, target_kind, target_id, revision from reference where "
                    + "document_id = :document and part_key in (:keys)", new MapSqlParameterSource("document",
                    documentId).addValue("keys", piece), (row, number) -> new Row(row.getString(1),
                    row.getString(2), row.getString(3), row.getString(4), row.getObject(5, Integer.class))));
        }
        return rows;
    }

    /**
     * Names the place of a row in its document.
     *
     * @param row the row
     * @return the part key and the path, which together hold one reference
     */
    @NotNull
    private static String place(@NotNull final Row row) {
        return row.partKey() + "\u0000" + row.path();
    }

    /**
     * Reads the id of a file or a document.
     *
     * @param target the target text
     * @return the id, or {@code null} if the text is no id
     */
    @Nullable
    public static UUID uuidOrNull(@NotNull final String target) {
        try {
            return UUID.fromString(target);
        } catch (final IllegalArgumentException exception) {
            return null;
        }
    }

    /**
     * Records what indexed a document.
     *
     * @param documentId the document
     * @param mark       the module, module version and data version whose codecs found its rows
     */
    public void mark(@NotNull final UUID documentId, @NotNull final String mark) {
        final MapSqlParameterSource parameters = new MapSqlParameterSource("document", documentId)
                .addValue("mark", mark);
        if (this.jdbc.update("update reference_indexed set mark = :mark where document_id = :document",
                parameters) == 0) {
            this.jdbc.update("insert into reference_indexed (document_id, mark) values (:document, :mark)",
                    parameters);
        }
    }

    /**
     * Lists every document with what indexed it, for the rebuild.
     *
     * @return the documents ordered by project and id
     */
    @NotNull
    @Unmodifiable
    public List<Indexed> indexed() {
        return List.copyOf(this.jdbc.query("select d.id, d.module_id, d.type_name, i.mark, d.project_id from "
                + "document d left join reference_indexed i on i.document_id = d.id order by d.project_id, d.id",
                new MapSqlParameterSource(), (row, number) -> new Indexed(row.getObject(1, UUID.class),
                        row.getString(2), row.getString(3), row.getString(4), row.getObject(5, UUID.class))));
    }

    /**
     * Lists the rows of a document.
     *
     * @param documentId the document
     * @return the rows ordered by part key and path
     */
    @NotNull
    @Unmodifiable
    public List<Row> ofDocument(@NotNull final UUID documentId) {
        return List.copyOf(this.jdbc.query("select part_key, path, target_kind, target_id, revision from reference "
                + "where document_id = :document order by part_key, path", new MapSqlParameterSource("document",
                documentId), (row, number) -> new Row(row.getString(1), row.getString(2), row.getString(3),
                row.getString(4), row.getObject(5, Integer.class))));
    }

    /**
     * Lists the documents that use some targets of one kind.
     *
     * @param projectId the project
     * @param kind      the targets' kind
     * @param targets   the targets' ids
     * @return one use per reference, ordered by target and document name; a document that refers to a target twice
     *         appears twice
     */
    @NotNull
    @Unmodifiable
    public List<Use> uses(@NotNull final UUID projectId,
                          @NotNull final String kind,
                          @NotNull final Collection<String> targets) {
        final List<Use> uses = new ArrayList<>();
        for (final List<String> piece : pieces(List.copyOf(targets))) {
            uses.addAll(this.jdbc.query("select " + USE + " from reference r join document d on d.id = r.document_id "
                    + "where r.project_id = :project and r.target_kind = :kind and r.target_id in (:targets) "
                    + "order by r.target_id, d.name, d.id", new MapSqlParameterSource("project", projectId)
                    .addValue("kind", kind).addValue("targets", piece), ReferenceStore::use));
        }
        return List.copyOf(uses);
    }

    /**
     * Lists every use of a kind in a project.
     *
     * @param projectId the project
     * @param kind      the kind
     * @return one use per reference, ordered by target and document name
     */
    @NotNull
    @Unmodifiable
    public List<Use> uses(@NotNull final UUID projectId, @NotNull final String kind) {
        return List.copyOf(this.jdbc.query("select " + USE + " from reference r join document d on d.id = "
                + "r.document_id where r.project_id = :project and r.target_kind = :kind order by r.target_id, d.name, "
                + "d.id", new MapSqlParameterSource("project", projectId).addValue("kind", kind),
                ReferenceStore::use));
    }

    /**
     * Lists every reference of a kind to an element of a document, {@code <document id>#<element id>}, with where it
     * sits; the images comments show ({@value #COMMENTS}) are no such references.
     *
     * @param projectId the project
     * @param kind      the kind
     * @param target    the document whose elements the references name
     * @return the references, ordered by document name, document, part key and path
     */
    @NotNull
    @Unmodifiable
    public List<Located> ofElements(@NotNull final UUID projectId,
                                    @NotNull final String kind,
                                    @NotNull final UUID target) {
        return List.copyOf(this.jdbc.query("select " + USE + ", r.part_key, r.path from reference r join document d "
                + "on d.id = r.document_id where r.project_id = :project and r.target_kind = :kind and r.target_id "
                + "like :elements order by d.name, d.id, r.part_key, r.path", new MapSqlParameterSource("project",
                projectId).addValue("kind", kind).addValue("elements", target + "#%"), (row, number) ->
                new Located(row.getString(1), row.getObject(3, UUID.class), row.getObject(4, UUID.class),
                        row.getString(5), row.getString(6), row.getString(7), row.getString(8), row.getString(9))));
    }

    /**
     * Lists every reference of a kind in a project's content with where it sits; the images comments show
     * ({@value #COMMENTS}) are left out, since a comment says itself when its image is gone.
     *
     * @param projectId the project
     * @param kind      the kind
     * @return the references, ordered by target, document name, part key and path
     */
    @NotNull
    @Unmodifiable
    public List<Located> located(@NotNull final UUID projectId, @NotNull final String kind) {
        return List.copyOf(this.jdbc.query("select " + USE + ", r.part_key, r.path from reference r join document d "
                + "on d.id = r.document_id where r.project_id = :project and r.target_kind = :kind and r.part_key <> "
                + ":comments order by r.target_id, d.name, d.id, r.part_key, r.path", new MapSqlParameterSource(
                "project", projectId).addValue("kind", kind).addValue("comments", COMMENTS), (row, number) ->
                new Located(row.getString(1), row.getObject(3, UUID.class), row.getObject(4, UUID.class),
                        row.getString(5), row.getString(6), row.getString(7), row.getString(8), row.getString(9))));
    }

    /**
     * Splits a list into pieces a statement can bind.
     *
     * @param <T>  the element type
     * @param list the list
     * @return the pieces, none of them empty
     */
    @NotNull
    private static <T> List<List<T>> pieces(@NotNull final List<T> list) {
        final List<List<T>> pieces = new ArrayList<>();
        for (int start = 0; start < list.size(); start += PIECE) {
            pieces.add(list.subList(start, Math.min(list.size(), start + PIECE)));
        }
        return pieces;
    }

    /**
     * Reads a use.
     *
     * @param row    the row
     * @param number its number
     * @return the use
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static Use use(@NotNull final ResultSet row, final int number) throws SQLException {
        return new Use(row.getString(1), row.getObject(2, Integer.class), row.getObject(3, UUID.class),
                row.getObject(4, UUID.class), row.getString(5), row.getString(6), row.getString(7));
    }

    /**
     * One reference in the index.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param partKey  the empty text for a document stored whole, {@code @head} for a head, else the part's key
     * @param path     the JSON Pointer of the reference inside that content
     * @param kind     the id of its kind
     * @param target   the id of what it points at
     * @param revision the revision a file reference pins, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Row(@NotNull String partKey,
                      @NotNull String path,
                      @NotNull String kind,
                      @NotNull String target,
                      @Nullable Integer revision) {
    }

    /**
     * A reference with the document that holds it.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param target     the id of what it points at
     * @param revision   the revision a file reference pins, or {@code null}
     * @param documentId the document
     * @param folderId   the document's folder, or {@code null} at the top
     * @param name       the document's name
     * @param moduleId   the document's module
     * @param typeName   the document's type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Use(@NotNull String target,
                      @Nullable Integer revision,
                      @NotNull UUID documentId,
                      @Nullable UUID folderId,
                      @NotNull String name,
                      @NotNull String moduleId,
                      @NotNull String typeName) {
    }

    /**
     * A reference with the document that holds it and where it sits there.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param target     the id of what it points at
     * @param documentId the document
     * @param folderId   the document's folder, or {@code null} at the top
     * @param name       the document's name
     * @param moduleId   the document's module
     * @param typeName   the document's type
     * @param partKey    the part key of the row
     * @param path       the JSON Pointer inside that content
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Located(@NotNull String target,
                          @NotNull UUID documentId,
                          @Nullable UUID folderId,
                          @NotNull String name,
                          @NotNull String moduleId,
                          @NotNull String typeName,
                          @NotNull String partKey,
                          @NotNull String path) {
    }

    /**
     * A document with what indexed it.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param documentId the document
     * @param moduleId   its module
     * @param typeName   its type
     * @param mark       the mark of its index, or {@code null} if it was never indexed
     * @param projectId  its project
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Indexed(@NotNull UUID documentId,
                          @NotNull String moduleId,
                          @NotNull String typeName,
                          @Nullable String mark,
                          @NotNull UUID projectId) {
    }
}
