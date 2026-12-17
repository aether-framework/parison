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

package de.splatgames.parison.server.content.document.service;

import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.service.parts.PartedStorage;
import de.splatgames.parison.server.content.folder.service.FolderLens;
import de.splatgames.parison.server.content.reference.dto.ReferenceViews;
import de.splatgames.parison.server.content.reference.persistence.ReferenceStore;
import de.splatgames.parison.server.content.reference.service.ReferenceIndex;
import de.splatgames.parison.server.content.reference.service.ReferenceService;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Tells which layers of a document other content still needs, because documents refer to objects on them.
 *
 * <p>Only object kinds a reference kind guards count, and only documents the person sees, as everywhere else.
 * References that objects of the deleted layers hold go with them, so they keep nothing; but a layer that has to stay
 * keeps its objects, and through them every layer those refer to. The answer is therefore complete: a head that lists
 * exactly the named layers besides its own is not refused again.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class LayerUses {

    /**
     * The most documents a refusal names in its sentence; the problem's members name them all.
     */
    private static final int NAMED = 3;

    /**
     * Knows what refers to the objects of a document.
     */
    @NotNull
    private final ReferenceIndex references;

    /**
     * Reads which objects the layers hold.
     */
    @NotNull
    private final PartedStorage parted;

    /**
     * Creates the component.
     *
     * @param references knows what refers to the objects of a document
     * @param parted     reads which objects the layers hold
     * @throws NullPointerException if an argument is {@code null}
     */
    public LayerUses(@NotNull final ReferenceIndex references,
                     @NotNull final PartedStorage parted) {
        this.references = Objects.requireNonNull(references, "references");
        this.parted = Objects.requireNonNull(parted, "parted");
    }

    /**
     * Lists the layers in use that a document's head would lose, over every guarded object kind at once.
     *
     * @param document   the document that holds the layers
     * @param parts      how its type divides into parts
     * @param headBefore the stored head in the current data version
     * @param headAfter  the head to store
     * @param access     what the person may read, with the folders it sees
     * @param user       the person
     * @return each layer that has to stay with its users, by kind and layer id; empty if the head may be stored
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<ReferenceViews.UsedLayer> droppedInUse(@NotNull final DocumentEntity document,
                                                       @NotNull final DocumentParts<?, ?> parts,
                                                       @NotNull final JsonNode headBefore,
                                                       @NotNull final JsonNode headAfter,
                                                       @NotNull final EffectiveAccess access,
                                                       @NotNull final UserEntity user) {
        return this.inUse(document, parts, dropped(parts, headBefore, headAfter), access, user);
    }

    /**
     * Lists the layers of guarded object kinds that a document's head would lose, without asking who uses them.
     *
     * @param parts      how the document's type divides into parts
     * @param headBefore the stored head in the current data version
     * @param headAfter  the head to store
     * @return the layer ids that would go, by the name of their object kind; empty if none would
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static Map<String, Set<String>> dropped(@NotNull final DocumentParts<?, ?> parts,
                                                   @NotNull final JsonNode headBefore,
                                                   @NotNull final JsonNode headAfter) {
        Objects.requireNonNull(parts, "parts");
        Objects.requireNonNull(headBefore, "headBefore");
        Objects.requireNonNull(headAfter, "headAfter");
        final Map<String, Set<String>> dropped = new LinkedHashMap<>();
        for (final PartKind<?> kind : parts.kinds()) {
            if (parts.guardOf(kind.name()).isEmpty()) {
                continue;
            }
            final Optional<Set<String>> before = parts.layersOf(kind.name(), headBefore);
            final Optional<Set<String>> after = before.flatMap(ignored -> parts.layersOf(kind.name(), headAfter));
            after.ifPresent(kept -> {
                final Set<String> going = new TreeSet<>(before.get());
                going.removeAll(kept);
                if (!going.isEmpty()) {
                    dropped.put(kind.name(), Collections.unmodifiableSet(going));
                }
            });
        }
        return Collections.unmodifiableMap(dropped);
    }

    /**
     * Lists the layers in use among some that would go together.
     *
     * @param document the document that holds the layers
     * @param parts    how its type divides into parts
     * @param dropped  the layer ids that would go, by the name of their object kind
     * @param access   what the person may read, with the folders it sees
     * @param user     the person
     * @return each layer that has to stay with its users, by kind and layer id
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<ReferenceViews.UsedLayer> inUse(@NotNull final DocumentEntity document,
                                                @NotNull final DocumentParts<?, ?> parts,
                                                @NotNull final Map<String, Set<String>> dropped,
                                                @NotNull final EffectiveAccess access,
                                                @NotNull final UserEntity user) {
        Objects.requireNonNull(user, "user");
        final Map<String, Map<String, List<ReferenceStore.Located>>> naming = new LinkedHashMap<>();
        dropped.forEach((kind, layers) -> parts.guardOf(kind).ifPresent(guard -> {
            final Map<String, List<ReferenceStore.Located>> byLayer = this.naming(document, kind, guard, layers);
            if (!byLayer.isEmpty()) {
                naming.put(kind, byLayer);
            }
        }));
        if (naming.isEmpty()) {
            return List.of();
        }
        // The lens comes with the access: during an agent's call the actor's own lens is narrowed by its grant,
        // which would hide from the person's check the very documents it is there to find.
        final FolderLens lens = access.folders();
        final Map<String, Set<String>> going = new HashMap<>();
        dropped.forEach((kind, layers) -> going.put(kind, new TreeSet<>(layers)));
        // A layer that stays keeps the references its objects hold, which may keep another layer in turn.
        boolean changed = true;
        while (changed) {
            changed = false;
            for (final Map.Entry<String, Map<String, List<ReferenceStore.Located>>> kind : naming.entrySet()) {
                for (final Map.Entry<String, List<ReferenceStore.Located>> layer : kind.getValue().entrySet()) {
                    if (going.get(kind.getKey()).contains(layer.getKey())
                            && !users(document.id(), layer.getValue(), going, lens, access).isEmpty()) {
                        going.get(kind.getKey()).remove(layer.getKey());
                        changed = true;
                    }
                }
            }
        }
        final List<ReferenceViews.UsedLayer> used = new ArrayList<>();
        naming.forEach((kind, layers) -> layers.forEach((layer, uses) -> {
            if (!going.get(kind).contains(layer)) {
                used.add(new ReferenceViews.UsedLayer(kind, layer, users(document.id(), uses, going, lens, access)));
            }
        }));
        return List.copyOf(used);
    }

    /**
     * Lists the documents that would refer to nothing after an undo takes layers and objects out of a document.
     *
     * @param document   the document that holds them
     * @param parts      how its type divides into parts
     * @param headBefore the stored head in the current data version
     * @param headAfter  the head the undo leaves
     * @param objects    the ids of the objects the undo takes away, by the name of their object kind
     * @param leaving    the documents the same undo moves to the trash, whose references go with them
     * @param access     what the person may read, with the folders it sees
     * @param user       the person
     * @return the documents the person sees that name one of the objects, each once
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    List<ReferenceViews.User> leftBehind(@NotNull final DocumentEntity document,
                                         @NotNull final DocumentParts<?, ?> parts,
                                         @NotNull final JsonNode headBefore,
                                         @NotNull final JsonNode headAfter,
                                         @NotNull final Map<String, Set<String>> objects,
                                         @NotNull final Set<UUID> leaving,
                                         @NotNull final EffectiveAccess access,
                                         @NotNull final UserEntity user) {
        final List<ReferenceViews.User> users = new ArrayList<>(documents(this.droppedInUse(document, parts,
                headBefore, headAfter, access, user)));
        final List<ReferenceStore.Located> naming = new ArrayList<>();
        objects.forEach((kind, ids) -> parts.guardOf(kind).ifPresent(guard -> this.references.toElements(
                document.projectId(), guard.id(), document.id()).stream()
                .filter(reference -> ReferenceKind.elementOf(reference.target()).filter(ids::contains).isPresent())
                .filter(reference -> !reference.documentId().equals(document.id())
                        || objects.values().stream().noneMatch(gone -> gone.contains(ReferenceIndex.holder(
                                reference.path()))))
                .forEach(naming::add)));
        if (!naming.isEmpty()) {
            users.addAll(users(document.id(), naming, Map.of(), access.folders(), access));
        }
        return users.stream().filter(found -> !leaving.contains(found.id())).distinct().toList();
    }

    /**
     * Words why an undo leaves a document alone.
     *
     * @param documents the documents that would refer to nothing, at least one
     * @return the reason, for the person
     */
    @NotNull
    static String kept(@NotNull final List<ReferenceViews.User> documents) {
        return "The undo would take away objects that " + names(documents) + " still refer" + (documents.size() == 1
                ? "s" : "") + " to. Change those references first, then undo again.";
    }

    /**
     * Refuses a head that drops layers in use.
     *
     * @param used the layers that have to stay; nothing is refused if there is none
     * @throws ApiException with status 409 {@link ProblemType#EDIT_REFUSED}, the member {@code usedLayers} with the
     *                      layers and the member {@code documents} with every document that uses one of them
     */
    static void refuse(@NotNull final List<ReferenceViews.UsedLayer> used) {
        if (used.isEmpty()) {
            return;
        }
        final List<ReferenceViews.User> documents = documents(used);
        throw ApiException.conflict(ProblemType.EDIT_REFUSED, (used.size() == 1 ? "A deleted layer holds objects that "
                : "Deleted layers hold objects that ") + names(documents) + " still refer" + (documents.size() == 1
                ? "s" : "") + " to. Change those references first.").with("documents", documents).with("usedLayers",
                used);
    }

    /**
     * Refuses an agent's head that drops layers which documents outside the agent's reach still use.
     *
     * <p>The agent acts for a person and may not break more than that person's own save could. The documents are not
     * named, since the agent may not read them; only the layers are.
     *
     * @param used the layers the person's own save would have to keep; nothing is refused if there is none
     * @throws ApiException with status 409 {@link ProblemType#EDIT_REFUSED} and the member {@code layers} with the ids
     *                      of the layers that have to stay
     */
    static void refuseUnseen(@NotNull final List<ReferenceViews.UsedLayer> used) {
        if (used.isEmpty()) {
            return;
        }
        throw ApiException.conflict(ProblemType.EDIT_REFUSED, (used.size() == 1 ? "A deleted layer holds objects that "
                : "Deleted layers hold objects that ") + "documents this agent may not read still refer to. The "
                + "person it acts for changes those references first.").with("layers", used.stream()
                .map(ReferenceViews.UsedLayer::layer).distinct().toList());
    }

    /**
     * Returns the documents that use layers, each once.
     *
     * @param used the layers
     * @return the documents, in the order the layers name them
     */
    @NotNull
    @Unmodifiable
    static List<ReferenceViews.User> documents(@NotNull final List<ReferenceViews.UsedLayer> used) {
        return used.stream().flatMap(layer -> layer.documents().stream()).distinct().toList();
    }

    /**
     * Words the names of documents for a sentence.
     *
     * @param documents the documents, at least one
     * @return the names, at most {@value #NAMED} of them and how many more there are
     */
    @NotNull
    private static String names(@NotNull final List<ReferenceViews.User> documents) {
        final List<String> words = new ArrayList<>(documents.stream().limit(NAMED).map(user -> "“" + user.name()
                + "”").toList());
        if (documents.size() > NAMED) {
            words.add((documents.size() - NAMED) + " more");
        }
        final String last = words.removeLast();
        return words.isEmpty() ? last : String.join(", ", words) + " and " + last;
    }

    /**
     * Finds the references to objects of layers, by the layer that holds the object.
     *
     * @param document the document that holds the layers
     * @param kind     the name of the object kind
     * @param guard    the reference kind that guards it
     * @param layers   the layer ids
     * @return the references, by layer id in the order given; layers nothing names are left out
     */
    @NotNull
    private Map<String, List<ReferenceStore.Located>> naming(@NotNull final DocumentEntity document,
                                                             @NotNull final String kind,
                                                             @NotNull final ReferenceKind guard,
                                                             @NotNull final Set<String> layers) {
        final Map<String, List<ReferenceStore.Located>> byElement = new HashMap<>();
        for (final ReferenceStore.Located reference : this.references.toElements(document.projectId(), guard.id(),
                document.id())) {
            ReferenceKind.elementOf(reference.target()).ifPresent(element -> byElement.computeIfAbsent(element,
                    ignored -> new ArrayList<>()).add(reference));
        }
        if (byElement.isEmpty()) {
            // The usual answer: nothing refers to the document's objects, so no bucket is read.
            return Map.of();
        }
        final Map<String, List<ReferenceStore.Located>> byLayer = new LinkedHashMap<>();
        for (final String layer : layers) {
            final List<ReferenceStore.Located> uses = new ArrayList<>();
            for (final String object : this.parted.objectIds(document.id(), kind, Set.of(layer))) {
                uses.addAll(byElement.getOrDefault(object, List.of()));
            }
            if (!uses.isEmpty()) {
                byLayer.put(layer, List.copyOf(uses));
            }
        }
        return byLayer;
    }

    /**
     * Returns the documents the person sees behind references, leaving out references that go with deleted layers.
     *
     * @param self       the document that holds the layers
     * @param references the references
     * @param going      the layers that go, by the name of their object kind
     * @param lens       what the person sees
     * @param access     what the person may read
     * @return the documents, each once, by name
     */
    @NotNull
    @Unmodifiable
    private static List<ReferenceViews.User> users(@NotNull final UUID self,
                                                   @NotNull final List<ReferenceStore.Located> references,
                                                   @NotNull final Map<String, Set<String>> going,
                                                   @NotNull final FolderLens lens,
                                                   @NotNull final EffectiveAccess access) {
        return ReferenceService.visibleUsers(lens, access, references.stream()
                .filter(reference -> !reference.documentId().equals(self) || !goes(reference.partKey(), going))
                .map(reference -> new ReferenceStore.Use(reference.target(), null, reference.documentId(),
                        reference.folderId(), reference.name(), reference.moduleId(), reference.typeName()))
                .sorted(Comparator.comparing(ReferenceStore.Use::name)
                        .thenComparing(ReferenceStore.Use::documentId)).toList());
    }

    /**
     * Tells whether a part goes with deleted layers.
     *
     * @param part  the part's key, {@code <kind>/<layer>/<bucket>} for an object bucket
     * @param going the layers that go, by the name of their object kind
     * @return {@code true} if the part belongs to one of the layers
     */
    private static boolean goes(@NotNull final String part, @NotNull final Map<String, Set<String>> going) {
        final int kind = part.indexOf('/');
        final int layer = part.indexOf('/', kind + 1);
        return kind > 0 && layer > 0 && going.getOrDefault(part.substring(0, kind), Set.of()).contains(
                part.substring(kind + 1, layer));
    }
}
