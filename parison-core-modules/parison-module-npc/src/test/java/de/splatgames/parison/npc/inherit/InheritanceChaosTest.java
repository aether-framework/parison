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


package de.splatgames.parison.npc.inherit;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.character.CharacterContent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Lets three people edit archetypes and characters at random, each from a view that may be stale, and checks after
 * every step against a model that every document still holds exactly the own values its edits left, and that the
 * resolution of every document matches the model's.
 *
 * <p>The steps cover own values, resetting and customizing them, aspects, team fields, changes of the archetype
 * inherited from (judged against the person's possibly stale view, so loops can form), trash and restore, changes of
 * the cast, undo, and discarding values that no longer fit.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InheritanceChaosTest {

    /**
     * Reads and writes JSON text.
     */
    private static final ObjectMapper JSON = JsonMapper.builder().build();

    /**
     * Makes JSON values.
     */
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * The slots the steps change, by their stored names.
     */
    private static final List<String> SLOTS = List.of("role", "walkSpeed", "portraits", "homes");

    /**
     * The roles a value may name; the cast starts with all of them.
     */
    private static final List<String> ROLES = List.of("merchant", "guard", "smith", "ghost");

    /**
     * The expressions a portrait may belong to; the cast starts with all of them.
     */
    private static final List<String> EXPRESSIONS = List.of(id("e1"), id("e2"), id("e3"));

    /**
     * The team fields; the cast starts with all of them.
     */
    private static final List<String> FIELDS = List.of("health", "mood", "old");

    /**
     * The aspect types.
     */
    private static final List<String> ASPECTS = List.of("acme.quests:giver", "acme.shop:stock");

    /**
     * The aspect type the second resolution of every check treats as not inheritable.
     */
    private static final String NOT_INHERITED = "acme.shop:stock";

    /**
     * Lists the seeds.
     *
     * @return the seeds of this run
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(20, LongStream.range(1, 301).toArray());
    }

    /**
     * Runs one seed.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    @DisplayName("own values survive every edit and resolution follows the model")
    void ownValuesSurvive(final long seed) {
        new Run(new Random(seed)).run(140);
    }

    /**
     * Makes a stable id from a two-digit suffix.
     *
     * @param suffix the suffix, two hex digits
     * @return the id
     */
    @NotNull
    static String id(@NotNull final String suffix) {
        return "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e" + suffix;
    }

    /**
     * One document as the model holds it, in the stored form of its parts.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Doc {

        /**
         * Whether it is an archetype.
         */
        private final boolean archetype;

        /**
         * The export key.
         */
        @NotNull
        private final String key;

        /**
         * The id of the archetype inherited from, or {@code null}.
         */
        @Nullable
        private String parent;

        /**
         * The own values by stored name.
         */
        @NotNull
        private final Map<String, JsonNode> values = new LinkedHashMap<>();

        /**
         * The own aspects by type, in order.
         */
        @NotNull
        private final Map<String, JsonNode> aspects = new LinkedHashMap<>();

        /**
         * The own team field values, in order.
         */
        @NotNull
        private final Map<String, JsonNode> fields = new LinkedHashMap<>();

        /**
         * Creates a document without values.
         *
         * @param archetype whether it is an archetype
         * @param key       the export key
         */
        Doc(final boolean archetype, @NotNull final String key) {
            this.archetype = archetype;
            this.key = key;
        }

        /**
         * Copies the document.
         *
         * @return a deep copy
         */
        @NotNull
        Doc copy() {
            final Doc copy = new Doc(this.archetype, this.key);
            copy.parent = this.parent;
            this.values.forEach((name, value) -> copy.values.put(name, value.deepCopy()));
            this.aspects.forEach((type, value) -> copy.aspects.put(type, value.deepCopy()));
            this.fields.forEach((field, value) -> copy.fields.put(field, value.deepCopy()));
            return copy;
        }

        /**
         * Writes the stored form.
         *
         * @return the stored form
         */
        @NotNull
        ObjectNode stored() {
            final ObjectNode node = NODES.objectNode();
            node.put("key", this.key);
            node.set("formerKeys", NODES.arrayNode());
            if (this.parent != null) {
                node.set("inherits", NODES.objectNode().set("archetype",
                        NODES.objectNode().put("document", this.parent)));
            }
            final ObjectNode values = node.putObject("values");
            this.values.forEach(values::set);
            final ArrayNode aspects = node.putArray("aspects");
            this.aspects.values().forEach(aspects::add);
            final ObjectNode fields = node.putObject("fields");
            this.fields.forEach(fields::set);
            return node;
        }
    }

    /**
     * The model's resolution of one document.
     *
     * @param values     the effective values by stored name
     * @param valueFrom  where each came from
     * @param aspects    the effective aspects
     * @param aspectFrom where each came from
     * @param fields     the effective team field values
     * @param fieldFrom  where each came from
     * @param chain      the archetypes walked
     * @param broken     the break, if any
     */
    record Expected(@NotNull ObjectNode values, @NotNull Map<String, String> valueFrom, @NotNull ArrayNode aspects,
                    @NotNull Map<String, String> aspectFrom, @NotNull ObjectNode fields,
                    @NotNull Map<String, String> fieldFrom, @NotNull List<String> chain,
                    @NotNull Optional<Break> broken) {
    }

    /**
     * One run of one seed.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Run {

        /**
         * The seeded randomness.
         */
        @NotNull
        private final Random random;

        /**
         * The stored contents, as the server holds them.
         */
        @NotNull
        private final Map<String, CharacterContent> store = new LinkedHashMap<>();

        /**
         * The model of the same documents.
         */
        @NotNull
        private final Map<String, Doc> model = new LinkedHashMap<>();

        /**
         * The documents in the trash.
         */
        @NotNull
        private final Set<String> trashed = new HashSet<>();

        /**
         * The stored contents before each change, for undo.
         */
        @NotNull
        private final Map<String, Deque<CharacterContent>> storedHistory = new HashMap<>();

        /**
         * The model's documents before each change, for undo.
         */
        @NotNull
        private final Map<String, Deque<Doc>> modelHistory = new HashMap<>();

        /**
         * The roles the cast has now.
         */
        @NotNull
        private final Set<String> roles = new LinkedHashSet<>(ROLES);

        /**
         * The expressions the cast has now.
         */
        @NotNull
        private final Set<String> expressions = new LinkedHashSet<>(EXPRESSIONS);

        /**
         * The team fields the cast has now.
         */
        @NotNull
        private final Set<String> fields = new LinkedHashSet<>(FIELDS);

        /**
         * Each person's view: the archetypes and their parents as last seen.
         */
        @NotNull
        private final List<Map<String, CharacterContent>> views = new ArrayList<>();

        /**
         * The number of documents made so far.
         */
        private int made;

        /**
         * Creates a run with three archetypes, three characters and three people.
         *
         * @param random the seeded randomness
         */
        Run(@NotNull final Random random) {
            this.random = random;
            for (int index = 0; index < 6; index++) {
                this.create(index < 3);
            }
            for (int person = 0; person < 3; person++) {
                this.views.add(this.archetypes());
            }
        }

        /**
         * Runs steps and checks after each.
         *
         * @param steps the number of steps
         */
        void run(final int steps) {
            for (int step = 0; step < steps; step++) {
                final String what = this.step();
                this.check("step " + step + " (" + what + ")");
            }
        }

        /**
         * Lists the archetypes not in the trash.
         *
         * @return their contents by id
         */
        @NotNull
        Map<String, CharacterContent> archetypes() {
            final Map<String, CharacterContent> archetypes = new LinkedHashMap<>();
            this.model.forEach((id, doc) -> {
                if (doc.archetype && !this.trashed.contains(id)) {
                    archetypes.put(id, this.store.get(id));
                }
            });
            return archetypes;
        }

        /**
         * Makes a new document.
         *
         * @param archetype whether it is an archetype
         */
        void create(final boolean archetype) {
            final String id = id(String.format("%02x", 0x30 + this.made));
            final Doc doc = new Doc(archetype, (archetype ? "archetype_" : "character_") + this.made);
            this.made++;
            this.model.put(id, doc);
            this.store.put(id, decode(doc.stored()));
        }

        /**
         * Picks a document.
         *
         * @return its id
         */
        @NotNull
        String anyDocument() {
            final List<String> ids = new ArrayList<>(this.model.keySet());
            return ids.get(this.random.nextInt(ids.size()));
        }

        /**
         * Records a document's state before a change.
         *
         * @param id the document
         */
        void remember(@NotNull final String id) {
            this.storedHistory.computeIfAbsent(id, _ -> new ArrayDeque<>()).push(this.store.get(id));
            this.modelHistory.computeIfAbsent(id, _ -> new ArrayDeque<>()).push(this.model.get(id).copy());
        }

        /**
         * Changes a document's stored form in one place, as the store merges a person's change into the latest
         * content.
         *
         * @param id   the document
         * @param edit the change of the stored form
         */
        void editStored(@NotNull final String id, @NotNull final java.util.function.Consumer<ObjectNode> edit) {
            final ObjectNode stored = encode(this.store.get(id));
            edit.accept(stored);
            this.store.put(id, decode(stored));
        }

        /**
         * Makes a random value for a slot.
         *
         * @param slot the stored name
         * @return the value
         */
        @NotNull
        JsonNode value(@NotNull final String slot) {
            return switch (slot) {
                case "role" -> NODES.stringNode(ROLES.get(this.random.nextInt(ROLES.size())));
                case "walkSpeed" -> NODES.numberNode(0.5 + this.random.nextInt(4) * 0.5);
                case "portraits" -> {
                    final ObjectNode portraits = NODES.objectNode();
                    for (final String expression : EXPRESSIONS) {
                        if (this.random.nextBoolean()) {
                            portraits.set(expression, NODES.objectNode().put("asset",
                                    "3f2a1b4c-5d6e-4f70-8a9b-0c1d2e3f4a5" + this.random.nextInt(10)));
                        }
                    }
                    yield portraits;
                }
                default -> {
                    final ArrayNode homes = NODES.arrayNode();
                    final int count = this.random.nextInt(3);
                    for (int index = 0; index < count; index++) {
                        final ObjectNode home = homes.addObject();
                        home.put("id", id("b" + index));
                        home.putObject("when").putArray("all");
                        final ObjectNode at = home.putObject("at");
                        at.putObject("map").put("document", id("02"));
                        at.put("object", id(String.valueOf(10 + this.random.nextInt(80))));
                    }
                    yield homes;
                }
            };
        }

        /**
         * Takes one random step.
         *
         * @return what the step did
         */
        @NotNull
        String step() {
            final int roll = this.random.nextInt(100);
            final String id = this.anyDocument();
            final Doc doc = this.model.get(id);
            final String slot = SLOTS.get(this.random.nextInt(SLOTS.size()));
            if (roll < 20) {
                final JsonNode value = this.value(slot);
                this.remember(id);
                doc.values.put(slot, value.deepCopy());
                this.editStored(id, stored -> ((ObjectNode) stored.get("values")).set(slot, value.deepCopy()));
                return "set " + slot;
            }
            if (roll < 28) {
                this.remember(id);
                doc.values.remove(slot);
                this.store.put(id, Inheritance.reset(this.store.get(id), slotOf(slot)));
                return "reset " + slot;
            }
            if (roll < 36) {
                final Expected expected = this.expected(id);
                this.remember(id);
                if (!doc.values.containsKey(slot) && expected.values().has(slot)) {
                    doc.values.put(slot, expected.values().get(slot).deepCopy());
                }
                final Resolution resolution = Inheritance.resolve(id, this.store.get(id),
                        Archetypes.of(this.archetypes()));
                this.store.put(id, Inheritance.customize(this.store.get(id), resolution, slotOf(slot)));
                return "customize " + slot;
            }
            if (roll < 46) {
                final String type = ASPECTS.get(this.random.nextInt(ASPECTS.size()));
                this.remember(id);
                if (this.random.nextBoolean()) {
                    final ObjectNode payload = NODES.objectNode().put("$payload", type).put("version", 1);
                    payload.putObject("data").put("n", this.random.nextInt(5));
                    doc.aspects.put(type, payload);
                    this.editStored(id, stored -> {
                        final ArrayNode aspects = (ArrayNode) stored.get("aspects");
                        for (int index = 0; index < aspects.size(); index++) {
                            if (aspects.get(index).get("$payload").stringValue().equals(type)) {
                                aspects.set(index, payload.deepCopy());
                                return;
                            }
                        }
                        aspects.add(payload.deepCopy());
                    });
                    return "set aspect " + type;
                }
                doc.aspects.remove(type);
                this.editStored(id, stored -> {
                    final ArrayNode aspects = (ArrayNode) stored.get("aspects");
                    for (int index = 0; index < aspects.size(); index++) {
                        if (aspects.get(index).get("$payload").stringValue().equals(type)) {
                            aspects.remove(index);
                            return;
                        }
                    }
                });
                return "remove aspect " + type;
            }
            if (roll < 56) {
                final String field = FIELDS.get(this.random.nextInt(FIELDS.size()));
                this.remember(id);
                if (this.random.nextBoolean()) {
                    final int value = this.random.nextInt(100);
                    doc.fields.put(field, NODES.numberNode(value));
                    this.editStored(id, stored -> ((ObjectNode) stored.get("fields")).put(field, value));
                    return "set field " + field;
                }
                doc.fields.remove(field);
                this.editStored(id, stored -> ((ObjectNode) stored.get("fields")).remove(field));
                return "remove field " + field;
            }
            if (roll < 68) {
                return this.inherit(id, doc);
            }
            if (roll < 74) {
                if (!doc.archetype) {
                    return "nothing";
                }
                if (!this.trashed.remove(id)) {
                    this.trashed.add(id);
                    return "trash";
                }
                return "restore";
            }
            if (roll < 80) {
                final int pick = this.random.nextInt(3);
                final List<String> all = pick == 0 ? ROLES : pick == 1 ? EXPRESSIONS : FIELDS;
                final Set<String> now = pick == 0 ? this.roles : pick == 1 ? this.expressions : this.fields;
                final String name = all.get(this.random.nextInt(all.size()));
                if (!now.remove(name)) {
                    now.add(name);
                }
                return "cast toggles " + name;
            }
            if (roll < 88) {
                final Deque<CharacterContent> stored = this.storedHistory.get(id);
                if (stored == null || stored.isEmpty()) {
                    return "nothing to undo";
                }
                this.store.put(id, stored.pop());
                this.model.put(id, this.modelHistory.get(id).pop());
                return "undo";
            }
            if (roll < 94) {
                final List<Misfit> misfits = Misfits.of(this.store.get(id), this.vocabulary());
                if (misfits.isEmpty()) {
                    return "nothing to discard";
                }
                final Misfit misfit = misfits.get(this.random.nextInt(misfits.size()));
                this.remember(id);
                switch (misfit.kind()) {
                    case ROLE -> doc.values.remove("role");
                    case PORTRAIT -> ((ObjectNode) doc.values.get("portraits")).remove(misfit.value());
                    case FIELD -> doc.fields.remove(misfit.value());
                    default -> throw new AssertionError(misfit);
                }
                this.store.put(id, Misfits.discard(this.store.get(id), misfit));
                return "discard " + misfit;
            }
            if (roll < 97) {
                this.views.set(this.random.nextInt(this.views.size()), this.archetypes());
                return "refresh";
            }
            if (this.model.size() < 12) {
                this.create(this.random.nextBoolean());
                return "create";
            }
            return "nothing";
        }

        /**
         * Lets a person choose another archetype for a document, judged against the person's view.
         *
         * @param id  the document
         * @param doc its model
         * @return what the step did
         */
        @NotNull
        String inherit(@NotNull final String id, @NotNull final Doc doc) {
            final Map<String, CharacterContent> view = this.views.get(this.random.nextInt(this.views.size()));
            final List<String> candidates = new ArrayList<>(this.model.keySet());
            final int pick = this.random.nextInt(candidates.size() + 2);
            final String parent = pick < candidates.size() ? candidates.get(pick)
                    : pick == candidates.size() ? null : id("ff");
            final CharacterContent before = this.store.get(id);
            final CharacterContent after = new CharacterContent(before.key(), before.formerKeys(),
                    Optional.ofNullable(parent).map(de.splatgames.parison.npc.api.reference.ArchetypeRef::of),
                    before.values(), before.aspects(), before.fields(), before.instanceLimit());
            final CharacterContent seenBefore = view.getOrDefault(id, before);
            final String refusal = Inheritance.refusal(id, seenBefore, after, Archetypes.of(view));
            final boolean loops = !java.util.Objects.equals(seenBefore.inherits(), after.inherits())
                    && reachesSelf(id, parent, view);
            assertThat(refusal != null).as("refusal of %s -> %s in a view", id, parent).isEqualTo(loops);
            if (refusal != null) {
                return "refused " + parent;
            }
            this.remember(id);
            doc.parent = parent;
            this.store.put(id, after);
            return "inherit " + parent;
        }

        /**
         * Says whether a chain starting at a parent reaches a document, by the model's rule, in a view.
         *
         * @param id     the document
         * @param parent the first archetype, or {@code null}
         * @param view   the archetypes as seen
         * @return whether the walk reaches {@code id}
         */
        static boolean reachesSelf(@NotNull final String id, @Nullable final String parent,
                                   @NotNull final Map<String, CharacterContent> view) {
            final Set<String> seen = new HashSet<>();
            String next = parent;
            while (next != null && seen.add(next)) {
                if (next.equals(id)) {
                    return true;
                }
                final CharacterContent found = view.get(next);
                if (found == null) {
                    return false;
                }
                next = found.inherits().map(ref -> ref.archetype().id()).orElse(null);
            }
            return false;
        }

        /**
         * Returns the cast's vocabulary now.
         *
         * @return the vocabulary
         */
        @NotNull
        Vocabulary vocabulary() {
            return new Vocabulary(this.roles, this.expressions, this.fields);
        }

        /**
         * Resolves a document by the model, every aspect inheritable.
         *
         * @param id the document
         * @return the model's resolution
         */
        @NotNull
        Expected expected(@NotNull final String id) {
            return this.expected(id, Set.of());
        }

        /**
         * Resolves a document by the model: an aspect type named not inheritable comes only from the document itself,
         * never from an archetype of its chain.
         *
         * @param id           the document
         * @param notInherited the aspect types that are not inherited
         * @return the model's resolution
         */
        @NotNull
        Expected expected(@NotNull final String id, @NotNull final Set<String> notInherited) {
            final List<String> holders = new ArrayList<>();
            holders.add(id);
            final Set<String> seen = new HashSet<>(holders);
            Break broken = null;
            String next = this.model.get(id).parent;
            while (next != null) {
                final Doc found = this.model.get(next);
                if (found == null || !found.archetype || this.trashed.contains(next)) {
                    broken = new Break(Break.Kind.MISSING, next);
                    break;
                }
                if (seen.contains(next)) {
                    broken = new Break(Break.Kind.CYCLE, next);
                    break;
                }
                seen.add(next);
                holders.add(next);
                next = found.parent;
            }
            final ObjectNode values = NODES.objectNode();
            final Map<String, String> valueFrom = new LinkedHashMap<>();
            final ArrayNode aspects = NODES.arrayNode();
            final Map<String, String> aspectFrom = new LinkedHashMap<>();
            final ObjectNode fields = NODES.objectNode();
            final Map<String, String> fieldFrom = new LinkedHashMap<>();
            for (final String holder : holders) {
                final Doc doc = this.model.get(holder);
                doc.values.forEach((slot, value) -> {
                    if (!values.has(slot)) {
                        values.set(slot, value.deepCopy());
                        valueFrom.put(slot, holder);
                    }
                });
                doc.aspects.forEach((type, value) -> {
                    if (!aspectFrom.containsKey(type) && (holder.equals(id) || !notInherited.contains(type))) {
                        aspects.add(value.deepCopy());
                        aspectFrom.put(type, holder);
                    }
                });
                doc.fields.forEach((field, value) -> {
                    if (!fields.has(field)) {
                        fields.set(field, value.deepCopy());
                        fieldFrom.put(field, holder);
                    }
                });
            }
            return new Expected(values, valueFrom, aspects, aspectFrom, fields, fieldFrom,
                    holders.subList(1, holders.size()), Optional.ofNullable(broken));
        }

        /**
         * Checks every document against the model.
         *
         * @param when the step, for messages
         */
        void check(@NotNull final String when) {
            final Archetypes archetypes = Archetypes.of(this.archetypes());
            for (final Map.Entry<String, Doc> entry : this.model.entrySet()) {
                final String id = entry.getKey();
                final CharacterContent content = this.store.get(id);
                assertThat(encode(content)).as("%s: own values of %s", when, id).isEqualTo(entry.getValue().stored());
                if (this.trashed.contains(id)) {
                    continue;
                }
                final Resolution resolution = Inheritance.resolve(id, content, archetypes);
                final Expected expected = this.expected(id);
                final ObjectNode effective = encode(new CharacterContent("resolved", List.of(), Optional.empty(),
                        resolution.values(), resolution.aspects(), resolution.fields(), OptionalInt.empty()));
                assertThat(effective.get("values")).as("%s: values of %s", when, id).isEqualTo(expected.values());
                assertThat(effective.get("aspects")).as("%s: aspects of %s", when, id).isEqualTo(expected.aspects());
                assertThat(effective.get("fields")).as("%s: fields of %s", when, id).isEqualTo(expected.fields());
                final Map<String, String> valueFrom = new LinkedHashMap<>();
                resolution.valueFrom().forEach((slot, from) -> valueFrom.put(slot.key(), from));
                assertThat(valueFrom).as("%s: value origins of %s", when, id)
                        .containsExactlyInAnyOrderEntriesOf(expected.valueFrom());
                assertThat(resolution.aspectFrom()).as("%s: aspect origins of %s", when, id)
                        .isEqualTo(expected.aspectFrom());
                assertThat(resolution.fieldFrom()).as("%s: field origins of %s", when, id)
                        .isEqualTo(expected.fieldFrom());
                assertThat(resolution.chain()).as("%s: chain of %s", when, id).isEqualTo(expected.chain());
                assertThat(resolution.broken()).as("%s: break of %s", when, id).isEqualTo(expected.broken());
                final Resolution own = Inheritance.resolve(id, content, archetypes,
                        type -> !NOT_INHERITED.equals(type));
                final Expected ownExpected = this.expected(id, Set.of(NOT_INHERITED));
                final ObjectNode ownEffective = encode(new CharacterContent("resolved", List.of(), Optional.empty(),
                        own.values(), own.aspects(), own.fields(), OptionalInt.empty()));
                assertThat(ownEffective.get("aspects")).as("%s: aspects of %s, %s not inherited", when, id,
                        NOT_INHERITED).isEqualTo(ownExpected.aspects());
                assertThat(own.aspectFrom()).as("%s: aspect origins of %s, %s not inherited", when, id,
                        NOT_INHERITED).isEqualTo(ownExpected.aspectFrom());
                assertThat(ownEffective.get("values")).as("%s: values of %s untouched by the aspect rule", when, id)
                        .isEqualTo(expected.values());
                assertThat(ownEffective.get("fields")).as("%s: fields of %s untouched by the aspect rule", when, id)
                        .isEqualTo(expected.fields());
                assertThat(Misfits.of(content, this.vocabulary())).as("%s: misfits of %s", when, id)
                        .isEqualTo(this.misfits(entry.getValue()));
                assertThat(this.store.get(id)).as("%s: resolution leaves %s alone", when, id).isSameAs(content);
            }
        }

        /**
         * Lists the model's misfits of a document.
         *
         * @param doc the document
         * @return its misfits in the documented order
         */
        @NotNull
        List<Misfit> misfits(@NotNull final Doc doc) {
            final List<Misfit> misfits = new ArrayList<>();
            final de.splatgames.parison.module.api.document.DocumentPath values =
                    de.splatgames.parison.module.api.document.DocumentPath.ROOT.property("values");
            final JsonNode role = doc.values.get("role");
            if (role != null && !this.roles.contains(role.stringValue())) {
                misfits.add(new Misfit(Misfit.Kind.ROLE, values.property("role"), role.stringValue()));
            }
            final JsonNode portraits = doc.values.get("portraits");
            if (portraits != null) {
                for (final String expression : portraits.propertyNames()) {
                    if (!this.expressions.contains(expression)) {
                        misfits.add(new Misfit(Misfit.Kind.PORTRAIT,
                                values.property("portraits").property(expression), expression));
                    }
                }
            }
            for (final String field : doc.fields.keySet()) {
                if (!this.fields.contains(field)) {
                    misfits.add(new Misfit(Misfit.Kind.FIELD,
                            de.splatgames.parison.module.api.document.DocumentPath.ROOT.property("fields")
                                    .property(field), field));
                }
            }
            return misfits;
        }
    }

    /**
     * Finds the slot of a stored name.
     *
     * @param key the stored name
     * @return the slot
     */
    @NotNull
    static Slot slotOf(@NotNull final String key) {
        for (final Slot slot : Slot.values()) {
            if (slot.key().equals(key)) {
                return slot;
            }
        }
        throw new AssertionError(key);
    }

    /**
     * Loads a stored form.
     *
     * @param stored the stored form
     * @return the content
     */
    @NotNull
    static CharacterContent decode(@NotNull final JsonNode stored) {
        return CharacterContent.CODEC.parse(JsonNodeOps.INSTANCE, stored).result()
                .orElseThrow(() -> new AssertionError("does not load: " + stored));
    }

    /**
     * Writes a stored form, through text so numbers compare as stored.
     *
     * @param content the content
     * @return the stored form
     */
    @NotNull
    static ObjectNode encode(@NotNull final CharacterContent content) {
        final JsonNode encoded = CharacterContent.CODEC.encodeStart(JsonNodeOps.INSTANCE, content).result()
                .orElseThrow();
        return (ObjectNode) JSON.readTree(JSON.writeValueAsString(encoded));
    }
}
