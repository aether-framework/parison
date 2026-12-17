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

package de.splatgames.parison.server.content.suggestion.kind;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.write.EditSource;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.parts.grid.GridEdit;
import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.change.DocumentsChanged;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.document.guard.EditSources;
import de.splatgames.parison.server.content.document.patch.ChangedBy;
import de.splatgames.parison.server.content.document.guard.WriteRefused;
import de.splatgames.parison.server.content.document.patch.DocumentPatches;
import de.splatgames.parison.server.content.document.patch.JsonPaths;
import de.splatgames.parison.server.content.document.patch.LeafKind;
import de.splatgames.parison.server.content.document.patch.LeafOutcome;
import de.splatgames.parison.server.content.document.patch.LeafRefusal;
import de.splatgames.parison.server.content.document.patch.PatchResult;
import de.splatgames.parison.server.content.document.patch.PathEdit;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.release.HeldDocuments;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.service.parts.LivePartsEdit;
import de.splatgames.parison.server.content.document.service.parts.PartedDocument;
import de.splatgames.parison.server.content.history.service.StrokeJournal;
import de.splatgames.parison.server.content.live.agent.AgentLive;
import de.splatgames.parison.server.content.live.agent.LiveSubmitResult;
import de.splatgames.parison.server.content.live.agent.SubmittedOp;
import de.splatgames.parison.server.content.live.parts.PartOps;
import de.splatgames.parison.server.content.live.service.LiveOp;
import de.splatgames.parison.server.content.live.service.access.LivePerson;
import de.splatgames.parison.server.content.suggestion.service.AcceptOutcome;
import de.splatgames.parison.server.content.suggestion.service.Suggestion;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Applies an accepted suggestion: exactly its proposal, or nothing.
 *
 * <p>Each kind goes the way the same change of a person or an agent goes, so history, activity, references, undo and
 * everyone who has the document open see it like any other change:
 * <ul>
 *   <li>a value through the base-checked patches of {@code content.document.patch}, with the suggestion's base;</li>
 *   <li>an object as one live operation of the agent, which carries the suggestion's base, so the live channel's
 *       base check refuses it when the object changed;</li>
 *   <li>a chunk in one live edit of the document under its lock: every cell must still hold its base (or already its
 *       proposed value), else nothing is written; the cells are recorded as one stroke, and open views re-read the
 *       chunk;</li>
 *   <li>a document through the document service, with the version that was read.</li>
 * </ul>
 * Everything is written as the given actor: the agent for its person with the suggestion's tool call, so the history
 * names the agent and its person and groups the change with the rest of the call; or a person who took the
 * suggestion over, whose object operation is applied the way the live channel applies a person's.
 *
 * <p>The writer is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class SuggestionWriter {

    /**
     * Why a proposed deletion was refused that would take from others what they are built on, without their names.
     */
    public static final String IN_USE = "Other documents are built on this and would lose what they get from it.";

    /**
     * Builds JSON.
     */
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * Logs the technical reason behind a refusal that people are told in a plain sentence.
     */
    private static final Logger LOG = LoggerFactory.getLogger(SuggestionWriter.class);

    /**
     * The reasons of the live object operations that mean the object is not as the agent read it.
     */
    private static final Set<String> OBJECT_CHANGED = Set.of("conflict", "gone", "exists");

    /**
     * The reason a live edit gives when a chunk is not as the agent read it.
     */
    private static final String CHUNK_CHANGED = "suggestion-stale";

    /**
     * Applies value patches.
     */
    @NotNull
    private final DocumentPatches patches;

    /**
     * Applies the agent's live operations, if the live channel runs.
     */
    @NotNull
    private final ObjectProvider<AgentLive> live;

    /**
     * Applies a person's live operations, if the live channel runs.
     */
    @NotNull
    private final ObjectProvider<PartOps> parts;

    /**
     * Stores documents and their parts.
     */
    @NotNull
    private final DocumentService documents;

    /**
     * Finds documents.
     */
    @NotNull
    private final DocumentRepository rows;

    /**
     * Names what is built on a document.
     */
    @NotNull
    private final HeldDocuments held;

    /**
     * Records painted cells as a stroke.
     */
    @NotNull
    private final StrokeJournal strokes;

    /**
     * Tells open views that parts changed.
     */
    @NotNull
    private final ApplicationEventPublisher events;

    /**
     * Runs a chunk's edit and its stroke in one transaction.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * Tells the time of a stroke.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the writer.
     *
     * @param patches      applies value patches
     * @param live         applies the agent's live operations
     * @param parts        applies a person's live operations
     * @param documents    stores documents and their parts
     * @param rows         finds documents
     * @param held         names what is built on a document
     * @param strokes      records painted cells as a stroke
     * @param events       tells open views that parts changed
     * @param transactions runs a chunk's edit and its stroke in one transaction
     * @param clock        tells the time of a stroke
     * @throws NullPointerException if an argument is {@code null}
     */
    public SuggestionWriter(@NotNull final DocumentPatches patches,
                            @NotNull final ObjectProvider<AgentLive> live,
                            @NotNull final ObjectProvider<PartOps> parts,
                            @NotNull final DocumentService documents,
                            @NotNull final DocumentRepository rows,
                            @NotNull final HeldDocuments held,
                            @NotNull final StrokeJournal strokes,
                            @NotNull final ApplicationEventPublisher events,
                            @NotNull final PlatformTransactionManager transactions,
                            @NotNull final Clock clock) {
        this.patches = Objects.requireNonNull(patches, "patches");
        this.live = Objects.requireNonNull(live, "live");
        this.parts = Objects.requireNonNull(parts, "parts");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.rows = Objects.requireNonNull(rows, "rows");
        this.held = Objects.requireNonNull(held, "held");
        this.strokes = Objects.requireNonNull(strokes, "strokes");
        this.events = Objects.requireNonNull(events, "events");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Applies a suggestion's proposal as an actor.
     *
     * @param suggestion the suggestion
     * @param writer     who writes: the agent for its person, with the suggestion's tool call
     * @return what became of it
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Written write(@NotNull final Suggestion suggestion, @NotNull final Actor writer) {
        Objects.requireNonNull(suggestion, "suggestion");
        Objects.requireNonNull(writer, "writer");
        try {
            return switch (suggestion.kind()) {
                case PATH -> this.path(suggestion, writer);
                case OBJECT -> this.object(suggestion, writer);
                case CELLS -> this.cells(suggestion, writer);
                case DOCUMENT -> this.document(suggestion, writer);
            };
        } catch (final ApiException refused) {
            LOG.debug("Suggestion {} was not applied", suggestion.id(), refused);
            if (refused.type() == ProblemType.VERSION_CONFLICT) {
                return Written.stale("The document changed since the agent read it.");
            }
            if (suggestion.kind() == de.splatgames.parison.server.content.suggestion.service.SuggestionKind.DOCUMENT
                    && suggestion.documentId() != null && refused.status().value() == 404
                    && this.rows.findById(suggestion.documentId()).isEmpty()) {
                return Written.stale("The document no longer exists.");
            }
            return Written.refused(sentence(refused));
        } catch (final WriteRefused refused) {
            LOG.debug("Suggestion {} was not applied", suggestion.id(), refused);
            return Written.refused("The agent may no longer make this change here.");
        }
    }

    /**
     * Words for the person who accepted a proposed deletion what is built on the document, naming only what that person
     * sees; the refusal of the deletion itself is worded for the person it was made for.
     *
     * @param documentId the document
     * @param accepter   the person who accepted
     * @return the sentence
     */
    @NotNull
    public String inUse(@NotNull final UUID documentId, @NotNull final UserEntity accepter) {
        try {
            return Objects.requireNonNull(this.transactions.execute(status -> this.rows.findById(documentId)
                    .flatMap(document -> this.held.refusal(document, accepter)).orElse(IN_USE)));
        } catch (final ApiException | ConcurrencyFailureException busy) {
            LOG.debug("The documents built on {} cannot be named right now", documentId, busy);
            return IN_USE;
        }
    }

    /**
     * Applies a value suggestion.
     *
     * @param suggestion the suggestion
     * @param writer     who writes
     * @return what became of it
     */
    @NotNull
    private Written path(@NotNull final Suggestion suggestion, @NotNull final Actor writer) {
        final UUID documentId = Objects.requireNonNull(suggestion.documentId(), "documentId");
        final PathEdit edit = new PathEdit(documentId, DocumentPath.parse(suggestion.target().path("path")
                .asString()), suggestion.base(), suggestion.proposed().isMissingNode() ? null
                : suggestion.proposed());
        // The module whose action or tool proposed the value; the document's guard judges the change as its.
        final PatchResult result = EditSources.call(EditSources.of(suggestion.target().hasNonNull("module")
                ? suggestion.target().path("module").asString() : null), () -> this.patches.apply(writer,
                List.of(edit)));
        if (result.applied()) {
            return Written.accepted(result.versions().get(documentId), null);
        }
        final LeafOutcome leaf = result.leaves().getFirst();
        if (leaf.kind() != LeafKind.REFUSED) {
            return Written.refused(null);
        }
        if (leaf.refusal() != LeafRefusal.CONFLICT) {
            return Written.refused("This value cannot be changed here.");
        }
        // A leaf that still holds the base or the proposal was refused for another reason than a change, such as
        // the rules of who may change it; that is no staleness.
        final JsonNode proposed = suggestion.proposed().isMissingNode() ? null : suggestion.proposed();
        if (JsonPaths.same(leaf.current(), suggestion.base()) || JsonPaths.same(leaf.current(), proposed)) {
            return Written.refused("This value cannot be changed here.");
        }
        return Written.stale(changedBy(leaf.by()));
    }

    /**
     * Applies an object suggestion as one live operation of the agent.
     *
     * @param suggestion the suggestion
     * @param writer     who writes
     * @return what became of it
     */
    @NotNull
    private Written object(@NotNull final Suggestion suggestion, @NotNull final Actor writer) {
        final UUID documentId = Objects.requireNonNull(suggestion.documentId(), "documentId");
        final ObjectNode data = ((ObjectNode) suggestion.proposed().get("data")).deepCopy();
        if (suggestion.base() != null) {
            data.set("base", suggestion.base().deepCopy());
        }
        final String kind = suggestion.proposed().path("kind").asString();
        if (!kind.equals("objects.create") && !kind.equals("objects.delete") && (suggestion.base() == null
                || SuggestionShapes.unread(kind, data, suggestion.base()) != null)) {
            return Written.refused("The agent did not name what it read of every field this change writes, so "
                    + "nobody can tell whether someone changed them since.");
        }
        final String refusal;
        if (writer.isAgent()) {
            final AgentLive agents = this.live.getIfAvailable();
            if (agents == null) {
                return Written.refused("This server applies an agent's changes to objects only while live "
                        + "editing runs.");
            }
            final LiveSubmitResult.Outcome outcome = agents.submit(writer, documentId, List.of(new SubmittedOp(kind,
                    data))).outcomes().getFirst();
            refusal = outcome.applied() ? null : Objects.requireNonNull(outcome.reason(), "reason");
        } else {
            final PartOps ops = this.parts.getIfAvailable();
            if (ops == null) {
                return Written.refused("This server applies changes to objects only while live editing runs.");
            }
            refusal = this.asPerson(ops, suggestion, writer, kind, data);
        }
        if (refusal == null) {
            return Written.accepted(this.rows.findById(documentId).map(DocumentEntity::version).orElse(null), null);
        }
        final String reason = refusal;
        if (reason.equals("gone") && SuggestionShapes.objectAction(suggestion.proposed()).equals("delete")) {
            return Written.accepted(this.rows.findById(documentId).map(DocumentEntity::version).orElse(null), null);
        }
        if (OBJECT_CHANGED.contains(reason)) {
            return Written.stale("The object changed since the agent read it.");
        }
        LOG.debug("The object suggestion {} was refused: {}", suggestion.id(), reason);
        return Written.refused(sentence(reason));
    }

    /**
     * Applies an object operation as a person who took a suggestion over, the way the live channel applies a person's
     * operation, and tells open views to read the document's parts again.
     *
     * @param ops        applies live operations
     * @param suggestion the suggestion
     * @param writer     the person
     * @param kind       the operation's kind
     * @param data       the payload, with its base
     * @return the reason it was refused, or {@code null} if it was applied
     */
    @Nullable
    private String asPerson(@NotNull final PartOps ops,
                            @NotNull final Suggestion suggestion,
                            @NotNull final Actor writer,
                            @NotNull final String kind,
                            @NotNull final ObjectNode data) {
        final UUID documentId = Objects.requireNonNull(suggestion.documentId(), "documentId");
        try {
            ActingAs.call(writer, () -> ops.apply(new LiveOp(suggestion.projectId(), documentId, new LivePerson(
                    writer.person().id(), writer.person().username(), writer.person().displayName()), kind, data)));
        } catch (final LivePartsEdit.Rejection rejection) {
            return rejection.reason();
        }
        this.events.publishEvent(new DocumentsChanged(List.of(documentId), null));
        return null;
    }

    /**
     * Applies a chunk suggestion in one live edit of the document: all of its cells or none.
     *
     * @param suggestion the suggestion
     * @param writer     who writes
     * @return what became of it
     */
    @NotNull
    private Written cells(@NotNull final Suggestion suggestion, @NotNull final Actor writer) {
        final UUID documentId = Objects.requireNonNull(suggestion.documentId(), "documentId");
        final String part = suggestion.target().path("part").asString();
        final String layer = suggestion.target().path("layer").asString();
        final List<int[]> cells = SuggestionShapes.gridCells(suggestion);
        final long[][] proposed = SuggestionShapes.triples(suggestion.proposed());
        try {
            final Long version = this.transactions.execute(status -> ActingAs.call(writer, () -> {
                final long[] before = {-1};
                final String[] written = {null};
                final PartedDocument.Saved saved = this.documents.applyLive(suggestion.projectId(), documentId,
                        writer.person(), context -> {
                            before[0] = context.version();
                            final DocumentParts<?, ?> parts = context.parts();
                            final String key = SuggestionFits.chunkKey(parts, suggestion);
                            if (key == null) {
                                throw new LivePartsEdit.Rejection("unknown-part");
                            }
                            checkGrid(parts, context.head(), part, layer, cells, proposed);
                            final JsonNode stored = context.read(List.of(key)).get(key);
                            final JsonNode text = stored == null ? null : stored.get("cells");
                            final int[] values = text == null || !text.isString() ? new int[GridChunk.CELLS]
                                    : GridChunk.valuesOf(text.stringValue());
                            if (SuggestionFits.cellsFit(values, suggestion).stale()) {
                                throw new LivePartsEdit.Rejection(CHUNK_CHANGED);
                            }
                            for (final long[] cell : proposed) {
                                values[(int) (cell[1] * GridChunk.SIZE + cell[0])] = (int) cell[2];
                            }
                            final Map<String, JsonNode> changed = new HashMap<>();
                            changed.put(key, GridChunk.hasCells(values)
                                    ? NODES.objectNode().put("cells", GridChunk.of(values).cells()) : null);
                            written[0] = key;
                            return changed;
                        });
                if (saved.document().version() != before[0]) {
                    this.strokes.record(saved.document(), writer.person(), slice(part, layer, cells),
                            this.clock.instant());
                    this.events.publishEvent(new DocumentsChanged(List.of(documentId),
                            List.of(Objects.requireNonNull(written[0], "key"))));
                }
                return saved.document().version();
            }));
            return Written.accepted(version, null);
        } catch (final LivePartsEdit.Rejection rejection) {
            return rejection.reason().equals(CHUNK_CHANGED)
                    ? Written.stale("A tile of this area was painted since the agent read it.")
                    : Written.refused(sentence(rejection.reason()));
        }
    }

    /**
     * Applies a document suggestion through the document service, with the version that was read.
     *
     * @param suggestion the suggestion
     * @param writer     who writes
     * @return what became of it
     */
    @NotNull
    private Written document(@NotNull final Suggestion suggestion, @NotNull final Actor writer) {
        final JsonNode proposed = suggestion.proposed();
        final String action = suggestion.target().path("action").asString();
        final Long base = suggestion.base() == null ? null : suggestion.base().path("version").asLong();
        final UUID projectId = suggestion.projectId();
        return ActingAs.call(writer, () -> switch (action) {
            case "create" -> {
                final String type = proposed.path("type").asString();
                final String module = type.substring(0, type.indexOf(':'));
                final String name = type.substring(type.indexOf(':') + 1);
                // A module that chose the new document's id refers to it by that id elsewhere; it keeps it here.
                final UUID chosen = proposed.hasNonNull("id") ? UUID.fromString(proposed.path("id").asString())
                        : null;
                if (chosen != null && this.rows.existsById(chosen)) {
                    yield Written.refused("A document with the id this suggestion chose exists already.");
                }
                // The module that proposed the document, if one did; the type's guard judges the creation as its.
                final EditSource source = EditSources.of(suggestion.target().hasNonNull("module")
                        ? suggestion.target().path("module").asString() : null);
                final DocumentEntity created = EditSources.call(source, () -> this.documents.createWithContent(
                        projectId, chosen, folder(proposed), module, name, proposed.path("name").asString(),
                        this.documents.definition(module, name).currentVersion().getVersion(),
                        proposed.get("content"), writer.person()));
                yield new Written(AcceptOutcome.ACCEPTED, created.version(), null, created.id());
            }
            case "delete" -> {
                this.documents.delete(projectId, Objects.requireNonNull(suggestion.documentId(), "documentId"), base,
                        writer.person());
                yield Written.accepted(base, null);
            }
            case "rename" -> Written.accepted(this.documents.rename(projectId, Objects.requireNonNull(
                    suggestion.documentId(), "documentId"), proposed.path("name").asString(), base,
                    writer.person()).version(), null);
            case "move" -> Written.accepted(this.documents.change(projectId, Objects.requireNonNull(
                    suggestion.documentId(), "documentId"), null, true, folder(proposed), base,
                    writer.person()).version(), null);
            default -> throw new IllegalStateException("A document suggestion with the action " + action);
        });
    }

    /**
     * Checks that a chunk's cells lie inside the grid and hold values its kind accepts.
     *
     * @param parts    the document type's parts
     * @param head     the document's head
     * @param part     the grid kind
     * @param layer    the layer
     * @param cells    the cells in grid coordinates
     * @param proposed the proposed cells, for their values
     * @throws LivePartsEdit.Rejection with the grid's reason if it refuses them
     */
    private static void checkGrid(@NotNull final DocumentParts<?, ?> parts,
                                  @NotNull final JsonNode head,
                                  @NotNull final String part,
                                  @NotNull final String layer,
                                  @NotNull final List<int[]> cells,
                                  @NotNull final long[][] proposed) {
        final long[] box = box(cells);
        final TreeSet<Long> values = new TreeSet<>();
        for (final long[] cell : proposed) {
            values.add(cell[2]);
        }
        final Optional<String> reason = parts.checkGrid(head, part, new GridEdit(layer, (int) box[0], (int) box[1],
                (int) box[2], (int) box[3], cells.size(), new ArrayList<>(values)));
        if (reason.isPresent()) {
            throw new LivePartsEdit.Rejection(reason.get());
        }
    }

    /**
     * Describes a chunk's cells as one stroke.
     *
     * @param part  the grid kind
     * @param layer the layer
     * @param cells the cells in grid coordinates
     * @return the stroke's slice
     */
    @NotNull
    private static StrokeJournal.Slice slice(@NotNull final String part,
                                             @NotNull final String layer,
                                             @NotNull final List<int[]> cells) {
        final long[] box = box(cells);
        return new StrokeJournal.Slice(UUID.randomUUID().toString(), "paint", part + "/" + layer, cells.size(),
                box[0], box[1], box[2], box[3]);
    }

    /**
     * Returns the bounding box of cells.
     *
     * @param cells the cells, at least one
     * @return the smallest and largest column and row: {@code minX, minY, maxX, maxY}
     */
    @NotNull
    private static long[] box(@NotNull final List<int[]> cells) {
        long minX = Long.MAX_VALUE;
        long minY = Long.MAX_VALUE;
        long maxX = Long.MIN_VALUE;
        long maxY = Long.MIN_VALUE;
        for (final int[] cell : cells) {
            minX = Math.min(minX, cell[0]);
            minY = Math.min(minY, cell[1]);
            maxX = Math.max(maxX, cell[0]);
            maxY = Math.max(maxY, cell[1]);
        }
        return new long[]{minX, minY, maxX, maxY};
    }

    /**
     * Reads the folder of a proposed creation or move.
     *
     * @param proposed the proposal
     * @return the folder, or {@code null} for the top of the project
     */
    @Nullable
    private static UUID folder(@NotNull final JsonNode proposed) {
        final JsonNode folder = proposed.get("folder");
        return folder == null || folder.isNull() ? null : UUID.fromString(folder.asString());
    }

    /**
     * Words why the live editing refused a change, for the person who accepted it: a sentence, never the code.
     *
     * @param reason the code the live editing answered
     * @return the sentence
     */
    @NotNull
    static String sentence(@NotNull final String reason) {
        return switch (reason) {
            case "not-found" -> "The agent can no longer reach this map, or the object is gone.";
            case "locked" -> "This layer is locked.";
            case "out-of-bounds" -> "These tiles lie outside the map.";
            case "too-large" -> "This change is larger than the map allows in one step.";
            case "in-use" -> "Something else on the map still uses this.";
            case "unknown-part", "invalid-part" -> "This layer no longer exists or holds something else now.";
            case "invalid" -> "The map does not accept these values.";
            default -> "The map did not accept this change.";
        };
    }

    /**
     * Words why the document service refused a change, for the person who accepted it, without ids or codes.
     *
     * @param refused the refusal
     * @return the sentence
     */
    @NotNull
    private static String sentence(@NotNull final ApiException refused) {
        if (refused.type() == ProblemType.NAME_TAKEN) {
            return "Something with this name already exists there.";
        }
        if (refused.type() == ProblemType.EDIT_REFUSED) {
            // The document type's own sentence, written for the person.
            return refused.getMessage();
        }
        if (refused.type() == ProblemType.DOCUMENT_IN_USE) {
            return IN_USE;
        }
        if (refused.type() == ProblemType.PATH_LIMIT || refused.type() == ProblemType.MOVE_CYCLE) {
            return "The folder can no longer take the document there.";
        }
        if (refused.type() == ProblemType.MODULE_MISSING || refused.type() == ProblemType.DATA_VERSION) {
            return "The module this document needs is missing or too old on this server.";
        }
        return switch (refused.status().value()) {
            case 403 -> "You may not make this change here.";
            case 404 -> "The document can no longer be found, or the agent may no longer reach it.";
            case 409 -> "The document changed in a way that keeps this change from applying.";
            case 413 -> "This change is larger than the document allows.";
            default -> "The document does not accept this change.";
        };
    }

    /**
     * Words who changed a value since the agent read it.
     *
     * @param by who changed it, or {@code null} if the history does not say
     * @return the sentence
     */
    @NotNull
    private static String changedBy(@Nullable final ChangedBy by) {
        if (by == null) {
            return "The value changed since the agent read it.";
        }
        final String who = by.agent() == null ? by.displayName() : by.agent().name() + " for " + by.displayName();
        return "The value changed since the agent read it; " + who + " changed it.";
    }

    /**
     * What applying a suggestion did.
     *
     * @param outcome         what happened
     * @param version         the document's version afterwards, or {@code null} unless accepted
     * @param message         why it was not applied, or {@code null}
     * @param createdDocument the document a proposed creation made, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Written(@NotNull AcceptOutcome outcome,
                          @Nullable Long version,
                          @Nullable String message,
                          @Nullable UUID createdDocument) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code outcome} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Written {
            Objects.requireNonNull(outcome, "outcome");
        }

        /**
         * Creates an applied outcome.
         *
         * @param version the document's version afterwards, or {@code null}
         * @param created the document a creation made, or {@code null}
         * @return the outcome
         */
        @NotNull
        static Written accepted(@Nullable final Long version, @Nullable final UUID created) {
            return new Written(AcceptOutcome.ACCEPTED, version, null, created);
        }

        /**
         * Creates the outcome of a suggestion whose base no longer holds.
         *
         * @param message why, or {@code null}
         * @return the outcome
         */
        @NotNull
        static Written stale(@Nullable final String message) {
            return new Written(AcceptOutcome.STALE, null, message == null
                    ? "What the agent read has changed since." : message, null);
        }

        /**
         * Creates the outcome of a suggestion that could not be applied for another reason.
         *
         * @param message why, or {@code null}
         * @return the outcome
         */
        @NotNull
        public static Written refused(@Nullable final String message) {
            return new Written(AcceptOutcome.REFUSED, null, message == null
                    ? "The change could not be applied." : message, null);
        }
    }
}
