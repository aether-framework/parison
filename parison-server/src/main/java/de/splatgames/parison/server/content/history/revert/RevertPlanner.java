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

package de.splatgames.parison.server.content.history.revert;

import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.patch.JsonPaths;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.persistence.PartState;
import de.splatgames.parison.server.content.document.service.DocumentContent;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.history.service.ContentDiff;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.workspace.project.service.ProjectAccess;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Plans an undo: reads the agent's work in each document and decides every unit with {@link UnitDecision}.
 *
 * <h2>Units and their writes</h2>
 * <ul>
 *   <li>A document stored whole, and the head of one stored in parts: each leaf the agent wrote, with every row the
 *       content history keeps for that path.</li>
 *   <li>A grid chunk: each cell, with the writes read from the chunk's stored states: two states in a row that hold
 *       different values for a cell are a write by the later state's author. A cell that holds nothing holds
 *       {@code 0}.</li>
 *   <li>An object layer: each object by its id, with the writes read from the stored states of every bucket of the
 *       layer, taken one document version at a time, so an object that moves from one bucket to another in one save
 *       is one write.</li>
 * </ul>
 * A document the person cannot change, or that no longer exists, is left out of the plan. Every method runs in the
 * caller's transaction. The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
class RevertPlanner {

    /**
     * The node factory.
     */
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * The head's place in the whole form of a document stored in parts, as the history writes it.
     */
    private static final String HEAD = "/" + DocumentParts.HEAD;

    /**
     * Reads the agent's work.
     */
    @NotNull
    private final RevertSources sources;

    /**
     * Reads the documents.
     */
    @NotNull
    private final DocumentService documents;

    /**
     * Finds the documents' rows.
     */
    @NotNull
    private final DocumentRepository rows;

    /**
     * Tells whether the person may change a document's project.
     */
    @NotNull
    private final ProjectAccess access;

    /**
     * Creates the planner.
     *
     * @param sources   reads the agent's work
     * @param documents reads the documents
     * @param rows      finds the documents' rows
     * @param access    tells whether the person may change a document's project
     * @throws NullPointerException if an argument is {@code null}
     */
    RevertPlanner(@NotNull final RevertSources sources,
                  @NotNull final DocumentService documents,
                  @NotNull final DocumentRepository rows,
                  @NotNull final ProjectAccess access) {
        this.sources = Objects.requireNonNull(sources, "sources");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.rows = Objects.requireNonNull(rows, "rows");
        this.access = Objects.requireNonNull(access, "access");
    }

    /**
     * Plans an undo.
     *
     * @param person       the person who undoes, the person behind the agent
     * @param connectionId the agent's connection
     * @param since        the start of the window
     * @param documentId   the one document to plan, or {@code null} for every document the agent wrote
     * @return the plans of the documents that have something to undo or leave, sorted by document id
     */
    @NotNull
    List<DocumentPlan> plan(@NotNull final UserEntity person,
                            @NotNull final UUID connectionId,
                            @NotNull final Instant since,
                            @Nullable final UUID documentId) {
        final Set<UUID> touched = new TreeSet<>(this.sources.documents(connectionId, person.id(), since));
        if (documentId != null) {
            touched.retainAll(Set.of(documentId));
        }
        final List<DocumentPlan> plans = new ArrayList<>();
        for (final UUID id : touched) {
            final Optional<DocumentEntity> row = this.rows.findById(id);
            if (row.isEmpty() || !this.access.roleOf(row.get().projectId(), person)
                    .map(role -> role.includes(ProjectRole.EDITOR)).orElse(false)) {
                continue;
            }
            final DocumentContent read;
            final DocumentDefinition<?> definition;
            final Predicate<DocumentPath> hidden;
            try {
                read = this.documents.read(row.get().projectId(), id, person, true);
                definition = this.documents.definition(row.get().moduleId(), row.get().typeName());
                hidden = this.documents.hiddenPlaces(row.get().projectId(), id, person);
            } catch (final ApiException unreachable) {
                // Out of the person's reach, or its module is gone: nothing there can be undone now.
                continue;
            }
            final DocumentPlan plan = new DocumentPlan(read);
            this.planLeaves(plan, hidden, connectionId, person.id(), since);
            if (read.headOnly()) {
                this.planParts(plan, definition.requireParts(), connectionId, person.id(), since);
                this.keepLayersHeld(plan, definition.requireParts(), connectionId, person.id(), since);
            }
            if (!plan.isEmpty()) {
                plans.add(plan);
            }
        }
        return plans;
    }

    /**
     * Decides the leaves of a whole document or a head.
     *
     * <p>A value in a row the person does not see is neither undone nor named: it is out of their reach as the row
     * is.
     *
     * @param plan         the plan
     * @param hidden       tells the places of rows the person does not see
     * @param connectionId the agent's connection
     * @param personId     the person behind it
     * @param since        the start of the window
     */
    private void planLeaves(@NotNull final DocumentPlan plan,
                            @NotNull final Predicate<DocumentPath> hidden,
                            @NotNull final UUID connectionId,
                            @NotNull final UUID personId,
                            @NotNull final Instant since) {
        final DocumentContent read = plan.read();
        final Map<String, List<UnitWrite>> writes = this.sources.leafWrites(read.document().id(), connectionId,
                personId, since);
        for (final Map.Entry<String, List<UnitWrite>> entry : writes.entrySet()) {
            final String path = entry.getKey();
            if (read.headOnly() && !(path.equals(HEAD) || path.startsWith(HEAD + "/"))) {
                // Parts are planned from their stored states.
                continue;
            }
            if (path.isEmpty() || hidden.test(DocumentPlan.path(path))) {
                continue;
            }
            final JsonNode current = JsonPaths.valueAt(read.content(), DocumentPlan.path(path));
            plan.leaf(path, UnitDecision.decide(entry.getValue(), current, connectionId, personId, since));
        }
        if (!read.headOnly()) {
            this.keepReferencesWhole(plan, writes, write -> write.by(connectionId, personId, since),
                    write -> write.by(connectionId, personId, Instant.EPOCH));
        }
        this.keepElementsWhole(plan);
    }

    /**
     * Keeps a reference to a document the plan's document is built on together with the values beside it, such as a
     * character and the plan reused of it: if anyone else wrote one of them after the agent, all stay. Undone one by
     * one, they would join a plan to a character it is not from. They stay as well if what the undo would leave never
     * stood there together, which the single writes do not always tell: one of the values may be back at what it was
     * already, or the history merged several writes of the agent around someone else's.
     *
     * @param plan   the plan
     * @param writes every write of the leaves the agent wrote, oldest first
     * @param window tells whether the agent made a write in the window
     * @param agents tells whether the agent made a write at any time
     */
    private void keepReferencesWhole(@NotNull final DocumentPlan plan,
                                     @NotNull final Map<String, List<UnitWrite>> writes,
                                     @NotNull final Predicate<UnitWrite> window,
                                     @NotNull final Predicate<UnitWrite> agents) {
        final Map<String, Instant> references = new TreeMap<>();
        // What the undo goes back to was chosen then, so a value that stays and is no newer belongs to it.
        final Map<String, Instant> chosen = new HashMap<>();
        final JsonNode content = plan.read().content();
        // The very objects, not equal ones: another place can hold the same reference.
        final Set<JsonNode> builtOn = Collections.newSetFromMap(new IdentityHashMap<>());
        this.documents.builtOn(plan.read().document(), content).forEach(place -> builtOn.add(content.at(place)));
        for (final Map.Entry<String, UnitDecision> leaf : plan.leaves().entrySet()) {
            if (!(leaf.getValue() instanceof UnitDecision.Undo)) {
                continue;
            }
            final String path = leaf.getKey();
            for (int end = path.lastIndexOf('/'); end > 0; end = path.lastIndexOf('/', end - 1)) {
                final String around = path.substring(0, end);
                if (builtOn.contains(JsonPaths.valueAt(content, DocumentPlan.path(around)))) {
                    references.merge(around, runStart(writes.get(path), window), (one, other) ->
                            one.isBefore(other) ? one : other);
                    chosen.merge(around, beforeRun(writes.get(path), window), (one, other) ->
                            one.isBefore(other) ? one : other);
                }
            }
        }
        references.forEach((around, start) -> {
            final List<String> held = new ArrayList<>(List.of(around));
            leavesOf(around, JsonPaths.valueAt(content, DocumentPlan.path(around)), held);
            final Map<String, List<RecordedWrite>> recorded = this.sources.recordedUnder(plan.read().document().id(),
                    around);
            for (final String place : held) {
                if (plan.leaves().get(place) instanceof final UnitDecision.Leave leave
                        && (agents.test(leave.by()) || leave.by().at().isAfter(chosen.get(around)))) {
                    leaveWhole(plan, around, leave.by());
                    return;
                }
                final UnitWrite newest = writes.getOrDefault(place, List.of()).reversed().stream()
                        .filter(agents.negate()).findFirst()
                        .orElseGet(() -> newestUnder(recorded, place));
                if (newest != null && !agents.test(newest) && newest.at().isAfter(start)) {
                    leaveWhole(plan, around, newest);
                    return;
                }
            }
            if (!stoodTogether(plan, recorded)) {
                leaveWhole(plan, around, keeping(recorded, agents));
            }
        });
    }

    /**
     * Returns the newest write at or below a path that its author did not take back at once.
     *
     * @param recorded every recorded write in a reference per path, oldest first
     * @param path     the path
     * @return the write, or {@code null} if there is none
     */
    @Nullable
    private static UnitWrite newestUnder(@NotNull final Map<String, List<RecordedWrite>> recorded,
                                         @NotNull final String path) {
        return recorded.entrySet().stream().filter(leaf -> leaf.getKey().equals(path)
                        || leaf.getKey().startsWith(path + "/"))
                .flatMap(leaf -> RecordedWrite.lasting(leaf.getValue()).stream())
                .max(Comparator.comparing(UnitWrite::at)).orElse(null);
    }

    /**
     * Tells whether the values an undo would leave in a reference ever stood there together.
     *
     * @param plan     the plan
     * @param recorded every recorded write in the reference per path, oldest first
     * @return {@code true} if at some time all of them were there
     */
    private static boolean stoodTogether(@NotNull final DocumentPlan plan,
                                         @NotNull final Map<String, List<RecordedWrite>> recorded) {
        final Map<String, JsonNode> now = new HashMap<>();
        for (final String path : recorded.keySet()) {
            final JsonNode value = JsonPaths.valueAt(plan.read().content(), DocumentPlan.path(path));
            // An object that holds values is no value of its own in the history.
            now.put(path, value != null && value.isContainer() && !value.isEmpty() ? null : value);
        }
        // Values that stood together did so up to the moment one of them was written over.
        return recorded.values().stream().flatMap(List::stream).map(RecordedWrite::startedAt).distinct()
                .anyMatch(moment -> recorded.entrySet().stream().allMatch(leaf -> {
                    final JsonNode current = now.get(leaf.getKey());
                    return RecordedWrite.held(leaf.getValue(), current, moment,
                            plan.leaves().get(leaf.getKey()) instanceof final UnitDecision.Undo undo ? undo.target()
                                    : current);
                }));
    }

    /**
     * Returns the write to name for a reference that stays although nobody wrote in it after the agent.
     *
     * @param recorded every recorded write in the reference per path, oldest first, at least one
     * @param agents   tells whether the agent made a write at any time
     * @return the newest write of anyone else, or the agent's newest if there is none
     */
    @NotNull
    private static UnitWrite keeping(@NotNull final Map<String, List<RecordedWrite>> recorded,
                                     @NotNull final Predicate<UnitWrite> agents) {
        return recorded.values().stream().flatMap(List::stream).map(RecordedWrite::write)
                .max(Comparator.comparing(agents.negate()::test).thenComparing(UnitWrite::at)).orElseThrow();
    }

    /**
     * Returns when the agent began the writes of a leaf that an undo takes back: its last ones without a write of
     * anyone else between them.
     *
     * @param writes the writes of the leaf, oldest first, one of them the agent's in the window
     * @param window tells whether the agent made a write in the window
     * @return the time of the first of them
     */
    @NotNull
    private static Instant runStart(@NotNull final List<UnitWrite> writes, @NotNull final Predicate<UnitWrite> window) {
        return writes.reversed().stream().dropWhile(window.negate()).takeWhile(window).reduce((later, earlier) ->
                earlier).orElseThrow().at();
    }

    /**
     * Returns when the value was written that an undo of a leaf goes back to.
     *
     * @param writes the writes of the leaf, oldest first, one of them the agent's in the window
     * @param window tells whether the agent made a write in the window
     * @return the time of the write before those {@link #runStart} begins, or {@link Instant#EPOCH} if there is none
     */
    @NotNull
    private static Instant beforeRun(@NotNull final List<UnitWrite> writes,
                                     @NotNull final Predicate<UnitWrite> window) {
        return writes.reversed().stream().dropWhile(window.negate()).dropWhile(window).findFirst().map(UnitWrite::at)
                .orElse(Instant.EPOCH);
    }

    /**
     * Keeps an element the agent added whole when anything in it stays.
     *
     * <p>An undo removes an element the agent added by taking back its {@code id} together with its other values. When
     * one of them is left alone, or the element holds a value the agent never wrote, removing the rest would leave a
     * fragment no module reads (an entry without its key, say). Such an element is left as it is, every value of it,
     * naming who wrote into it last.
     *
     * @param plan the plan
     */
    private void keepElementsWhole(@NotNull final DocumentPlan plan) {
        for (final String element : removedElements(plan)) {
            final String inside = element + "/";
            UnitWrite blocker = null;
            for (final Map.Entry<String, UnitDecision> entry : plan.leaves().entrySet()) {
                if (entry.getKey().startsWith(inside) && entry.getValue() instanceof final UnitDecision.Leave leave) {
                    blocker = leave.by();
                    break;
                }
            }
            if (blocker == null) {
                final JsonNode now = JsonPaths.valueAt(plan.read().content(), DocumentPlan.path(element));
                final List<String> held = new ArrayList<>();
                leavesOf(element, now, held);
                for (final String leaf : held) {
                    if (!(plan.leaves().get(leaf) instanceof UnitDecision.Undo)) {
                        blocker = this.sources.newestUnder(plan.read().document().id(), element);
                        break;
                    }
                }
            }
            if (blocker != null) {
                leaveWhole(plan, element, blocker);
            }
        }
    }

    /**
     * Collects the paths of the leaves a value holds, as the content history names them.
     *
     * @param path   the value's path
     * @param value  the value, or {@code null}
     * @param leaves collects the leaf paths
     */
    private static void leavesOf(@NotNull final String path,
                                 @Nullable final JsonNode value,
                                 @NotNull final List<String> leaves) {
        if (value == null) {
            return;
        }
        for (final var change : ContentDiff.between(null, value)) {
            leaves.add(path + change.path());
        }
    }

    /**
     * Decides the cells and objects of a document stored in parts.
     *
     * @param plan         the plan
     * @param parts        the type's parts
     * @param connectionId the agent's connection
     * @param personId     the person behind it
     * @param since        the start of the window
     */
    private void planParts(@NotNull final DocumentPlan plan,
                           @NotNull final DocumentParts<?, ?> parts,
                           @NotNull final UUID connectionId,
                           @NotNull final UUID personId,
                           @NotNull final Instant since) {
        final UUID documentId = plan.read().document().id();
        final List<String> chunks = new ArrayList<>();
        final Set<String> layers = new TreeSet<>();
        for (final String key : new TreeSet<>(this.sources.partKeys(documentId, connectionId, personId, since))) {
            final PartKind<?> kind = kindOf(parts, key);
            if (kind != null && Grid.isGridKind(kind)) {
                chunks.add(key);
            } else if (kind != null && ObjectSet.isObjectKind(kind)) {
                layers.add(layerOf(key));
            }
        }
        if (!chunks.isEmpty()) {
            this.planCells(plan, chunks, connectionId, personId, since);
        }
        for (final String layer : layers) {
            this.planObjects(plan, layer, connectionId, personId, since);
        }
    }

    /**
     * Decides the cells of some chunks.
     *
     * @param plan         the plan
     * @param chunks       the chunk keys
     * @param connectionId the agent's connection
     * @param personId     the person behind it
     * @param since        the start of the window
     */
    private void planCells(@NotNull final DocumentPlan plan,
                           @NotNull final List<String> chunks,
                           @NotNull final UUID connectionId,
                           @NotNull final UUID personId,
                           @NotNull final Instant since) {
        final UUID documentId = plan.read().document().id();
        final RevertSources.States states = this.sources.states(documentId, chunks, since);
        final Map<String, JsonNode> current = this.sources.parts(documentId, chunks);
        final Map<String, int[]> values = new HashMap<>();
        for (final String key : chunks) {
            final PartState before = states.before().get(key);
            values.put(key, cellsOf(before == null ? null : RevertSources.json(before.content())));
        }
        final Map<String, Map<Integer, List<UnitWrite>>> writes = new LinkedHashMap<>();
        for (final PartState state : states.after()) {
            final int[] previous = values.get(state.key());
            final int[] next = cellsOf(RevertSources.json(state.content()));
            for (int index = 0; index < GridChunk.CELLS; index++) {
                if (previous[index] != next[index]) {
                    writes.computeIfAbsent(state.key(), ignored -> new LinkedHashMap<>()).computeIfAbsent(index,
                            ignored -> new ArrayList<>()).add(new UnitWrite(state.userId(), state.attribution(),
                            state.changedAt(), cell(previous[index]), cell(next[index]), false));
                }
            }
            values.put(state.key(), next);
        }
        for (final Map.Entry<String, Map<Integer, List<UnitWrite>>> chunk : writes.entrySet()) {
            final int[] now = cellsOf(current.get(chunk.getKey()));
            for (final Map.Entry<Integer, List<UnitWrite>> unit : chunk.getValue().entrySet()) {
                plan.cell(chunk.getKey(), unit.getKey(), UnitDecision.decide(unit.getValue(), cell(now[unit.getKey()]),
                        connectionId, personId, since));
            }
        }
    }

    /**
     * Decides the objects of one layer.
     *
     * @param plan         the plan
     * @param layer        the layer prefix, {@code kind/layer/}
     * @param connectionId the agent's connection
     * @param personId     the person behind it
     * @param since        the start of the window
     */
    private void planObjects(@NotNull final DocumentPlan plan,
                             @NotNull final String layer,
                             @NotNull final UUID connectionId,
                             @NotNull final UUID personId,
                             @NotNull final Instant since) {
        final UUID documentId = plan.read().document().id();
        final Set<String> keys = this.sources.keysUnder(documentId, layer);
        final RevertSources.States states = this.sources.states(documentId, keys, since);
        final Map<String, JsonNode> buckets = new HashMap<>();
        final Map<String, JsonNode> index = new HashMap<>();
        states.before().forEach((key, state) -> {
            final JsonNode bucket = RevertSources.json(state.content());
            if (bucket != null) {
                buckets.put(key, bucket);
                bucket.properties().forEach(object -> index.put(object.getKey(), object.getValue()));
            }
        });
        final Map<String, List<UnitWrite>> writes = new LinkedHashMap<>();
        final List<PartState> after = new ArrayList<>(states.after());
        after.sort(Comparator.comparingLong(PartState::revision));
        int start = 0;
        while (start < after.size()) {
            int end = start;
            while (end < after.size() && after.get(end).revision() == after.get(start).revision()) {
                end++;
            }
            final List<PartState> group = after.subList(start, end);
            final Set<String> ids = new TreeSet<>();
            for (final PartState state : group) {
                final JsonNode old = buckets.get(state.key());
                if (old != null) {
                    ids.addAll(old.propertyNames());
                }
                final JsonNode next = RevertSources.json(state.content());
                if (next != null) {
                    ids.addAll(next.propertyNames());
                }
            }
            final Map<String, JsonNode> previous = new HashMap<>();
            for (final String id : ids) {
                previous.put(id, index.get(id));
            }
            for (final PartState state : group) {
                final JsonNode old = buckets.remove(state.key());
                if (old != null) {
                    old.propertyNames().forEach(index::remove);
                }
            }
            for (final PartState state : group) {
                final JsonNode next = RevertSources.json(state.content());
                if (next != null) {
                    buckets.put(state.key(), next);
                    next.properties().forEach(object -> index.put(object.getKey(), object.getValue()));
                }
            }
            final PartState author = group.getFirst();
            for (final String id : ids) {
                final JsonNode was = previous.get(id);
                final JsonNode is = index.get(id);
                if (!JsonPaths.same(was, is)) {
                    writes.computeIfAbsent(id, ignored -> new ArrayList<>()).add(new UnitWrite(author.userId(),
                            author.attribution(), author.changedAt(), was, is, false));
                }
            }
            start = end;
        }
        final Map<String, JsonNode> now = new HashMap<>();
        this.sources.parts(documentId, keys).forEach((key, bucket) -> bucket.properties().forEach(object -> {
            now.put(object.getKey(), object.getValue());
            if (writes.containsKey(object.getKey())) {
                plan.place(layer, object.getKey(), key);
            }
        }));
        writes.forEach((id, unit) -> plan.object(layer, id, UnitDecision.decide(unit, now.get(id), connectionId,
                personId, since)));
    }

    /**
     * Keeps a layer the agent added when something on it stays after the undo, such as an object a person put there.
     *
     * <p>What lies on a layer is stored apart from the head that lists it, so taking the layer out of the head would
     * take all of it out of sight. The layer stays whole, as every element does that someone else wrote into, and
     * names who wrote on it last.
     *
     * @param plan         the plan, with its leaves, cells and objects
     * @param parts        the type's parts
     * @param connectionId the agent's connection
     * @param personId     the person behind it
     * @param since        the start of the window
     */
    private void keepLayersHeld(@NotNull final DocumentPlan plan,
                                @NotNull final DocumentParts<?, ?> parts,
                                @NotNull final UUID connectionId,
                                @NotNull final UUID personId,
                                @NotNull final Instant since) {
        final UUID documentId = plan.read().document().id();
        boolean kept = false;
        for (final String element : removedElements(plan)) {
            final JsonNode id = JsonPaths.valueAt(plan.read().content(), DocumentPlan.path(element + "/id"));
            if (id == null || !id.isString()) {
                continue;
            }
            for (final PartKind<?> kind : parts.kinds()) {
                final String prefix = kind.name() + "/" + id.stringValue() + "/";
                final Set<String> keys = this.sources.keysUnder(documentId, prefix);
                if (keys.isEmpty() || !this.holdsAfterUndo(plan, kind, prefix, keys)) {
                    continue;
                }
                UnitWrite by = this.sources.newestUnder(documentId, element);
                for (final PartState state : this.sources.states(documentId, keys, since).after()) {
                    final UnitWrite write = new UnitWrite(state.userId(), state.attribution(), state.changedAt(),
                            null, null, false);
                    if (!write.by(connectionId, personId, since)) {
                        by = write;
                    }
                }
                if (by != null) {
                    leaveWhole(plan, element, by);
                    kept = true;
                }
                break;
            }
        }
        if (kept) {
            // A group that holds a layer that stays, stays as well.
            this.keepElementsWhole(plan);
        }
    }

    /**
     * Tells whether a layer holds anything once the undo has taken the agent's cells and objects back.
     *
     * @param plan   the plan
     * @param kind   the part kind
     * @param prefix the layer prefix, {@code kind/layer/}
     * @param keys   the keys of the layer's parts
     * @return {@code true} if a cell, an object or a part of another kind stays or comes back
     */
    private boolean holdsAfterUndo(@NotNull final DocumentPlan plan,
                                   @NotNull final PartKind<?> kind,
                                   @NotNull final String prefix,
                                   @NotNull final Set<String> keys) {
        final Map<String, JsonNode> stored = this.sources.parts(plan.read().document().id(), keys);
        if (Grid.isGridKind(kind)) {
            for (final String key : keys) {
                final int[] cells = cellsOf(stored.get(key));
                plan.cells().getOrDefault(key, Map.of()).forEach((index, decision) -> {
                    if (decision instanceof final UnitDecision.Undo undo) {
                        cells[index] = undo.target() == null ? 0 : (int) undo.target().longValue();
                    }
                });
                if (Arrays.stream(cells).anyMatch(cell -> cell != 0)) {
                    return true;
                }
            }
            return false;
        }
        if (!ObjectSet.isObjectKind(kind)) {
            return !stored.isEmpty();
        }
        final Set<String> objects = new TreeSet<>();
        stored.values().forEach(bucket -> objects.addAll(bucket.propertyNames()));
        plan.objects().getOrDefault(prefix, Map.of()).forEach((id, decision) -> {
            if (decision instanceof final UnitDecision.Undo undo) {
                if (undo.target() == null) {
                    objects.remove(id);
                } else {
                    objects.add(id);
                }
            }
        });
        return !objects.isEmpty();
    }

    /**
     * Returns the elements an undo takes away whole.
     *
     * @param plan the plan
     * @return their paths, in order
     */
    @NotNull
    private static List<String> removedElements(@NotNull final DocumentPlan plan) {
        final List<String> removed = new ArrayList<>();
        plan.leaves().forEach((path, decision) -> {
            if (decision instanceof final UnitDecision.Undo undo && undo.target() == null
                    && JsonPaths.isElementId(DocumentPlan.path(path))) {
                removed.add(path.substring(0, path.length() - "/id".length()));
            }
        });
        return removed;
    }

    /**
     * Leaves every value of an element as it is.
     *
     * @param plan    the plan
     * @param element the element's path
     * @param by      the write that keeps it
     */
    private static void leaveWhole(@NotNull final DocumentPlan plan,
                                   @NotNull final String element,
                                   @NotNull final UnitWrite by) {
        for (final String path : List.copyOf(plan.leaves().keySet())) {
            if (path.startsWith(element + "/") && plan.leaves().get(path) instanceof UnitDecision.Undo) {
                plan.leaf(path, new UnitDecision.Leave(by));
            }
        }
    }

    /**
     * Returns the kind of a part key, if the type knows it.
     *
     * @param parts the type's parts
     * @param key   the key
     * @return the kind, or {@code null}
     */
    @Nullable
    static PartKind<?> kindOf(@NotNull final DocumentParts<?, ?> parts, @NotNull final String key) {
        return PartKey.isValid(key) ? parts.kind(PartKey.of(key).kind()).orElse(null) : null;
    }

    /**
     * Returns the layer prefix of a part key, {@code kind/layer/}.
     *
     * @param key the key, {@code kind/layer/x,y}
     * @return the prefix
     */
    @NotNull
    static String layerOf(@NotNull final String key) {
        return key.substring(0, key.lastIndexOf('/') + 1);
    }

    /**
     * Reads the cells of a chunk.
     *
     * @param chunk the chunk's content, or {@code null} for a chunk that holds nothing
     * @return the cells, a fresh array
     */
    @NotNull
    static int[] cellsOf(@Nullable final JsonNode chunk) {
        if (chunk == null || !chunk.path("cells").isString()) {
            return new int[GridChunk.CELLS];
        }
        return GridChunk.valuesOf(chunk.get("cells").stringValue());
    }

    /**
     * Returns a cell's value as JSON.
     *
     * @param value the value, as the grid stores it
     * @return the value as an unsigned number
     */
    @NotNull
    static JsonNode cell(final int value) {
        return NODES.numberNode(Integer.toUnsignedLong(value));
    }
}
