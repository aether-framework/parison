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

package de.splatgames.parison.dialog.document;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.reference.ActivityRef;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.reference.ExpressionRef;
import de.splatgames.parison.npc.api.reference.PartRef;
import de.splatgames.parison.npc.api.reference.PlanRef;
import de.splatgames.parison.npc.api.reference.RigRef;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.npc.api.speech.Choice;
import de.splatgames.parison.npc.api.speech.Line;
import de.splatgames.parison.npc.api.speech.Participant;
import de.splatgames.parison.translation.api.SpeakerRef;
import de.splatgames.parison.translation.api.StringRef;
import de.splatgames.parison.translation.api.TranslationApi;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.declaration.VariableRef;
import de.splatgames.parison.world.api.effect.Effect;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * Finds the references in the parts of a conversation that are kept without being understood: a node of a newer kind, a
 * malformed choice, a participant nobody can read and every field this version does not know. What the codec
 * understands marks its references itself, and the data of a node another module brought belongs to that module.
 *
 * <p>A reference is known by its form: {@code {"asset": ...}} is a file, {@code {"document": ...}} a document, and an
 * object such as {@code {"world": {"document": ...}, "flag": ...}} something inside a document. A plain text is never
 * taken for one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DialogReferences {

    /**
     * The references to a document of one type or to something inside it. Where two forms fit, the one with more fields
     * says more.
     */
    @NotNull
    @Unmodifiable
    private static final List<Form<?>> FORMS = List.of(
            new Form<>(MapApi.LOCATION_KIND, LocationRef.CODEC, LocationRef::target),
            new Form<>(NpcApi.ACTIVITY_KIND, ActivityRef.CODEC, ActivityRef::target),
            new Form<>(NpcApi.EXPRESSION_KIND, ExpressionRef.CODEC, ExpressionRef::target),
            new Form<>(NpcApi.PART_KIND, PartRef.CODEC, PartRef::target),
            new Form<>(NpcApi.PLAN_KIND, PlanRef.CODEC, PlanRef::target),
            new Form<>(TranslationApi.STRING_KIND, StringRef.CODEC, StringRef::target),
            new Form<>(WorldApi.FLAG_KIND, FlagRef.CODEC, FlagRef::target),
            new Form<>(WorldApi.VARIABLE_KIND, VariableRef.CODEC, VariableRef::target),
            new Form<>(NpcApi.ARCHETYPE_KIND, ArchetypeRef.CODEC, ArchetypeRef::target),
            new Form<>(NpcApi.CHARACTER_KIND, CharacterRef.CODEC, CharacterRef::target),
            new Form<>(NpcApi.RIG_KIND, RigRef.CODEC, RigRef::target),
            new Form<>(TranslationApi.SPEAKER_KIND, SpeakerRef.CODEC, SpeakerRef::target));

    /**
     * What was found so far.
     */
    @NotNull
    private final List<FoundReference> found = new ArrayList<>();

    /**
     * Starts a search.
     */
    private DialogReferences() {
    }

    /**
     * Finds the references nothing else finds.
     *
     * @param part       ignored: a conversation is stored whole
     * @param content    the conversation, as it is stored
     * @param extensions ignored: no other module says what an unread part means
     * @return the references with the paths of their values
     */
    @NotNull
    @Unmodifiable
    static List<FoundReference> find(@NotNull final Optional<PartKey> part, @NotNull final JsonNode content,
                                     @NotNull final Extensions extensions) {
        final DialogReferences search = new DialogReferences();
        for (final Map.Entry<String, JsonNode> field : content.properties()) {
            final String path = path("", field.getKey());
            final JsonNode value = field.getValue();
            if (value.isArray() && "cast".equals(field.getKey())) {
                for (int index = 0; index < value.size(); index++) {
                    search.participant(path + "/" + index, value.get(index));
                }
            } else if (value.isArray() && "nodes".equals(field.getKey())) {
                for (int index = 0; index < value.size(); index++) {
                    search.node(path + "/" + index, value.get(index));
                }
            } else {
                search.shapes(path, value);
            }
        }
        return List.copyOf(search.found);
    }

    /**
     * Searches what is not understood of somebody in the cast.
     *
     * @param path the participant's path
     * @param node the participant, as it is stored
     */
    private void participant(@NotNull final String path, @NotNull final JsonNode node) {
        final Optional<Participant> read = DocumentJson.tryDecode(Participant.CODEC, node);
        if (read.isEmpty()) {
            this.shapes(path, node);
            return;
        }
        final Set<String> unknown = read.get().unknownFields();
        this.fields(path, node, unknown);
        for (final Map.Entry<String, JsonNode> field : node.path("who").properties()) {
            if (unknown.contains("who." + field.getKey())) {
                this.shapes(path(path + "/who", field.getKey()), field.getValue());
            }
        }
    }

    /**
     * Searches what is not understood of a node.
     *
     * @param path the node's path
     * @param node the node, as it is stored
     */
    private void node(@NotNull final String path, @NotNull final JsonNode node) {
        final DialogNode read;
        try {
            read = DocumentJson.readNode(node);
        } catch (final IllegalArgumentException unreadable) {
            this.shapes(path, node);
            return;
        }
        this.fields(path, node, read.unknown().keySet());
        read.in().ifPresent(place -> this.fields(path + "/in", node.get("in"), place.unknown().keySet()));
        switch (read.body()) {
            case final NodeBody.Unknown body -> this.fields(path, node, body.raw().propertyNames());
            case NodeBody.Said(final Line line) ->
                    this.fields(path + "/line", node.get("line"), line.unknownFields());
            case NodeBody.Changes(final List<Effect> effects) ->
                    this.effects(path + "/effects", node.get("effects"), effects);
            case NodeBody.Asked(final Choice choice) -> {
                this.fields(path + "/choice", node.get("choice"), choice.unknownFields());
                for (int index = 0; index < choice.answers().size(); index++) {
                    final Answer answer = choice.answers().get(index);
                    final String place = path + "/choice/answers/" + index;
                    final JsonNode stored = node.get("choice").get("answers").get(index);
                    this.fields(place, stored, answer.unknownFields());
                    this.effects(place + "/effects", stored.path("effects"), answer.effects());
                }
            }
            case final NodeBody.Added added -> {
                // Its module says what its data means.
            }
            case final NodeBody.IfBlock understood -> {
                // The condition marks its references.
            }
            case final NodeBody.Calls understood -> {
                // The scene is marked.
            }
            case final NodeBody.Jump understood -> {
                // Names a node of the same conversation.
            }
            case final NodeBody.End understood -> {
                // Holds nothing.
            }
        }
    }

    /**
     * Searches what is not understood of effects.
     *
     * @param path   the path of the list
     * @param stored the list, as it is stored
     * @param read   the same effects, as they were read
     */
    private void effects(@NotNull final String path, @NotNull final JsonNode stored,
                         @NotNull final List<Effect> read) {
        for (int index = 0; index < read.size(); index++) {
            this.fields(path + "/" + index, stored.path(index), read.get(index).unknownFields());
        }
    }

    /**
     * Searches some fields of an object.
     *
     * @param path  the object's path
     * @param node  the object
     * @param names the names of the fields
     */
    private void fields(@NotNull final String path, @NotNull final JsonNode node,
                        @NotNull final Collection<String> names) {
        for (final String name : names) {
            if (node.has(name)) {
                this.shapes(path(path, name), node.get(name));
            }
        }
    }

    /**
     * Searches everything below a value by the form of what it holds.
     *
     * @param path the value's path
     * @param node the value
     */
    private void shapes(@NotNull final String path, @NotNull final JsonNode node) {
        final Deque<Map.Entry<String, JsonNode>> open = new ArrayDeque<>();
        open.add(Map.entry(path, node));
        while (!open.isEmpty()) {
            final Map.Entry<String, JsonNode> next = open.remove();
            final JsonNode value = next.getValue();
            final Set<String> taken = this.take(next.getKey(), value);
            for (final Map.Entry<String, JsonNode> field : value.properties()) {
                if (!taken.contains(field.getKey()) && field.getValue().isContainer()) {
                    open.add(Map.entry(path(next.getKey(), field.getKey()), field.getValue()));
                }
            }
            for (int index = 0; value.isArray() && index < value.size(); index++) {
                if (value.get(index).isContainer()) {
                    open.add(Map.entry(next.getKey() + "/" + index, value.get(index)));
                }
            }
        }
    }

    /**
     * Takes an object as a reference, if it has the form of one.
     *
     * @param path the object's path
     * @param node the object
     * @return the fields that make the reference; empty if it is none
     */
    @NotNull
    @Unmodifiable
    private Set<String> take(@NotNull final String path, @NotNull final JsonNode node) {
        final Set<String> names = Set.copyOf(node.propertyNames());
        if (names.equals(Set.of("document"))) {
            DocumentJson.tryDecode(DocumentRef.CODEC, node).ifPresent(document -> this.found.add(
                    new FoundReference(ReferenceKind.DOCUMENT.id(), document.id(), null, path)));
            return names;
        }
        if (names.contains("asset") && Set.of("asset", "revision").containsAll(names)) {
            DocumentJson.tryDecode(AssetRef.CODEC, node).ifPresent(asset -> this.found.add(
                    new FoundReference(ReferenceKind.ASSET.id(), asset.asset().toString(), asset.revision(), path)));
            return names;
        }
        if (node.valueStream().noneMatch(value -> value.path("document").isString())) {
            return Set.of();
        }
        for (final Form<?> form : FORMS) {
            final Set<String> taken = form.take(node, path, this.found);
            if (!taken.isEmpty()) {
                return taken;
            }
        }
        return Set.of();
    }

    /**
     * Returns the path of a field.
     *
     * @param parent the path of the object
     * @param name   the field's name
     * @return the path as a JSON pointer
     */
    @NotNull
    private static String path(@NotNull final String parent, @NotNull final String name) {
        return parent + "/" + name.replace("~", "~0").replace("/", "~1");
    }

    /**
     * The form of a reference to a document of one type or to something inside it.
     *
     * @param <T>    the reference
     * @param kind   its kind
     * @param codec  its codec
     * @param target what it names
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Form<T extends Record>(@NotNull ReferenceKind kind, @NotNull Codec<T> codec,
                                          @NotNull Function<T, String> target) {

        /**
         * Reads an object that may hold more fields than the reference.
         *
         * @param node  the object
         * @param path  its path
         * @param found where the reference is added
         * @return the names of the fields the reference consists of; empty if the object has another form
         */
        @NotNull
        @Unmodifiable
        Set<String> take(@NotNull final JsonNode node, @NotNull final String path,
                         @NotNull final List<FoundReference> found) {
            final Optional<T> read = DocumentJson.tryDecode(this.codec, node);
            if (read.isEmpty()) {
                return Set.of();
            }
            found.add(new FoundReference(this.kind.id(), this.target.apply(read.get()), null, path));
            return this.codec.encodeStart(JsonNodeOps.INSTANCE, read.get()).result()
                    .map(written -> Set.copyOf(written.propertyNames())).orElseThrow();
        }
    }
}
