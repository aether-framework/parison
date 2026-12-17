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

package de.splatgames.parison.cutscene.api.step;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.module.api.field.FieldViolation;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadContribution;
import de.splatgames.parison.module.api.payload.PayloadDefinition;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.npc.api.speech.TextSlot;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * What Parison shows and knows about one kind of step: its title, its sentence in the list, its form, how long it
 * takes and what it changes.
 *
 * <p>A step of an own kind is a record, a {@link StepType} and this description:
 *
 * {@snippet lang=java id=giveItem :
 * public record GiveItem(@NotNull String who, @NotNull String item, int count) {
 *
 *     @NotNull
 *     public static final StepType<GiveItem> TYPE =
 *             StepType.of(PayloadType.of(AcmeModule.ID, "give-item"), 1, GiveItem.class);
 *
 *     @NotNull
 *     public static StepKind kind() {
 *         return StepKind.of(TYPE, LocalizedText.of("Give an item", Map.of("de", "Gegenstand geben")))
 *                 .sentence(LocalizedText.of("{who} hands over {count} × {item}",
 *                         Map.of("de", "{who} gibt {count} × {item}")))
 *                 .fields(FieldSchema.of(
 *                         Field.of("who", LocalizedText.of("Who gives it"), CutsceneFields.CAST_MEMBER).asMandatory(),
 *                         Field.of("item", LocalizedText.of("Item"), FieldType.TEXT).asMandatory(),
 *                         Field.of("count", LocalizedText.of("How many"), FieldType.INT)
 *                                 .withDefault(IntNode.valueOf(1))))
 *                 .length(StepLength.millis(1200))
 *                 .changes(give -> List.of(SceneChange.world(Effect.fact(held(give.item()), Effect.Change.ADD,
 *                         new VariableValue.IntegerValue(give.count())))));
 *     }
 *
 *     @NotNull
 *     public static FactKey held(@NotNull final String item) {
 *         return FactKey.count(AcmeModule.ID + ":item", item);
 *     }
 * }
 * }
 *
 * <h2>Contract</h2>
 * The last call says what the step changes: {@link Draft#changes(Function) changes},
 * {@link Draft#changesNothing() changesNothing}, {@link Draft#changesUnknown(LocalizedText) changesUnknown} or
 * {@link Draft#outcomes(Function) outcomes}. There is no way around it, because everything after the step in the scene
 * builds on the answer. Parison uses it for conditions and previews only; in the game the change happens because the
 * export writes the step.
 *
 * <p>The last call also checks the description, so a mistake shows when the module is loaded and not when somebody
 * opens a scene. What only shows with the data of a step,
 * {@link de.splatgames.parison.cutscene.api.testing.StepKinds#check} finds in a test.
 *
 * <h2>Unfinished steps</h2>
 * People save steps they have not filled in yet. A step with an empty field that must have a value is not broken: the
 * list shows it, {@link #missing} names the fields, and an export refuses the scene and says which field of which step
 * is empty. What the step changes is asked only once nothing is missing.
 *
 * <h2>Steps with others inside</h2>
 * {@snippet lang=java id=coinToss :
 * public record CoinToss(int winPercent) {
 *
 *     @NotNull
 *     public static final StepType<CoinToss> TYPE =
 *             StepType.of(PayloadType.of(AcmeModule.ID, "coin-toss"), 1, CoinToss.class);
 *
 *     @NotNull
 *     public static StepKind kind() {
 *         return StepKind.of(TYPE, LocalizedText.of("Toss a coin", Map.of("de", "Münze werfen")))
 *                 .sentence(LocalizedText.of("Won with {win_percent} %", Map.of("de", "Gewonnen mit {win_percent} %")))
 *                 .fields(FieldSchema.of(Field.of("win_percent", LocalizedText.of("Chance to win"), FieldType.INT)
 *                         .withBounds(0, 100).withDefault(IntNode.valueOf(50))))
 *                 .outcomes(toss -> List.of(
 *                         Outcome.of("won").titled(LocalizedText.of("Won", Map.of("de", "Gewonnen"))),
 *                         Outcome.of("lost").titled(LocalizedText.of("Lost", Map.of("de", "Verloren")))));
 *     }
 * }
 * }
 * Exactly one outcome is taken, once, and then the scene goes on behind the step. Steps that repeat and several strands
 * at the same time cannot be described in this version.
 *
 * <p>A module contributes its kinds to {@link de.splatgames.parison.cutscene.api.CutsceneApi#STEP_KINDS}.
 *
 * <p>Instances are immutable and thread-safe if the functions given to the draft are.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class StepKind implements PayloadContribution {

    /**
     * Shown where the data of a step cannot be read.
     */
    @NotNull
    private static final LocalizedText UNREADABLE = LocalizedText.of("The data of this step cannot be read",
            Map.of("de", "Die Daten dieses Schritts sind nicht lesbar", "ja", "このステップのデータを読み取れません"));

    /**
     * Shown for what a step changes while something is missing.
     */
    @NotNull
    private static final LocalizedText UNFINISHED = LocalizedText.of("This step is not filled in yet",
            Map.of("de", "Dieser Schritt ist noch nicht ausgefüllt", "ja", "このステップはまだ入力されていません"));

    /**
     * The description.
     */
    @NotNull
    private final Draft<?> draft;

    /**
     * What a step changes by itself.
     */
    @NotNull
    private final BiFunction<ContributedPayload, StepContext, List<SceneChange>> changes;

    /**
     * The ways a step can go.
     */
    @NotNull
    private final BiFunction<ContributedPayload, StepContext, List<Outcome>> outcomes;

    /**
     * Whether other steps lie inside.
     */
    private final boolean container;

    /**
     * Creates a kind.
     *
     * @param draft     the description
     * @param changes   what a step changes by itself
     * @param outcomes  the ways a step can go
     * @param container whether other steps lie inside
     */
    private StepKind(@NotNull final Draft<?> draft,
                     @NotNull final BiFunction<ContributedPayload, StepContext, List<SceneChange>> changes,
                     @NotNull final BiFunction<ContributedPayload, StepContext, List<Outcome>> outcomes,
                     final boolean container) {
        this.draft = draft;
        this.changes = changes;
        this.outcomes = outcomes;
        this.container = container;
    }

    /**
     * Starts the description of a kind of step that has no form, takes no time and has no texts.
     *
     * @param <D>   what the step's data is read as
     * @param type  how the step is stored
     * @param title the name people choose it by, such as "Give an item"
     * @return the draft; what the step changes finishes it
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static <D> Draft<D> of(@NotNull final StepType<D> type, @NotNull final LocalizedText title) {
        return new Draft<>(type, title);
    }

    /**
     * Returns how the step is stored.
     *
     * @return the type
     */
    @NotNull
    public StepType<?> stepType() {
        return this.draft.type;
    }

    /**
     * Describes the kind for the browser.
     *
     * <p>The object has {@code type} and {@code version} (what a new step is stored as), {@code title} and
     * {@code sentence} (the text under {@code en}, then its translations by tag), {@code container} (whether steps lie
     * inside), {@code schema} in the form of {@link FieldSchema#CODEC}, and {@code length}: its {@code kind}, one of
     * {@code instant}, {@code millis}, {@code field}, {@code way}, {@code until-player} and {@code unknown}, with
     * {@code millis}, {@code fields} and {@code slot} where the kind has them.
     *
     * @return the description, a new object
     */
    @NotNull
    @Contract("-> new")
    public ObjectNode describe() {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put("type", this.type().id());
        node.put("version", this.version().getVersion());
        node.set("title", words(this.title()));
        node.set("sentence", words(this.sentence()));
        node.put("container", this.isContainer());
        node.set("schema", FieldSchema.CODEC.encodeStart(JsonNodeOps.INSTANCE, this.fields()).result().orElseThrow());
        final ObjectNode takes = node.putObject("length");
        takes.put("kind", this.length().kind().name().toLowerCase(Locale.ROOT).replace('_', '-'));
        if (this.length().kind() == StepLength.Kind.MILLIS) {
            this.length().millis().ifPresent(millis -> takes.put("millis", millis));
        }
        if (!this.length().fields().isEmpty()) {
            final ArrayNode fields = takes.putArray("fields");
            this.length().fields().forEach(fields::add);
        }
        this.length().slot().ifPresent(slot -> takes.put("slot", slot));
        return node;
    }

    /**
     * Writes a text in all its languages.
     *
     * @param text the text
     * @return the text by language tag
     */
    @NotNull
    private static ObjectNode words(@NotNull final LocalizedText text) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode().put("en", text.text());
        new TreeMap<>(text.translations()).forEach((tag, translated) -> {
            if (!"en".equals(tag)) {
                node.put(tag, translated);
            }
        });
        return node;
    }

    /**
     * Returns the name the data is stored under.
     *
     * @return the payload type
     */
    @NotNull
    @Override
    public PayloadType type() {
        return this.draft.type.payload();
    }

    /**
     * Returns the current version of the data.
     *
     * @return the version
     */
    @NotNull
    @Override
    public DataVersion version() {
        return this.draft.type.version();
    }

    /**
     * Returns how Parison reads and repairs the data, so that the module does not declare the payload itself.
     *
     * @return the declaration
     */
    @NotNull
    @Override
    public Optional<PayloadDefinition> declaration() {
        return this.draft.type.declaration();
    }

    /**
     * Returns the name people choose the kind by.
     *
     * @return the title
     */
    @NotNull
    public LocalizedText title() {
        return this.draft.title;
    }

    /**
     * Returns the sentence a step shows in the list.
     *
     * @return the sentence, with the ids of fields in braces; the title if none was given
     */
    @NotNull
    public LocalizedText sentence() {
        return this.draft.sentence;
    }

    /**
     * Returns the form.
     *
     * @return the fields; none if the step has nothing to fill in
     */
    @NotNull
    public FieldSchema fields() {
        return this.draft.fields;
    }

    /**
     * Returns how long a step takes unless somebody sets a length.
     *
     * @return the length
     */
    @NotNull
    public StepLength length() {
        return this.draft.length;
    }

    /**
     * Tells whether other steps lie inside a step of this kind. Exactly one of its outcomes is taken.
     *
     * @return {@code true} if it has outcomes
     */
    public boolean isContainer() {
        return this.container;
    }

    /**
     * Returns what somebody still has to fill in. A field with fields inside counts as empty while one of those is.
     *
     * @param step the payload of the step
     * @return the fields that are empty and must not be, in the order of the form; none if the step is of another kind
     *         or version
     * @throws NullPointerException if {@code step} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Field> missing(@NotNull final ContributedPayload step) {
        return this.draft.missingIn(step);
    }

    /**
     * Returns the texts of a step that people write and translate.
     *
     * @param step the payload of the step, which may be unfinished
     * @return the texts; none if the data cannot be read
     * @throws NullPointerException if {@code step} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<TextSlot> texts(@NotNull final ContributedPayload step) {
        return this.draft.textsOf(step);
    }

    /**
     * Returns how a step makes the picture flash.
     *
     * @param step the payload of the step
     * @return the flashes; {@link Flashes#NONE} if something is missing or the data cannot be read
     * @throws NullPointerException     if {@code step} is {@code null}
     * @throws RuntimeException         whatever the kind's own description throws
     */
    @NotNull
    public Flashes flashes(@NotNull final ContributedPayload step) {
        return this.draft.flashesOf(step);
    }

    /**
     * Returns what a step changes by itself, without what its outcomes change.
     *
     * @param step    the payload of the step
     * @param context what the step may ask
     * @return the changes in order; one {@link SceneChange#UNKNOWN} if something is missing or the data cannot be read
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<SceneChange> changes(@NotNull final ContributedPayload step, @NotNull final StepContext context) {
        return this.changes.apply(Objects.requireNonNull(step, "step"), Objects.requireNonNull(context, "context"));
    }

    /**
     * Returns the ways a step can go.
     *
     * @param step    the payload of the step, which may be unfinished
     * @param context what the step may ask
     * @return the outcomes in order; none if no steps lie inside or the data cannot be read
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Outcome> outcomes(@NotNull final ContributedPayload step, @NotNull final StepContext context) {
        return this.outcomes.apply(Objects.requireNonNull(step, "step"), Objects.requireNonNull(context, "context"));
    }

    /**
     * Returns the name, for messages and logs.
     *
     * @return the payload type's id
     */
    @NotNull
    @Override
    public String toString() {
        return "StepKind[" + this.draft.type + "]";
    }

    /**
     * The description of a kind of step, until it says what the step changes.
     *
     * <p>A draft belongs to one thread and is finished once.
     *
     * @param <D> what the step's data is read as
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Draft<D> {

        /**
         * A field in a sentence.
         */
        @NotNull
        private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^{}]*)}");

        /**
         * How the step is stored.
         */
        @NotNull
        private final StepType<D> type;

        /**
         * The name people choose it by.
         */
        @NotNull
        private final LocalizedText title;

        /**
         * The sentence in the list.
         */
        @NotNull
        private LocalizedText sentence;

        /**
         * The form.
         */
        @NotNull
        private FieldSchema fields = FieldSchema.of();

        /**
         * How long a step takes.
         */
        @NotNull
        private StepLength length = StepLength.instant();

        /**
         * The texts of a step.
         */
        @NotNull
        private Function<D, List<TextSlot>> texts = data -> List.of();

        /**
         * How a step makes the picture flash.
         */
        @NotNull
        private Function<D, Flashes> flashes = data -> Flashes.NONE;

        /**
         * Creates a draft.
         *
         * @param type  how the step is stored
         * @param title the name people choose it by
         */
        private Draft(@NotNull final StepType<D> type, @NotNull final LocalizedText title) {
            this.type = Objects.requireNonNull(type, "type");
            this.title = Objects.requireNonNull(title, "title");
            this.sentence = title;
        }

        /**
         * Creates a copy.
         *
         * @param other the other draft
         */
        private Draft(@NotNull final Draft<D> other) {
            this(other.type, other.title);
            this.sentence = other.sentence;
            this.fields = other.fields;
            this.length = other.length;
            this.texts = other.texts;
            this.flashes = other.flashes;
        }

        /**
         * Sets the sentence a step shows in the list.
         *
         * @param template the sentence, with the id of a field in braces where its value goes, such as
         *                 {@code "{who} hands over {count} × {item}"}
         * @return this draft
         * @throws NullPointerException if {@code template} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Draft<D> sentence(@NotNull final LocalizedText template) {
            this.sentence = Objects.requireNonNull(template, "template");
            return this;
        }

        /**
         * Sets the form, from which also the data of a new step comes.
         *
         * <p>Every component of the record has a field, and a component that is no {@code Optional}, list or map has
         * one with {@link Field#asMandatory()} or {@link Field#withDefault}: otherwise people could leave it empty and
         * the step could not be read.
         *
         * @param schema the fields; the id of each is the stored name of a component of the record, such as
         *               {@code duration_ms} for {@code durationMs}
         * @return this draft
         * @throws NullPointerException if {@code schema} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Draft<D> fields(@NotNull final FieldSchema schema) {
            this.fields = Objects.requireNonNull(schema, "schema");
            return this;
        }

        /**
         * Sets how long a step takes.
         *
         * @param takes the length
         * @return this draft
         * @throws NullPointerException if {@code takes} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Draft<D> length(@NotNull final StepLength takes) {
            this.length = Objects.requireNonNull(takes, "takes");
            return this;
        }

        /**
         * Sets the texts people write and translate.
         *
         * <p>It is also asked while a mandatory text field is still blank.
         *
         * @param slots returns the texts of a step; each name is unique in the step
         * @return this draft
         * @throws NullPointerException if {@code slots} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Draft<D> texts(@NotNull final Function<D, List<TextSlot>> slots) {
            this.texts = Objects.requireNonNull(slots, "slots");
            return this;
        }

        /**
         * Says how a step makes the picture flash, so that the scene can be checked for flashing that can cause
         * seizures. Without it a step does not flash.
         *
         * <p>It is asked only for steps with nothing missing, together with the step's length.
         *
         * @param flashing returns how often, how much of the picture and between which colors
         * @return this draft
         * @throws NullPointerException if {@code flashing} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Draft<D> flashes(@NotNull final Function<D, Flashes> flashing) {
            this.flashes = Objects.requireNonNull(flashing, "flashing");
            return this;
        }

        /**
         * Finishes the kind with what a step changes, where its data alone says it.
         *
         * <p>Parison uses this only for conditions and previews; in the game it happens because the export writes the
         * step. It is asked only for steps with nothing missing.
         *
         * @param happens returns the changes in order
         * @return the kind
         * @throws NullPointerException     if {@code happens} is {@code null}
         * @throws IllegalArgumentException if the sentence, the form, the length and the record do not fit together;
         *                                  the message names the field
         */
        @NotNull
        public StepKind changes(@NotNull final Function<D, List<SceneChange>> happens) {
            Objects.requireNonNull(happens, "happens");
            return this.changes((data, context) -> happens.apply(data));
        }

        /**
         * Finishes the kind with what a step changes, where that depends on who is there or how the world is.
         *
         * @param happens returns the changes in order
         * @return the kind
         * @throws NullPointerException     if {@code happens} is {@code null}
         * @throws IllegalArgumentException if the sentence, the form, the length and the record do not fit together;
         *                                  the message names the field
         */
        @NotNull
        public StepKind changes(@NotNull final BiFunction<D, StepContext, List<SceneChange>> happens) {
            Objects.requireNonNull(happens, "happens");
            return this.finish((step, context) -> !this.missingIn(step).isEmpty()
                    ? List.of(SceneChange.unknown(UNFINISHED))
                    : this.type.read(step).map(data -> List.copyOf(happens.apply(data, context)))
                            .orElseGet(() -> List.of(SceneChange.unknown(UNREADABLE))),
                    (step, context) -> List.of(), false);
        }

        /**
         * Finishes the kind of a step that only shows something.
         *
         * @return the kind
         * @throws IllegalArgumentException if the sentence, the form, the length and the record do not fit together;
         *                                  the message names the field
         */
        @NotNull
        public StepKind changesNothing() {
            return this.finish((step, context) -> List.of(), (step, context) -> List.of(), false);
        }

        /**
         * Finishes the kind of a step whose changes nobody knows before the game runs. Parison then tells people that
         * everything after it is not known, and why.
         *
         * @param why why not, such as "Runs a script of your game"
         * @return the kind
         * @throws NullPointerException     if {@code why} is {@code null}
         * @throws IllegalArgumentException if the sentence, the form, the length and the record do not fit together;
         *                                  the message names the field
         */
        @NotNull
        public StepKind changesUnknown(@NotNull final LocalizedText why) {
            final List<SceneChange> unknown = List.of(SceneChange.unknown(why));
            return this.finish((step, context) -> unknown, (step, context) -> List.of(), false);
        }

        /**
         * Finishes the kind of a step with other steps inside, where its data alone says how it can go.
         *
         * <p>Exactly one of the outcomes is taken, and once: its steps run, and the scene goes on behind this step.
         * Steps that repeat and several strands at the same time cannot be described in this version. Every outcome is
         * listed, also one whose condition does not hold, and one in which nothing more happens.
         *
         * <p>It is also asked while a mandatory text field is still blank, so that the steps inside stay in sight.
         *
         * @param ways returns the outcomes in order
         * @return the kind
         * @throws NullPointerException     if {@code ways} is {@code null}
         * @throws IllegalArgumentException if the sentence, the form, the length and the record do not fit together;
         *                                  the message names the field
         */
        @NotNull
        public StepKind outcomes(@NotNull final Function<D, List<Outcome>> ways) {
            Objects.requireNonNull(ways, "ways");
            return this.outcomes((data, context) -> ways.apply(data));
        }

        /**
         * Finishes the kind of a step with other steps inside, where how it can go depends on who is there or how the
         * world is.
         *
         * @param ways returns the outcomes in order; exactly one is taken, as with {@link #outcomes(Function)}
         * @return the kind
         * @throws NullPointerException     if {@code ways} is {@code null}
         * @throws IllegalArgumentException if the sentence, the form, the length and the record do not fit together;
         *                                  the message names the field
         */
        @NotNull
        public StepKind outcomes(@NotNull final BiFunction<D, StepContext, List<Outcome>> ways) {
            Objects.requireNonNull(ways, "ways");
            return this.finish((step, context) -> !this.missingIn(step).isEmpty()
                            ? List.of(SceneChange.unknown(UNFINISHED))
                            : this.type.read(step).isPresent() ? List.of()
                                    : List.of(SceneChange.unknown(UNREADABLE)),
                    (step, context) -> this.type.read(step).map(data -> List.copyOf(ways.apply(data, context)))
                            .orElseGet(List::of), true);
        }

        /**
         * Returns what somebody still has to fill in.
         *
         * @param step the payload of the step
         * @return the fields that are empty and must not be
         */
        @NotNull
        @Unmodifiable
        private List<Field> missingIn(@NotNull final ContributedPayload step) {
            final JsonNode data = Objects.requireNonNull(step, "step").data();
            if (!step.type().equals(this.type.payload()) || !step.version().equals(this.type.version())
                    || !data.isObject()) {
                return List.of();
            }
            final Set<String> needed = this.type.data().map(record -> new RecordForm(record).needed())
                    .orElseGet(Set::of);
            final Set<String> empty = new HashSet<>();
            this.fields.check(data).stream().filter(violation -> violation.code().equals(FieldViolation.REQUIRED))
                    .forEach(violation -> empty.add(violation.path().split("[.\\[]", 2)[0]));
            return this.fields.resolved().stream().filter(field -> empty.contains(field.id())
                    || (field.mandatory() && isBlank(data.get(field.id())))
                    || (needed.contains(field.id()) && data.path(field.id()).isNull())
                    || (needed.contains(field.id()) && data.path(field.id()).isMissingNode())).toList();
        }

        /**
         * Tells whether a value says nothing.
         *
         * @param value the value, or {@code null}
         * @return {@code true} for nothing and for a text without a visible character
         */
        private static boolean isBlank(@Nullable final JsonNode value) {
            return value == null || value.isNull() || (value.isString() && value.stringValue().isBlank());
        }

        /**
         * Returns the texts of a step.
         *
         * @param step the payload of the step
         * @return the texts; none if the data cannot be read
         */
        @NotNull
        @Unmodifiable
        private List<TextSlot> textsOf(@NotNull final ContributedPayload step) {
            return this.type.read(step).map(data -> List.copyOf(this.texts.apply(data))).orElseGet(List::of);
        }

        /**
         * Returns how a step makes the picture flash.
         *
         * @param step the payload of the step
         * @return the flashes; none if something is missing or the data cannot be read
         */
        @NotNull
        private Flashes flashesOf(@NotNull final ContributedPayload step) {
            if (!this.missingIn(step).isEmpty()) {
                return Flashes.NONE;
            }
            return this.type.read(step).map(data -> Objects.requireNonNull(this.flashes.apply(data),
                    () -> "Step kind " + this.type + " says null for its flashes")).orElse(Flashes.NONE);
        }

        /**
         * Checks the description and makes the kind.
         *
         * @param changes   what a step changes by itself
         * @param outcomes  the ways a step can go
         * @param container whether other steps lie inside
         * @return the kind
         * @throws IllegalArgumentException if the parts do not fit together
         */
        @NotNull
        private StepKind finish(@NotNull final BiFunction<ContributedPayload, StepContext, List<SceneChange>> changes,
                                @NotNull final BiFunction<ContributedPayload, StepContext, List<Outcome>> outcomes,
                                final boolean container) {
            final List<String> ids = this.fields.fields().stream().map(Field::id).toList();
            this.checkSentence(this.sentence.text(), ids);
            this.sentence.translations().values().forEach(translated -> this.checkSentence(translated, ids));
            this.checkLength(ids);
            this.type.data().flatMap(data -> new RecordForm(data).problem(this.fields)).ifPresent(problem -> {
                throw this.problem(problem);
            });
            if (this.type.declaration().isEmpty()) {
                throw this.problem("Its data has the version " + this.type.version().getVersion() + ", but nothing says"
                        + " how older steps become that. Add withFixes(...) to the StepType.");
            }
            return new StepKind(new Draft<>(this), changes, outcomes, container);
        }

        /**
         * Checks that a sentence names only fields.
         *
         * @param text the sentence in one language
         * @param ids  the ids of the fields
         * @throws IllegalArgumentException if it names something else
         */
        private void checkSentence(@NotNull final String text, @NotNull final Collection<String> ids) {
            final Matcher matcher = PLACEHOLDER.matcher(text);
            while (matcher.find()) {
                if (!ids.contains(matcher.group(1))) {
                    throw this.problem("The sentence \"" + text + "\" names the field \"" + matcher.group(1)
                            + "\", which the form does not have. " + RecordForm.has(ids));
                }
            }
        }

        /**
         * Checks that the length comes from fields that are there.
         *
         * @param ids the ids of the fields
         * @throws IllegalArgumentException if one is missing or the field of a time is no whole number
         */
        private void checkLength(@NotNull final Collection<String> ids) {
            for (final String field : this.length.fields()) {
                if (!ids.contains(field)) {
                    throw this.problem("The length comes from the field \"" + field
                            + "\", which the form does not have. " + RecordForm.has(ids));
                }
            }
            if (this.length.kind() == StepLength.Kind.FIELD && this.fields.fields().stream()
                    .filter(field -> this.length.fields().contains(field.id()))
                    .anyMatch(field -> field.type().kind() != FieldType.Kind.INT)) {
                throw this.problem("The length comes from the field \"" + this.length.fields().getFirst()
                        + "\", which is no FieldType.INT: a length is whole milliseconds.");
            }
        }

        /**
         * Returns the exception for a mistake in the description.
         *
         * @param message what is wrong and what to do
         * @return the exception, with the name of the kind
         */
        @NotNull
        private IllegalArgumentException problem(@NotNull final String message) {
            return new IllegalArgumentException("Step kind " + this.type + ": " + message);
        }
    }
}
