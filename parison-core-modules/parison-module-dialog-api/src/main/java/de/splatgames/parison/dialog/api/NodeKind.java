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

package de.splatgames.parison.dialog.api;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadContribution;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.npc.api.speech.TextSlot;
import de.splatgames.parison.world.api.effect.Effect;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * What Parison shows and knows about one kind of node that another module brings to conversations: its title, its
 * sentence in the list, its form, its texts and what it changes.
 *
 * <p>A node of an own kind is a record, a {@link NodeType} and this description:
 *
 * {@snippet lang=java id=songNode :
 * public record Song(@NotNull String title, boolean together) {
 *
 *     @NotNull
 *     public static final NodeType<Song> TYPE =
 *             NodeType.of(PayloadType.of(SongsModule.ID, "song"), 1, Song.class);
 *
 *     @NotNull
 *     public static NodeKind kind() {
 *         return NodeKind.of(TYPE, LocalizedText.of("Sing a song", Map.of("de", "Lied singen")))
 *                 .sentence(LocalizedText.of("They sing {title}", Map.of("de", "Sie singen {title}")))
 *                 .fields(FieldSchema.of(
 *                         Field.of("title", LocalizedText.of("Song"), FieldType.TEXT).asMandatory(),
 *                         Field.of("together", LocalizedText.of("The player joins in"), FieldType.BOOL)
 *                                 .withDefault(BooleanNode.FALSE)))
 *                 .changes(song -> List.of(Effect.fact(sung(song.title()), Effect.Change.ADD,
 *                         new VariableValue.IntegerValue(1))));
 *     }
 *
 *     @NotNull
 *     public static FactKey sung(@NotNull final String title) {
 *         return FactKey.count(SongsModule.ID + ":sung", title);
 *     }
 * }
 * }
 *
 * <p>The module contributes its kinds to {@link DialogApi#NODE_KINDS}. A conversation keeps a node whose module is
 * missing as it is.
 *
 * <h2>Contract</h2>
 * The last call says what the node changes: {@link Draft#changes(Function) changes},
 * {@link Draft#changesNothing() changesNothing}, {@link Draft#changesUnknown(LocalizedText) changesUnknown} or
 * {@link Draft#contains(List) contains}. There is no way around it, because everything after the node in the
 * conversation builds on the answer. It also checks the description, so a mistake shows when the module is loaded and
 * not when somebody opens a conversation.
 *
 * <p>Instances are immutable and thread-safe if the functions given to the draft are.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class NodeKind implements PayloadContribution {

    /**
     * The longest name of a text of a node. The conversation puts the node's place in front of it.
     */
    public static final int MAX_TEXT_NAME_LENGTH = 39;

    /**
     * Shown where the data of a node cannot be read.
     */
    @NotNull
    private static final LocalizedText UNREADABLE = LocalizedText.of("The data of this node cannot be read",
            Map.of("de", "Die Daten dieses Knotens sind nicht lesbar", "ja", "このノードのデータを読み取れません"));

    /**
     * The description.
     */
    @NotNull
    private final Draft<?> draft;

    /**
     * What a node changes by itself; empty if nobody knows.
     */
    @NotNull
    private final Function<ContributedPayload, Optional<List<Effect>>> changes;

    /**
     * Why nobody knows what a node changes, where that is so.
     */
    @NotNull
    private final LocalizedText unknown;

    /**
     * The ways a node can go.
     */
    @NotNull
    private final Function<ContributedPayload, List<Outcome>> outcomes;

    /**
     * Whether other nodes lie inside.
     */
    private final boolean container;

    /**
     * The ways every node can go, or {@code null} if they depend on its data or no nodes lie inside.
     */
    @Nullable
    @Unmodifiable
    private final List<Outcome> fixed;

    /**
     * Creates a kind.
     *
     * @param draft     the description
     * @param changes   what a node changes by itself; empty if nobody knows
     * @param unknown   why nobody knows it, where that is so
     * @param outcomes  the ways a node can go
     * @param container whether other nodes lie inside
     * @param fixed     the ways every node can go, or {@code null} if they depend on its data or no nodes lie inside
     */
    private NodeKind(@NotNull final Draft<?> draft,
                     @NotNull final Function<ContributedPayload, Optional<List<Effect>>> changes,
                     @NotNull final LocalizedText unknown,
                     @NotNull final Function<ContributedPayload, List<Outcome>> outcomes,
                     final boolean container, @Nullable final List<Outcome> fixed) {
        this.draft = draft;
        this.changes = changes;
        this.unknown = unknown;
        this.outcomes = outcomes;
        this.container = container;
        this.fixed = fixed;
    }

    /**
     * Starts the description of a kind of node that has no form and no texts.
     *
     * @param <D>   what the node's data is read as
     * @param type  how the node is stored
     * @param title the name people choose it by, such as "Give an item"
     * @return the draft; what the node changes finishes it
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static <D> Draft<D> of(@NotNull final NodeType<D> type, @NotNull final LocalizedText title) {
        return new Draft<>(type, title);
    }

    /**
     * Returns how the node is stored.
     *
     * @return the type
     */
    @NotNull
    public NodeType<?> nodeType() {
        return this.draft.type;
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
     * Returns the name people choose the kind by.
     *
     * @return the title
     */
    @NotNull
    public LocalizedText title() {
        return this.draft.title;
    }

    /**
     * Returns the sentence a node shows in the list.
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
     * @return the fields; none if the node has nothing to fill in
     */
    @NotNull
    public FieldSchema fields() {
        return this.draft.fields;
    }

    /**
     * Tells whether other nodes lie inside a node of this kind.
     *
     * @return {@code true} if it has outcomes
     */
    public boolean isContainer() {
        return this.container;
    }

    /**
     * Returns the texts of a node that people write and translate.
     *
     * @param node the payload of the node
     * @return the texts; none if the data cannot be read
     * @throws NullPointerException     if {@code node} is {@code null}
     * @throws IllegalArgumentException if the module names two texts alike, or one with more than
     *                                  {@value #MAX_TEXT_NAME_LENGTH} characters
     */
    @NotNull
    @Unmodifiable
    public List<TextSlot> texts(@NotNull final ContributedPayload node) {
        return this.draft.textsOf(Objects.requireNonNull(node, "node"));
    }

    /**
     * Returns what a node changes by itself, without what its outcomes change.
     *
     * @param node the payload of the node
     * @return the changes in order, or empty if nobody knows them: whatever follows is then not known either, and
     *         {@link #whyUnknown(ContributedPayload)} says why
     * @throws NullPointerException if {@code node} is {@code null}
     */
    @NotNull
    public Optional<List<Effect>> changes(@NotNull final ContributedPayload node) {
        return this.changes.apply(Objects.requireNonNull(node, "node"));
    }

    /**
     * Returns why nobody knows what a node changes.
     *
     * @param node the payload of the node
     * @return the reason, or empty if {@link #changes(ContributedPayload)} knows it
     * @throws NullPointerException if {@code node} is {@code null}
     */
    @NotNull
    public Optional<LocalizedText> whyUnknown(@NotNull final ContributedPayload node) {
        return this.changes(node).isPresent() ? Optional.empty() : Optional.of(this.unknown);
    }

    /**
     * Returns the ways a node can go.
     *
     * @param node the payload of the node
     * @return the outcomes in order; none if no nodes lie inside or the data cannot be read
     * @throws NullPointerException if {@code node} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Outcome> outcomes(@NotNull final ContributedPayload node) {
        return this.outcomes.apply(Objects.requireNonNull(node, "node"));
    }

    /**
     * Describes the kind for the browser: {@code type}, {@code title} and {@code sentence} (the text under
     * {@code en}, then its translations by tag), {@code version} (the data version a new node is stamped with),
     * {@code container}, {@code texts} (whether a node may have texts people write, which a copy in the browser cannot
     * carry), and {@code schema} in the form of {@link FieldSchema#CODEC}. A container whose outcomes are
     * the same for every node has {@code outcomes}, each with its {@code id} and, if it has one, its {@code title}.
     *
     * @return the description, a new object
     */
    @NotNull
    @Contract("-> new")
    public ObjectNode describe() {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put("type", this.type().id());
        node.set("title", words(this.title()));
        node.set("sentence", words(this.sentence()));
        node.put("version", this.version().getVersion());
        node.put("container", this.container);
        node.put("texts", this.draft.writes);
        node.set("schema", FieldSchema.CODEC.encodeStart(JsonNodeOps.INSTANCE, this.fields()).result().orElseThrow());
        if (this.fixed != null) {
            final ArrayNode ways = node.putArray("outcomes");
            for (final Outcome way : this.fixed) {
                final ObjectNode described = ways.addObject().put("id", way.id());
                way.title().ifPresent(title -> described.set("title", words(title)));
            }
        }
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
        text.translations().forEach((tag, translated) -> {
            if (!"en".equals(tag)) {
                node.put(tag, translated);
            }
        });
        return node;
    }

    /**
     * Returns the name, for messages and logs.
     *
     * @return the payload type's id
     */
    @NotNull
    @Override
    public String toString() {
        return "NodeKind[" + this.draft.type + "]";
    }

    /**
     * The description of a kind of node, until it says what the node changes.
     *
     * <p>A draft belongs to one thread and is finished once.
     *
     * @param <D> what the node's data is read as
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
         * How the node is stored.
         */
        @NotNull
        private final NodeType<D> type;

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
         * The texts of a node.
         */
        @NotNull
        private Function<D, List<TextSlot>> texts = data -> List.of();

        /**
         * Whether the texts were set, so that a node may have texts.
         */
        private boolean writes;

        /**
         * Creates a draft.
         *
         * @param type  how the node is stored
         * @param title the name people choose it by
         */
        private Draft(@NotNull final NodeType<D> type, @NotNull final LocalizedText title) {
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
            this.texts = other.texts;
            this.writes = other.writes;
        }

        /**
         * Sets the sentence a node shows in the list.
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
         * Sets the form, from which also the data of a new node comes.
         *
         * @param schema the fields; the id of each is the name of a component of the record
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
         * Sets the texts people write and translate.
         *
         * @param slots returns the texts of a node; each name is unique in the node and
         *              has at most {@value NodeKind#MAX_TEXT_NAME_LENGTH} characters
         * @return this draft
         * @throws NullPointerException if {@code slots} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Draft<D> texts(@NotNull final Function<D, List<TextSlot>> slots) {
            this.texts = Objects.requireNonNull(slots, "slots");
            this.writes = true;
            return this;
        }

        /**
         * Finishes the kind with what a node changes.
         *
         * @param happens returns the changes in order; for the same data always the same
         * @return the kind
         * @throws NullPointerException     if {@code happens} is {@code null}
         * @throws IllegalArgumentException if the sentence, the form and the record do not fit together; the message
         *                                  names the field
         */
        @NotNull
        public NodeKind changes(@NotNull final Function<D, List<Effect>> happens) {
            Objects.requireNonNull(happens, "happens");
            return this.finish(node -> this.type.read(node).map(data -> List.copyOf(happens.apply(data))), UNREADABLE,
                    node -> List.of(), false, null);
        }

        /**
         * Finishes the kind of a node that only shows something.
         *
         * @return the kind
         * @throws IllegalArgumentException if the sentence, the form and the record do not fit together; the message
         *                                  names the field
         */
        @NotNull
        public NodeKind changesNothing() {
            return this.finish(node -> Optional.of(List.of()), UNREADABLE, node -> List.of(), false, null);
        }

        /**
         * Finishes the kind of a node whose changes nobody knows before the game runs. Parison then tells people that
         * everything after it is not known, and why.
         *
         * @param why why not, such as "Runs a script of your game"
         * @return the kind
         * @throws NullPointerException     if {@code why} is {@code null}
         * @throws IllegalArgumentException if the sentence, the form and the record do not fit together; the message
         *                                  names the field
         */
        @NotNull
        public NodeKind changesUnknown(@NotNull final LocalizedText why) {
            return this.finish(node -> Optional.empty(), Objects.requireNonNull(why, "why"), node -> List.of(), false,
                    null);
        }

        /**
         * Finishes the kind of a node with other nodes inside, one of whose outcomes is taken. The browser does not
         * learn outcomes that depend on the node's data, so a way shows there only once a node lies in it; where every
         * node has the same ones, use {@link #contains(List)}.
         *
         * @param ways returns the outcomes in order; for the same data always the same
         * @return the kind
         * @throws NullPointerException     if {@code ways} is {@code null}
         * @throws IllegalArgumentException if the sentence, the form and the record do not fit together; the message
         *                                  names the field
         */
        @NotNull
        public NodeKind contains(@NotNull final Function<D, List<Outcome>> ways) {
            Objects.requireNonNull(ways, "ways");
            return this.finish(node -> this.type.read(node).map(data -> List.of()), UNREADABLE,
                    node -> this.type.read(node).map(data -> List.copyOf(ways.apply(data))).orElseGet(List::of), true,
                    null);
        }

        /**
         * Finishes the kind of a node with other nodes inside, whose outcomes are the same for every node, such as
         * "found" and "not found". Give each a {@linkplain Outcome#title(LocalizedText) title}: the list shows it
         * above the nodes inside, also before the first one is there.
         *
         * @param ways the outcomes in order
         * @return the kind
         * @throws NullPointerException     if {@code ways} is or holds {@code null}
         * @throws IllegalArgumentException if two outcomes have the same id, or the sentence, the form and the record
         *                                  do not fit together; the message names what is wrong
         */
        @NotNull
        public NodeKind contains(@NotNull final List<Outcome> ways) {
            final List<Outcome> fixed = List.copyOf(ways);
            final Set<String> ids = new HashSet<>();
            for (final Outcome way : fixed) {
                if (!ids.add(way.id())) {
                    throw this.problem("Two outcomes have the id \"" + way.id() + "\".");
                }
            }
            return this.finish(node -> this.type.read(node).map(data -> List.of()), UNREADABLE,
                    node -> this.type.read(node).map(data -> fixed).orElseGet(List::of), true, fixed);
        }

        /**
         * Returns the texts of a node.
         *
         * @param node the payload of the node
         * @return the texts; none if the data cannot be read
         * @throws IllegalArgumentException if a name is used twice or is too long
         */
        @NotNull
        @Unmodifiable
        private List<TextSlot> textsOf(@NotNull final ContributedPayload node) {
            final List<TextSlot> slots = this.type.read(node).map(data -> List.copyOf(this.texts.apply(data)))
                    .orElseGet(List::of);
            final Set<String> names = new HashSet<>();
            for (final TextSlot slot : slots) {
                if (slot.name().length() > MAX_TEXT_NAME_LENGTH) {
                    throw this.problem("The text \"" + slot.name() + "\" has a name of more than "
                            + MAX_TEXT_NAME_LENGTH + " characters.");
                }
                if (!names.add(slot.name())) {
                    throw this.problem("Two texts have the name \"" + slot.name() + "\".");
                }
            }
            return slots;
        }

        /**
         * Checks the description and makes the kind.
         *
         * @param changes   what a node changes by itself; empty if nobody knows
         * @param unknown   why nobody knows it, where that is so
         * @param outcomes  the ways a node can go
         * @param container whether other nodes lie inside
         * @param fixed     the ways every node can go, or {@code null} if they depend on its data or there are none
         * @return the kind
         * @throws IllegalArgumentException if the parts do not fit together
         */
        @NotNull
        private NodeKind finish(@NotNull final Function<ContributedPayload, Optional<List<Effect>>> changes,
                                @NotNull final LocalizedText unknown,
                                @NotNull final Function<ContributedPayload, List<Outcome>> outcomes,
                                final boolean container, @Nullable final List<Outcome> fixed) {
            final List<String> ids = this.fields.fields().stream().map(Field::id).toList();
            this.checkSentence(this.sentence.text(), ids);
            this.sentence.translations().values().forEach(translated -> this.checkSentence(translated, ids));
            this.type.data().ifPresent(data -> this.checkRecord(data, ids));
            return new NodeKind(new Draft<>(this), changes, unknown, outcomes, container, fixed);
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
                            + "\", which the form does not have. " + has(ids));
                }
            }
        }

        /**
         * Checks that the form fills in the record.
         *
         * @param data the record
         * @param ids  the ids of the fields
         * @throws IllegalArgumentException if a field has no component, or a component that must be there has no field
         */
        private void checkRecord(@NotNull final Class<?> data, @NotNull final Collection<String> ids) {
            final List<String> components = new ArrayList<>();
            for (final RecordComponent component : data.getRecordComponents()) {
                components.add(component.getName());
                final Class<?> held = component.getType();
                final boolean mayMiss = held == Optional.class || held == List.class || held == Map.class;
                if (!mayMiss && !ids.contains(component.getName())) {
                    throw this.problem("\"" + component.getName() + "\" of the record " + data.getSimpleName()
                            + " has no field in the form, so nobody can fill it in. Add the field, or make it an"
                            + " Optional.");
                }
            }
            for (final String id : ids) {
                if (!components.contains(id)) {
                    throw this.problem("The field \"" + id + "\" is no component of the record "
                            + data.getSimpleName() + ", so what people enter would be lost. " + has(components));
                }
            }
        }

        /**
         * Names what is there, for a message.
         *
         * @param names the names
         * @return the sentence
         */
        @NotNull
        private static String has(@NotNull final Collection<String> names) {
            return names.isEmpty() ? "There are none." : "There are: " + String.join(", ", new TreeSet<>(names)) + ".";
        }

        /**
         * Returns the exception for a mistake in the description.
         *
         * @param message what is wrong and what to do
         * @return the exception, with the name of the kind
         */
        @NotNull
        private IllegalArgumentException problem(@NotNull final String message) {
            return new IllegalArgumentException("Node kind " + this.type + ": " + message);
        }
    }
}
