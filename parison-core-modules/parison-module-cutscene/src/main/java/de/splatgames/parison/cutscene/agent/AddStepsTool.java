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

package de.splatgames.parison.cutscene.agent;

import de.splatgames.parison.cutscene.agent.SceneAgents.AddSteps;
import de.splatgames.parison.cutscene.agent.SceneAgents.AddedStep;
import de.splatgames.parison.cutscene.agent.SceneAgents.AddedSteps;
import de.splatgames.parison.cutscene.agent.SceneAgents.NewStep;
import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.If;
import de.splatgames.parison.cutscene.api.core.Memory;
import de.splatgames.parison.cutscene.api.scene.Inside;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.scene.StepStart;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.api.step.StepKinds;
import de.splatgames.parison.cutscene.api.step.StepLength;
import de.splatgames.parison.cutscene.step.KnownSteps;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.module.api.field.FieldViolation;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.npc.api.speech.PartId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Adds steps of any kind to a scene, {@code core.cutscene.scene_steps_add}, by the rules the scene editor keeps: a
 * place that is there, no deeper than steps may lie, no more steps than a scene holds, a choice with no more answers
 * than a choice offers, and a start with or after a step that comes earlier in the same place. A step whose fields are
 * not all filled in yet is added all the same, as in the editor, and the answer names what it still needs; a step
 * without fields is added as the editor adds a new one, empty, while fields given must fit its kind.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AddStepsTool implements ToolProvider<AddSteps, AddedSteps> {

    /**
     * How deep a place may lie in the outcomes of other steps for a new step to come into it, as the editor counts:
     * a place in an outcome of a step of the scene itself lies 1 deep.
     */
    static final int MOST_DEPTH = 8;

    /**
     * The lengths that leave the author nothing to set, as the editor's timing shows them: such a step takes no time
     * or takes it from one of its fields.
     */
    @NotNull
    private static final Set<StepLength.Kind> FIXED_LENGTHS = Set.of(StepLength.Kind.INSTANT, StepLength.Kind.FIELD);

    /**
     * How many steps a scene holds.
     */
    static final int MOST_STEPS = 2_000;

    /**
     * How many answers a choice offers.
     */
    static final int MOST_ANSWERS = 8;

    /**
     * The word for the first spot of a place.
     */
    @NotNull
    static final String START = "start";

    /**
     * The word for the step added just before in the same call.
     */
    @NotNull
    static final String PREVIOUS = "previous";

    /**
     * Reads the fields an agent gives as text.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Creates the tool.
     */
    AddStepsTool() {
        // Nothing to set up.
    }

    /**
     * Adds the steps.
     *
     * @param call the call
     * @return the version now and the steps added with their new ids, texts and missing fields
     * @throws ToolFailure if the scene is not one the caller may change, the version is not the scene's, or a step or
     *                     its place breaks a rule of the editor; nothing is written then
     */
    @NotNull
    @Override
    public ToolResult<AddedSteps> call(@NotNull final ToolCall<AddSteps> call) throws ToolFailure {
        final AddSteps input = call.input();
        if (input.steps().isEmpty()) {
            throw new ToolFailure("Nothing was written: give at least one step to add");
        }
        final StepKinds kinds = call.services().find(CutsceneApi.KINDS)
                .orElseThrow(() -> new ToolFailure("The Cutscenes module is not on in this project"));
        final KnownSteps known = KnownSteps.of(kinds);
        final List<AddedStep> added = new ArrayList<>();
        return StepChange.apply(call, input.scene(), input.version(), before -> {
            final Inside place = input.in().map(in -> new Inside(in.step(), in.outcome())).orElse(null);
            refusePlace(before, place, known);
            if (before.size() + input.steps().size() > MOST_STEPS) {
                throw new ToolFailure("Nothing was written: a scene holds at most " + MOST_STEPS + " steps, and this "
                        + "one has " + before.size());
            }
            final List<SceneStep> steps = new ArrayList<>(before);
            final List<SceneStep> made = new ArrayList<>();
            for (int index = 0; index < input.steps().size(); index++) {
                made.add(step(input.steps().get(index), index, place, made, known, added));
            }
            final String after = input.after().orElse(null);
            if (after != null && !START.equals(after)) {
                final Optional<SceneStep> sibling = steps.stream().filter(step -> step.id().equals(after)).findFirst();
                if (sibling.isEmpty()) {
                    throw new ToolFailure("Nothing was written: the scene has no step " + after + " to add them after");
                }
                if (!sibling.get().inside().equals(Optional.ofNullable(place))) {
                    throw new ToolFailure("Nothing was written: the step " + after + " is in another place of the "
                            + "scene than the one you add to; give a step of that place, start, or leave it out");
                }
            }
            steps.addAll(at(steps, place, after), made);
            refuseStarts(steps, made);
            return steps;
        }, (version, count) -> new AddedSteps(version, count, List.copyOf(added)));
    }

    /**
     * Makes one new step.
     *
     * @param wanted the step as asked for
     * @param index  where it stands among the steps asked for
     * @param place  the place the steps come into, or {@code null} for the scene itself
     * @param made   the steps made before it in this call
     * @param known  the kinds of steps there are
     * @param added  receives what the answer tells about it
     * @return the step
     * @throws ToolFailure if the kind is unknown, a field given is unknown to the kind or breaks a rule, or a length
     *                     is given for a kind whose length nobody sets
     */
    @NotNull
    private static SceneStep step(@NotNull final NewStep wanted, final int index, @Nullable final Inside place,
                                  @NotNull final List<SceneStep> made, @NotNull final KnownSteps known,
                                  @NotNull final List<AddedStep> added) throws ToolFailure {
        final String which = "step " + (index + 1);
        final StepKind kind = known.all().stream().filter(each -> each.type().id().equals(wanted.kind())).findFirst()
                .orElseThrow(() -> new ToolFailure("Nothing was written: " + which + " has the kind " + wanted.kind()
                        + ", which this project does not know. The kinds are: " + String.join(", ", new TreeSet<>(
                        known.all().stream().map(each -> each.type().id()).toList()))));
        final ObjectNode data = data(wanted, which);
        if (kind.type().equals(CoreSteps.CHOICE.payload())) {
            answers(data, which);
        }
        final ContributedPayload payload = new ContributedPayload(kind.type(), kind.version(), data);
        final List<String> wrong = kind.fields().check(data).stream()
                .filter(violation -> !violation.code().equals(FieldViolation.REQUIRED))
                .map(violation -> violation.path() + ": " + violation.message()).toList();
        if (!wrong.isEmpty()) {
            throw new ToolFailure("Nothing was written: the fields of " + which + " do not fit a step of the kind "
                    + wanted.kind() + " (" + String.join("; ", wrong) + "). " + form(kind));
        }
        final List<Field> missing = kind.missing(payload);
        if (!data.isEmpty() && !fits(kind, data, missing)) {
            throw new ToolFailure("Nothing was written: the fields of " + which + " do not fit a step of the kind "
                    + wanted.kind() + ". " + form(kind));
        }
        if (wanted.length().isPresent() && FIXED_LENGTHS.contains(kind.length().kind())) {
            throw new ToolFailure("Nothing was written: a step of the kind " + wanted.kind() + " has no length of "
                    + "its own to set, so leave length out of " + which);
        }
        final String id = StableIds.next();
        final SceneStep.Builder step = SceneStep.builder(id, payload).inside(place)
                .start(start(wanted, which, made)).holds(wanted.holds().orElse(true));
        wanted.length().ifPresent(step::length);
        wanted.note().filter(note -> !note.isBlank()).ifPresent(step::note);
        added.add(new AddedStep(id, wanted.kind(), kind.texts(payload).stream()
                .map(text -> "step." + id + "." + text.name()).toList(),
                missing.stream().map(Field::id).toList()));
        return step.build();
    }

    /**
     * Tells whether the fields given can be read as a step of a kind, also while some are still missing: the step is
     * read with each missing field filled by its default, or by a stand-in of its type when it has no default, so a
     * value of the wrong form is found though the step is unfinished. A missing field of a custom type has no
     * stand-in, so a step with one cannot be checked and is refused.
     *
     * @param kind    the kind
     * @param data    the fields given
     * @param missing the fields still to fill in
     * @return {@code false} if a field given has a value the kind cannot read, or the step cannot be checked
     */
    private static boolean fits(@NotNull final StepKind kind, @NotNull final ObjectNode data,
                                @NotNull final List<Field> missing) {
        final ObjectNode probe = data.deepCopy();
        for (final Field field : missing) {
            probe.remove(field.id());
            if (field.defaultValue().isPresent()) {
                probe.set(field.id(), field.defaultValue().get().deepCopy());
            } else {
                standIn(field.type()).ifPresent(value -> probe.set(field.id(), value));
            }
        }
        return kind.stepType().read(new ContributedPayload(kind.type(), kind.version(), probe)).isPresent();
    }

    /**
     * Makes a value that stands for a field still missing, only so the other fields can be read.
     *
     * @param type the type of the field
     * @return the value, empty for a custom type
     */
    @NotNull
    private static Optional<JsonNode> standIn(@NotNull final FieldType type) {
        if (type.custom().isPresent()) {
            return Optional.empty();
        }
        return Optional.of(switch (type.kind()) {
            case INT, FLOAT -> JSON.createObjectNode().numberNode(0);
            case BOOL -> JSON.createObjectNode().booleanNode(false);
            case COLOR -> JSON.stringNode("#000000");
            case CHOICE -> JSON.stringNode(type.options().isEmpty() ? "" : type.options().getFirst());
            case FLAGS, LIST -> JSON.createArrayNode();
            case GROUP -> JSON.createObjectNode();
            default -> JSON.stringNode("");
        });
    }

    /**
     * Names the fields a kind of step takes, with their types, so the agent can write its data without an example.
     *
     * @param kind the kind
     * @return a sentence that lists the fields
     */
    @NotNull
    static String form(@NotNull final StepKind kind) {
        if (kind.fields().fields().isEmpty()) {
            return "The kind takes no fields, so leave data out.";
        }
        return "Its fields are: " + kind.fields().fields().stream()
                .map(field -> field.id() + " (" + typeOf(field.type())
                + (field.mandatory() ? ", needed" : "") + ")").collect(Collectors.joining(", ")) + ".";
    }

    /**
     * Describes the type of a field in a few words.
     *
     * @param type the type
     * @return the words, such as {@code text}, {@code choice of a, b} or {@code list of int}
     */
    @NotNull
    private static String typeOf(@NotNull final FieldType type) {
        final String kind = type.kind().name().toLowerCase(Locale.ROOT);
        if (!type.options().isEmpty()) {
            return kind + " of " + String.join(", ", type.options());
        }
        if (type.item().isPresent()) {
            return kind + " of " + typeOf(type.item().get());
        }
        if (!type.fields().isEmpty()) {
            return kind + " of " + type.fields().stream().map(Field::id).collect(Collectors.joining(", "));
        }
        return type.custom().map(custom -> kind + " " + custom).orElse(kind);
    }

    /**
     * Reads the fields of a new step.
     *
     * @param wanted the step as asked for
     * @param which  how the answer names the step
     * @return the fields, an empty object when none were given
     * @throws ToolFailure if the text is no JSON object
     */
    @NotNull
    private static ObjectNode data(@NotNull final NewStep wanted, @NotNull final String which) throws ToolFailure {
        if (wanted.data().isEmpty() || wanted.data().get().isBlank()) {
            return JSON.createObjectNode();
        }
        final JsonNode node;
        try {
            node = JSON.readTree(wanted.data().get());
        } catch (final JacksonException failure) {
            throw new ToolFailure("Nothing was written: the data of " + which + " is no JSON text: "
                    + failure.getOriginalMessage());
        }
        if (!(node instanceof ObjectNode object)) {
            throw new ToolFailure("Nothing was written: the data of " + which + " is a JSON object of its fields");
        }
        return object;
    }

    /**
     * Gives every answer of a choice an id and keeps the rules of answers: at most {@link #MOST_ANSWERS}, ids in the
     * form of a part id, no id twice.
     *
     * @param data  the fields of the choice, changed in place
     * @param which how the answer names the step
     * @throws ToolFailure if an answer breaks a rule
     */
    private static void answers(@NotNull final ObjectNode data, @NotNull final String which) throws ToolFailure {
        final JsonNode answers = data.get("answers");
        if (answers == null) {
            return;
        }
        if (!answers.isArray()) {
            throw new ToolFailure("Nothing was written: the answers of " + which + " are a list of objects");
        }
        if (answers.size() > MOST_ANSWERS) {
            throw new ToolFailure("Nothing was written: a choice offers at most " + MOST_ANSWERS + " answers, and "
                    + which + " has " + answers.size());
        }
        final Set<String> ids = new HashSet<>();
        for (final JsonNode answer : answers) {
            if (!(answer instanceof ObjectNode object)) {
                throw new ToolFailure("Nothing was written: an answer of " + which + " is no JSON object");
            }
            final JsonNode id = object.get("id");
            if (id == null || id.isNull()) {
                object.put("id", StableIds.next());
                continue;
            }
            if (!id.isString() || !PartId.isValid(id.asString())) {
                throw new ToolFailure("Nothing was written: the answer id " + id + " of " + which + " is not lower "
                        + "case letters, digits, - and _ of at most " + PartId.MAX_LENGTH
                        + "; leave it out to get one");
            }
            if (!ids.add(id.asString())) {
                throw new ToolFailure("Nothing was written: two answers of " + which + " have the id " + id);
            }
        }
    }

    /**
     * Returns when a new step starts.
     *
     * @param wanted the step as asked for
     * @param which  how the answer names the step
     * @param made   the steps made before it in this call
     * @return its start
     * @throws ToolFailure if it starts both with and after a step, or names the previous step as the first
     */
    @NotNull
    private static StepStart start(@NotNull final NewStep wanted, @NotNull final String which,
                                   @NotNull final List<SceneStep> made) throws ToolFailure {
        if (wanted.with().isPresent() && wanted.after().isPresent()) {
            throw new ToolFailure("Nothing was written: " + which + " starts either with a step or after one, "
                    + "not both");
        }
        final Optional<String> anchor = wanted.with().or(wanted::after);
        if (anchor.isEmpty()) {
            if (wanted.delay().isPresent() && wanted.delay().get() > 0) {
                throw new ToolFailure("Nothing was written: " + which + " waits a delay only with or after a step");
            }
            return StepStart.IN_TURN;
        }
        String id = anchor.get();
        if (PREVIOUS.equals(id)) {
            if (made.isEmpty()) {
                throw new ToolFailure("Nothing was written: " + which + " is the first step added, so there is no "
                        + "previous step for it to start with or after");
            }
            id = made.getLast().id();
        }
        final StepStart start = wanted.with().isPresent() ? StepStart.with(id) : StepStart.after(id);
        return start.withDelay(wanted.delay().orElse(0));
    }

    /**
     * Refuses a place that is gone or so deep a step may not lie in it, as the editor does.
     *
     * @param steps the steps of the scene
     * @param place the place, or {@code null} for the scene itself
     * @param known the kinds of steps there are
     * @throws ToolFailure if the place is gone or too deep
     */
    private static void refusePlace(@NotNull final List<SceneStep> steps, @Nullable final Inside place,
                                    @NotNull final KnownSteps known) throws ToolFailure {
        if (place == null) {
            return;
        }
        final Optional<SceneStep> holder = steps.stream().filter(step -> step.id().equals(place.step())).findFirst();
        if (holder.isEmpty()) {
            throw new ToolFailure("Nothing was written: the scene has no step " + place.step() + " to add steps in");
        }
        final List<String> ways = waysOf(holder.get(), known);
        if (ways != null && !ways.contains(place.outcome())) {
            throw new ToolFailure("Nothing was written: the step " + place.step() + " has no outcome "
                    + place.outcome() + "; its outcomes are " + String.join(", ", ways));
        }
        if (ways == null) {
            throw new ToolFailure("Nothing was written: the step " + place.step() + " holds no steps; steps lie "
                    + "in the answers of a choice, the then or else of a condition, or the inside of a memory");
        }
        if (depthOf(steps, place) > MOST_DEPTH) {
            throw new ToolFailure("Nothing was written: places lie at most " + MOST_DEPTH + " deep in the outcomes of "
                    + "other steps, and this place lies deeper");
        }
    }

    /**
     * Returns the outcomes a step holds steps in, as the editor knows them.
     *
     * @param step  the step
     * @param known the kinds of steps there are
     * @return the outcome ids, or {@code null} for a step that holds none
     */
    @Nullable
    static List<String> waysOf(@NotNull final SceneStep step, @NotNull final KnownSteps known) {
        if (step.payload().isEmpty()) {
            return null;
        }
        final ContributedPayload payload = step.payload().get();
        if (payload.type().equals(CoreSteps.CHOICE.payload())) {
            final List<String> ids = new ArrayList<>();
            final JsonNode answers = payload.data().get("answers");
            if (answers != null && answers.isArray()) {
                answers.forEach(answer -> {
                    final JsonNode id = answer.get("id");
                    if (id != null && id.isString()) {
                        ids.add(id.asString());
                    }
                });
            }
            return ids;
        }
        if (payload.type().equals(CoreSteps.IF.payload())) {
            return List.of(If.THEN, If.ELSE);
        }
        if (payload.type().equals(CoreSteps.MEMORY.payload())) {
            return List.of(Memory.INSIDE);
        }
        return null;
    }

    /**
     * Returns how many steps a place lies in, counting each holder once.
     *
     * @param steps the steps of the scene
     * @param place the place
     * @return its depth, 1 for an outcome of a step of the scene itself
     */
    static int depthOf(@NotNull final List<SceneStep> steps, @NotNull final Inside place) {
        final Set<String> seen = new LinkedHashSet<>();
        Optional<Inside> at = Optional.of(place);
        while (at.isPresent() && seen.add(at.get().step())) {
            final String holder = at.get().step();
            at = steps.stream().filter(step -> step.id().equals(holder)).findFirst().flatMap(SceneStep::inside);
        }
        return seen.size();
    }

    /**
     * Returns where new steps go in the stored order: after the sibling they follow and everything inside it, or at
     * the end of the place, as the editor puts them.
     *
     * @param steps the steps of the scene
     * @param place the place, or {@code null} for the scene itself
     * @param after the sibling they follow, {@link #START} for the first spot, or {@code null} for the last
     * @return the index to insert at
     */
    static int at(@NotNull final List<SceneStep> steps, @Nullable final Inside place, @Nullable final String after) {
        final Optional<Inside> in = Optional.ofNullable(place);
        final List<SceneStep> siblings = steps.stream().filter(step -> step.inside().equals(in)).toList();
        final int known;
        if (after == null) {
            known = siblings.size() - 1;
        } else if (START.equals(after)) {
            known = -1;
        } else {
            known = indexOf(siblings, after);
        }
        final int before = after != null && !START.equals(after) && known == -1 ? siblings.size() - 1 : known;
        final SceneStep previous = before >= 0 ? siblings.get(before) : null;
        final SceneStep next = before + 1 < siblings.size() ? siblings.get(before + 1) : null;
        int index = next == null ? steps.size() : steps.indexOf(next);
        if (previous != null) {
            index = Math.min(index, lastOf(steps, previous.id()) + 1);
        } else if (next == null && place != null) {
            index = lastOf(steps, place.step()) + 1;
        }
        return index;
    }

    /**
     * Returns the last index of a step or of any step that lies inside it, however deep.
     *
     * @param steps the steps of the scene
     * @param id    the id of the step
     * @return the last index
     */
    private static int lastOf(@NotNull final List<SceneStep> steps, @NotNull final String id) {
        final Set<String> held = new HashSet<>(Set.of(id));
        boolean grew = true;
        while (grew) {
            grew = false;
            for (final SceneStep step : steps) {
                if (step.inside().isPresent() && held.contains(step.inside().get().step()) && held.add(step.id())) {
                    grew = true;
                }
            }
        }
        int last = -1;
        for (int index = 0; index < steps.size(); index++) {
            if (held.contains(steps.get(index).id())) {
                last = index;
            }
        }
        return last;
    }

    /**
     * Refuses a new step that starts with or after a step that is gone, in another place, or not before it.
     *
     * @param steps the steps of the scene after the change
     * @param made  the new steps
     * @throws ToolFailure if a start does not hold
     */
    private static void refuseStarts(@NotNull final List<SceneStep> steps, @NotNull final List<SceneStep> made)
            throws ToolFailure {
        final Map<String, Integer> places = new HashMap<>();
        for (int index = 0; index < steps.size(); index++) {
            places.put(steps.get(index).id(), index);
        }
        for (final SceneStep step : made) {
            final Optional<String> anchor = step.start().with().or(() -> step.start().after());
            if (anchor.isEmpty()) {
                continue;
            }
            final Integer where = places.get(anchor.get());
            if (where == null) {
                throw new ToolFailure("Nothing was written: the scene has no step " + anchor.get() + " to start with "
                        + "or after");
            }
            if (!steps.get(where).inside().equals(step.inside()) || where > places.get(step.id())) {
                throw new ToolFailure("Nothing was written: a step starts with or after a step that comes before it "
                        + "in the same place, and " + anchor.get() + " does not");
            }
        }
    }

    /**
     * Returns where a step is.
     *
     * @param steps the steps
     * @param id    the id
     * @return the index, or -1
     */
    private static int indexOf(@NotNull final List<SceneStep> steps, @NotNull final String id) {
        for (int index = 0; index < steps.size(); index++) {
            if (steps.get(index).id().equals(id)) {
                return index;
            }
        }
        return -1;
    }
}
