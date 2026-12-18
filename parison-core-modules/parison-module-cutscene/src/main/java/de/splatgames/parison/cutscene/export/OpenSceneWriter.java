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

package de.splatgames.parison.cutscene.export;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.cutscene.api.export.ExportedCastMember;
import de.splatgames.parison.cutscene.api.export.ExportedOutcome;
import de.splatgames.parison.cutscene.api.export.ExportedScene;
import de.splatgames.parison.cutscene.api.export.ExportedSpot;
import de.splatgames.parison.cutscene.api.export.ExportedStep;
import de.splatgames.parison.cutscene.api.export.ExportedText;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.api.step.SceneChange;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.step.KnownSteps;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.check.Severity;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.npc.api.speech.TextSlot;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.effect.Effect;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import tools.jackson.core.util.DefaultIndenter;
import tools.jackson.core.util.DefaultPrettyPrinter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Writes one scene in the open format. Every object is written with its keys in alphabetical order and every list in
 * stored order, so the same scene gives the same bytes whatever order modules and kinds were loaded in.
 *
 * <p>Used once, on one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OpenSceneWriter {

    /**
     * Writes the files.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Indents objects with two spaces and a line feed, whatever the platform's line separator, so a project exports
     * to the same bytes everywhere.
     */
    private static final DefaultPrettyPrinter PRETTY_PRINTER = new DefaultPrettyPrinter()
            .withObjectIndenter(new DefaultIndenter("  ", "\n"));

    /**
     * Where a problem of the check lies when it is about a step.
     */
    @NotNull
    private static final Pattern STEP = Pattern.compile("^/steps/\\{([^}]*)}");

    /**
     * The languages a problem is written in.
     */
    @NotNull
    private static final List<String> LANGUAGES = List.of("en", "de", "ja");

    /**
     * The scene.
     */
    @NotNull
    private final ExportedScene scene;

    /**
     * The kinds of steps there are.
     */
    @NotNull
    private final KnownSteps kinds;

    /**
     * The steps each note is about.
     */
    @NotNull
    private final Map<ExportNote, SortedSet<String>> notes = new TreeMap<>();

    /**
     * The words of each language by text key.
     */
    @NotNull
    private final Map<String, Map<String, String>> strings = new TreeMap<>();

    /**
     * The kinds no core kind is, by name.
     */
    @NotNull
    private final SortedSet<String> adds = new TreeSet<>();

    /**
     * What a reader must understand to play the scene.
     */
    @NotNull
    private final SortedSet<String> requires = new TreeSet<>();

    /**
     * Creates a writer.
     *
     * @param scene the scene
     * @param kinds the kinds of steps there are
     */
    OpenSceneWriter(@NotNull final ExportedScene scene, @NotNull final KnownSteps kinds) {
        this.scene = scene;
        this.kinds = kinds;
    }

    /**
     * Writes the files.
     *
     * @param found     what the check found
     * @param confirmed the yes somebody gave to the flashing the check found, kept with the scene
     * @return the scene file and the files of words
     */
    @NotNull
    FileSet write(@NotNull final List<Problem> found, @NotNull final Optional<String> confirmed) {
        final ArrayNode steps = this.steps(this.scene.steps(), false);
        final ArrayNode lost = JSON.createArrayNode();
        for (final ExportedStep step : SceneExporter.lost(this.scene, this.kinds, this.scene.names())) {
            this.note(ExportNote.STEP_LOST, step.id());
            lost.add(this.step(step, true));
        }
        final ObjectNode root = JSON.createObjectNode();
        root.put("format", OpenSceneFormat.FORMAT);
        root.put("version", OpenSceneFormat.VERSION);
        root.set("scene", this.sceneNode());
        root.set("cast", this.cast());
        root.set("keys", this.keys());
        root.set("steps", steps);
        root.set("lost", lost);
        root.set("problems", this.problems(found));
        root.set("adds", strings(this.adds));
        root.set("requires", strings(this.requires));
        confirmed.ifPresent(token -> root.putObject("flashing").put("confirmed", token));
        final FileSet.Builder files = FileSet.builder().text(OpenSceneFormat.SCENE_FILE, text(root));
        final Map<String, ObjectNode> byLanguage = new TreeMap<>();
        this.strings.forEach((key, words) -> words.forEach((language, text) -> {
            if (!text.isBlank()) {
                byLanguage.computeIfAbsent(language, ignored -> JSON.createObjectNode()).put(key, text);
            }
        }));
        byLanguage.forEach((language, words) -> files.text("strings/" + language + ".json", text(words)));
        return files.build();
    }

    /**
     * Returns the scene's own settings: everything stored but the steps, which follow on their own.
     *
     * @return the scene node
     */
    @NotNull
    private ObjectNode sceneNode() {
        final ObjectNode node = JSON.createObjectNode();
        node.put("id", this.scene.id());
        node.put("name", this.scene.name());
        final ObjectNode stored = (ObjectNode) encode(Scene.CODEC, this.scene.scene());
        stored.remove("steps");
        node.set("stored", stored);
        return node;
    }

    /**
     * Returns the cast with the keys of their characters and where they start.
     *
     * @return the cast
     */
    @NotNull
    private ArrayNode cast() {
        final ArrayNode cast = JSON.createArrayNode();
        for (final ExportedCastMember member : this.scene.cast()) {
            final ObjectNode node = cast.addObject();
            node.put("id", member.stored().id());
            node.put("key", member.key());
            member.start().ifPresent(start -> node.set("start", spot(start)));
        }
        return cast;
    }

    /**
     * Returns the keys of the flags and variables of the world by their ids.
     *
     * @return the keys; empty when nothing is known of the world
     */
    @NotNull
    private ObjectNode keys() {
        final ObjectNode keys = JSON.createObjectNode();
        if (this.scene.names() instanceof final ProjectNames project) {
            keys.set("flags", JSON.valueToTree(new TreeMap<>(project.flags())));
            keys.set("variables", JSON.valueToTree(new TreeMap<>(project.variables())));
        }
        return keys;
    }

    /**
     * Writes steps.
     *
     * @param steps the steps
     * @param apart whether they are written apart from the tree
     * @return the nodes
     */
    @NotNull
    private ArrayNode steps(@NotNull final List<ExportedStep> steps, final boolean apart) {
        final ArrayNode nodes = JSON.createArrayNode();
        steps.forEach(step -> nodes.add(this.step(step, apart)));
        return nodes;
    }

    /**
     * Writes one step: what is stored, its texts by key, its changes and its outcomes with the steps in them.
     *
     * @param step  the step
     * @param apart whether it is written apart from the tree, so it keeps where it was stored
     * @return the node
     */
    @NotNull
    private ObjectNode step(@NotNull final ExportedStep step, final boolean apart) {
        final ObjectNode node = JSON.createObjectNode();
        final JsonNode stored = encode(SceneStep.CODEC, step.stored());
        stored.properties().forEach(field -> {
            if (!field.getKey().equals("step") && (apart || !field.getKey().equals("in"))) {
                node.set(field.getKey(), field.getValue());
            }
        });
        final JsonNode payload = stored.path("step");
        node.set("kind", payload.path(ContributedPayload.TYPE_FIELD));
        node.set("version", payload.path(ContributedPayload.VERSION_FIELD));
        node.set("data", payload.path(ContributedPayload.DATA_FIELD));
        if (!payload.isObject()) {
            node.remove(List.of("kind", "version", "data"));
        }
        final Optional<ContributedPayload> data = step.stored().payload();
        data.filter(known -> !OpenSceneFormat.core(known)).ifPresent(added -> this.adds.add(added.type().toString()));
        final Optional<StepKind> kind = data.flatMap(this.kinds::reading);
        if (kind.isEmpty()) {
            this.note(data.flatMap(this.kinds::kindOf).isPresent() ? ExportNote.CHANGES_UNKNOWN
                    : ExportNote.KIND_UNKNOWN, step.id());
            node.put("changes", "unknown");
            return node;
        }
        final ObjectNode texts = node.putObject("texts");
        for (final TextSlot slot : kind.get().texts(data.get())) {
            texts.put(slot.name(), this.text(step.text(slot.name()), step.id()));
        }
        if (stored.has("when")) {
            this.requires.add("conditions");
        }
        if (stored.has("start")) {
            this.requires.add("timing");
        }
        final boolean unknown = SceneExporter.dependsOnMoment(step, this.kinds, this.scene.scene());
        node.set("changes", this.changes(step, step.changes(), unknown));
        if (!step.outcomes().isEmpty()) {
            this.requires.add("outcomes");
            final ArrayNode outcomes = node.putArray("outcomes");
            for (final ExportedOutcome outcome : step.outcomes()) {
                final ObjectNode written = outcomes.addObject();
                written.put("id", outcome.id());
                if (!outcome.when().equals(Condition.ALWAYS)) {
                    this.requires.add("conditions");
                    written.set("when", encode(Condition.CODEC, outcome.when()));
                }
                outcome.text().ifPresent(text -> written.put("text", this.text(text, step.id())));
                written.set("changes", this.changes(step, outcome.changes(), unknown));
                written.set("steps", this.steps(outcome.steps(), apart));
            }
        }
        return node;
    }

    /**
     * Writes changes, or {@code "unknown"} with a note when they are not known.
     *
     * @param step    the step they belong to
     * @param changes the changes
     * @param unknown whether they depend on the moment
     * @return the node
     */
    @NotNull
    private JsonNode changes(@NotNull final ExportedStep step, @NotNull final List<SceneChange> changes,
                             final boolean unknown) {
        if (unknown || changes.stream().anyMatch(change -> change.as(SceneChange.UNKNOWN).isPresent())) {
            this.note(ExportNote.CHANGES_UNKNOWN, step.id());
            return JSON.getNodeFactory().stringNode("unknown");
        }
        final ArrayNode nodes = JSON.createArrayNode();
        for (final SceneChange change : changes) {
            final ObjectNode node = nodes.addObject();
            change.as(SceneChange.WORLD).ifPresent(effect -> node.set("world", encode(Effect.CODEC, effect)));
            change.as(SceneChange.PLACED).ifPresent(placed -> {
                node.put("placed", placed.who());
                node.set("at", this.spot(step, placed.at()));
                placed.facing().ifPresent(facing -> node.put("facing", facing.name().toLowerCase(Locale.ROOT)));
            });
            change.as(SceneChange.TURNED).ifPresent(turned -> {
                node.put("turned", turned.who());
                turned.facing().ifPresent(facing -> node.put("facing", facing.name().toLowerCase(Locale.ROOT)));
                turned.toward().ifPresent(toward -> node.set("toward", this.spot(step, toward)));
            });
            change.as(SceneChange.LEFT).ifPresent(who -> node.put("left", who));
            change.as(SceneChange.MAP).ifPresent(map -> node.put("map", map.id()));
        }
        return nodes;
    }

    /**
     * Writes a spot as stored, with where it lies on its map if that is known.
     *
     * @param step the step it belongs to
     * @param spot the spot
     * @return the node
     */
    @NotNull
    private JsonNode spot(@NotNull final ExportedStep step, @NotNull final Spot spot) {
        final ObjectNode node = (ObjectNode) encode(Spot.CODEC, spot);
        step.spot(spot).ifPresent(on -> node.set("on", spot(on)));
        return node;
    }

    /**
     * Writes where a spot lies: map, pixels, and cell, place and layer where known.
     *
     * @param spot the spot
     * @return the node
     */
    @NotNull
    private static ObjectNode spot(@NotNull final ExportedSpot spot) {
        final ObjectNode node = JSON.createObjectNode();
        node.put("map", spot.map().id());
        node.put("x", spot.x());
        node.put("y", spot.y());
        spot.cell().ifPresent(cell -> node.putArray("cell").add(cell.x()).add(cell.y()));
        spot.place().ifPresent(place -> node.put("place", place));
        spot.layer().ifPresent(layer -> node.put("layer", layer));
        return node;
    }

    /**
     * Keeps the words of a text, and notes a text without words.
     *
     * @param text the text
     * @param step the step it belongs to
     * @return its key
     */
    @NotNull
    private String text(@NotNull final ExportedText text, @NotNull final String step) {
        if (text.texts().values().stream().allMatch(String::isBlank)) {
            this.note(ExportNote.TEXT_MISSING, step);
        }
        this.strings.merge(text.key(), text.texts(), (old, added) -> old);
        return text.key();
    }

    /**
     * Notes something about a step.
     *
     * @param note the note
     * @param step the id of the step
     */
    private void note(@NotNull final ExportNote note, @NotNull final String step) {
        this.notes.computeIfAbsent(note, ignored -> new TreeSet<>()).add(step);
    }

    /**
     * Writes the problems: what the check found and what the format noticed, in a fixed order.
     *
     * @param found what the check found
     * @return the nodes
     */
    @NotNull
    private ArrayNode problems(@NotNull final List<Problem> found) {
        final List<ObjectNode> problems = new ArrayList<>();
        for (final Problem problem : found) {
            final String place = problem.place().path().toString();
            final Matcher step = STEP.matcher(place);
            final ObjectNode node = problem(problem.code(), problem.severity(), step.find() ? List.of(step.group(1))
                    : List.of());
            node.put("place", place);
            final ObjectNode message = node.putObject("message");
            LANGUAGES.forEach(language -> message.put(language, problem.messageIn(language)));
            problems.add(node);
        }
        this.notes.forEach((note, steps) -> {
            final ObjectNode node = problem(note.code(), note.severity(), List.copyOf(steps));
            final ObjectNode message = node.putObject("message");
            LANGUAGES.forEach(language -> message.put(language, note.message().in(language)));
            problems.add(node);
        });
        problems.sort(Comparator.comparing(OpenSceneWriter::text));
        final ArrayNode nodes = JSON.createArrayNode();
        problems.forEach(nodes::add);
        return nodes;
    }

    /**
     * Starts a problem.
     *
     * @param code     its code
     * @param severity how serious it is
     * @param steps    the steps it is about
     * @return the node
     */
    @NotNull
    private static ObjectNode problem(@NotNull final String code, @NotNull final Severity severity,
                                      @NotNull final List<String> steps) {
        final ObjectNode node = JSON.createObjectNode();
        node.put("code", code);
        node.put("severity", severity.name().toLowerCase(Locale.ROOT));
        final ArrayNode named = node.putArray("steps");
        steps.forEach(named::add);
        return node;
    }

    /**
     * Writes texts as a list.
     *
     * @param texts the texts
     * @return the node
     */
    @NotNull
    private static ArrayNode strings(@NotNull final SortedSet<String> texts) {
        final ArrayNode node = JSON.createArrayNode();
        texts.forEach(node::add);
        return node;
    }

    /**
     * Encodes a value with its stored codec.
     *
     * @param codec the codec
     * @param value the value
     * @param <T>   its type
     * @return the JSON
     * @throws IllegalStateException if the codec cannot write the value
     */
    @NotNull
    private static <T> JsonNode encode(@NotNull final Codec<T> codec, @NotNull final T value) {
        return codec.encodeStart(JsonNodeOps.INSTANCE, value).result()
                .orElseThrow(() -> new IllegalStateException("cannot write " + value));
    }

    /**
     * Writes JSON with every object's keys in alphabetical order, indented, ending in a line break.
     *
     * @param node the JSON
     * @return the text
     */
    @NotNull
    private static String text(@NotNull final JsonNode node) {
        return JSON.writer().with(PRETTY_PRINTER).writeValueAsString(sorted(node)) + "\n";
    }

    /**
     * Copies JSON with every object's keys in alphabetical order.
     *
     * @param node the JSON
     * @return the copy
     */
    @NotNull
    private static JsonNode sorted(@NotNull final JsonNode node) {
        if (node.isObject()) {
            final ObjectNode copy = JSON.createObjectNode();
            new TreeMap<>(node.properties().stream().collect(Collectors.toMap(Map.Entry::getKey,
                    Map.Entry::getValue))).forEach((key, value) -> copy.set(key, sorted(value)));
            return copy;
        }
        if (node.isArray()) {
            final ArrayNode copy = JSON.createArrayNode();
            node.forEach(element -> copy.add(sorted(element)));
            return copy;
        }
        return node;
    }
}
