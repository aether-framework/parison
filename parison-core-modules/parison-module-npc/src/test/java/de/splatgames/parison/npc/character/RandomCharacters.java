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

package de.splatgames.parison.npc.character;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.appearance.Appearance;
import de.splatgames.parison.npc.api.appearance.Look;
import de.splatgames.parison.npc.api.appearance.PartChoice;
import de.splatgames.parison.npc.api.appearance.Variant;
import de.splatgames.parison.npc.api.cast.CastContent;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.character.Home;
import de.splatgames.parison.npc.api.reference.ActivityRef;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.reference.PartRef;
import de.splatgames.parison.npc.api.reference.PlanRef;
import de.splatgames.parison.npc.api.reference.RigRef;
import de.splatgames.parison.npc.api.relation.Relation;
import de.splatgames.parison.npc.api.schedule.Facing;
import de.splatgames.parison.npc.api.schedule.NoPlanOutcome;
import de.splatgames.parison.npc.api.schedule.Plan;
import de.splatgames.parison.npc.api.schedule.PlanBody;
import de.splatgames.parison.npc.api.schedule.PlanSet;
import de.splatgames.parison.npc.api.schedule.Schedule;
import de.splatgames.parison.npc.api.schedule.Stop;
import de.splatgames.parison.npc.api.schedule.StopTime;
import de.splatgames.parison.npc.api.social.Birthday;
import de.splatgames.parison.npc.api.social.GiftPreference;
import de.splatgames.parison.npc.api.social.Social;
import de.splatgames.parison.translation.api.StringRef;
import de.splatgames.parison.translation.api.TranslationApi;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.Terms;
import de.splatgames.parison.world.api.declaration.FlagRef;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Random;
import java.util.UUID;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Makes random but valid characters from a seed, with every kind of pointer a character can hold, and tells which
 * references each one holds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RandomCharacters {

    /**
     * The JSON node factory.
     */
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * The random source.
     */
    @NotNull
    private final Random random;

    /**
     * The id of the project's cast.
     */
    @NotNull
    final String cast;

    /**
     * The ids of translation tables, maps, worlds, rigs and other documents the characters point at.
     */
    @NotNull
    final List<String> tables;

    /**
     * The ids of maps.
     */
    @NotNull
    final List<String> maps;

    /**
     * The ids of worlds.
     */
    @NotNull
    final List<String> worlds;

    /**
     * The ids of rigs.
     */
    @NotNull
    final List<String> rigs;

    /**
     * The ids of archetypes.
     */
    @NotNull
    final List<String> archetypes;

    /**
     * The ids of characters.
     */
    @NotNull
    final List<String> characters;

    /**
     * The ids of the cast's activities.
     */
    @NotNull
    final List<String> activities;

    /**
     * The ids of the cast's expressions.
     */
    @NotNull
    final List<String> expressions;

    /**
     * The references each made character holds, as {@code kind target} lines, by the character's key.
     */
    @NotNull
    final Map<String, List<String>> expected = new LinkedHashMap<>();

    /**
     * The references the character being made holds.
     */
    @NotNull
    private List<String> holding = new ArrayList<>();

    /**
     * Creates the generator and the ids of a project.
     *
     * @param seed the seed
     */
    RandomCharacters(final long seed) {
        this.random = new Random(seed);
        this.cast = this.id();
        this.tables = this.ids(2);
        this.maps = this.ids(3);
        this.worlds = this.ids(1);
        this.rigs = this.ids(2);
        this.archetypes = this.ids(3);
        this.characters = this.ids(5);
        this.activities = this.ids(4);
        this.expressions = this.ids(3);
    }

    /**
     * Makes a stable id from the random source: the text of a version 7 UUID.
     *
     * @return the id
     */
    @NotNull
    String id() {
        final long high = (this.random.nextLong() & 0xFFFF_FFFF_FFFF_0FFFL) | 0x7000L;
        final long low = (this.random.nextLong() & 0x3FFF_FFFF_FFFF_FFFFL) | 0x8000_0000_0000_0000L;
        return new UUID(high, low).toString();
    }

    /**
     * Makes several stable ids.
     *
     * @param count how many
     * @return the ids
     */
    @NotNull
    private List<String> ids(final int count) {
        final List<String> ids = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            ids.add(this.id());
        }
        return List.copyOf(ids);
    }

    /**
     * Picks one element.
     *
     * @param <T>  the element type
     * @param from the elements
     * @return one of them
     */
    @NotNull
    private <T> T pick(@NotNull final List<T> from) {
        return from.get(this.random.nextInt(from.size()));
    }

    /**
     * Makes a character with a random choice of everything it can hold.
     *
     * @param key the export key
     * @return the character
     */
    @NotNull
    CharacterContent character(@NotNull final String key) {
        this.holding = new ArrayList<>();
        final Optional<ArchetypeRef> inherits = this.random.nextBoolean()
                ? Optional.of(this.archetype()) : Optional.empty();
        final CharacterValues values = new CharacterValues(this.maybe(this::string), this.maybe(this::string),
                this.maybe(() -> this.pick(List.of("merchant", "guard", "farmer"))), this.maybe(this::homes),
                this.maybe(this::appearance), this.maybe(this::portraits), this.maybe(this::schedule),
                this.maybe(this::relations), this.maybe(this::social),
                this.maybe(() -> 0.5 + this.random.nextInt(8) / 4.0));
        final Map<String, JsonNode> fields = new LinkedHashMap<>();
        if (this.random.nextBoolean()) {
            final String target = this.pick(this.tables);
            this.note(ReferenceKind.DOCUMENT, target, target);
            fields.put("lore", NODES.objectNode().put("document", target));
        }
        if (this.random.nextBoolean()) {
            final String asset = UUID.nameUUIDFromBytes(Long.toString(this.random.nextLong()).getBytes(
                    StandardCharsets.UTF_8)).toString();
            this.note(ReferenceKind.ASSET, asset, "");
            fields.put("voice", NODES.objectNode().put("asset", asset));
        }
        if (this.random.nextBoolean()) {
            fields.put("health", NODES.numberNode(this.random.nextInt(100)));
            fields.put("title", NODES.stringNode("not a {\"document\"} reference"));
            fields.put("shape", NODES.objectNode().put("document", "x").put("other", 1));
        }
        final List<ContributedPayload> aspects = this.random.nextBoolean()
                ? List.of(new ContributedPayload(PayloadType.of(ModuleId.of("acme.quests"), "giver"),
                        new DataVersion(2), NODES.objectNode().put("quest", "q1")))
                : List.of();
        final CharacterContent content = new CharacterContent(key, List.of(), inherits, values, aspects, fields,
                this.random.nextInt(4) == 0 ? OptionalInt.of(1 + this.random.nextInt(9)) : OptionalInt.empty());
        this.expected.put(key, List.copyOf(this.holding));
        return content;
    }

    /**
     * Notes a reference the character being made holds.
     *
     * @param <T>    the value type
     * @param kind   the reference kind
     * @param target the target
     * @param value  the reference value
     * @return the value
     */
    @NotNull
    private <T> T note(@NotNull final ReferenceKind kind, @NotNull final String target, @NotNull final T value) {
        this.holding.add(kind.id() + " " + target);
        return value;
    }

    /**
     * Makes an archetype reference.
     *
     * @return the reference
     */
    @NotNull
    private ArchetypeRef archetype() {
        final ArchetypeRef ref = new ArchetypeRef(DocumentRef.of(this.pick(this.archetypes)));
        return this.note(NpcApi.ARCHETYPE_KIND, ref.target(), ref);
    }

    /**
     * Makes a value or none, at even odds.
     *
     * @param <T>  the value type
     * @param make makes the value
     * @return the value or none
     */
    @NotNull
    private <T> Optional<T> maybe(@NotNull final Supplier<T> make) {
        return this.random.nextBoolean() ? Optional.of(make.get()) : Optional.empty();
    }

    /**
     * Makes a translated string reference.
     *
     * @return the reference
     */
    @NotNull
    private StringRef string() {
        final StringRef ref = StringRef.of(this.pick(this.tables), this.id());
        return this.note(TranslationApi.STRING_KIND, ref.target(), ref);
    }

    /**
     * Makes a condition: always, or a flag, or both of two flags.
     *
     * @return the condition
     */
    @NotNull
    private Condition condition() {
        return switch (this.random.nextInt(3)) {
            case 0 -> Condition.ALWAYS;
            case 1 -> this.flag();
            default -> new Condition.All(List.of(this.flag(), new Condition.Not(this.flag())));
        };
    }

    /**
     * Makes a flag condition.
     *
     * @return the condition
     */
    @NotNull
    private Condition flag() {
        final FlagRef flag = FlagRef.of(this.pick(this.worlds), this.id());
        return Terms.flag(this.note(WorldApi.FLAG_KIND, flag.target(), flag));
    }

    /**
     * Makes a location reference.
     *
     * @return the reference
     */
    @NotNull
    private LocationRef location() {
        final LocationRef at = LocationRef.of(this.pick(this.maps), this.id());
        return this.note(MapApi.LOCATION_KIND, at.target(), at);
    }

    /**
     * Makes homes.
     *
     * @return the homes
     */
    @NotNull
    private List<Home> homes() {
        final List<Home> homes = new ArrayList<>();
        for (int index = this.random.nextInt(3); index > 0; index--) {
            homes.add(new Home(this.id(), this.condition(), this.location()));
        }
        return homes;
    }

    /**
     * Makes a rig reference.
     *
     * @return the reference
     */
    @NotNull
    private RigRef rig() {
        final RigRef rig = new RigRef(DocumentRef.of(this.pick(this.rigs)));
        return this.note(NpcApi.RIG_KIND, rig.target(), rig);
    }

    /**
     * Makes a look.
     *
     * @return the look
     */
    @NotNull
    private Look look() {
        if (this.random.nextBoolean()) {
            final AssetRef sheet = AssetRef.pinned(UUID.nameUUIDFromBytes(this.id().getBytes(
                    StandardCharsets.UTF_8)), 1 + this.random.nextInt(5));
            this.note(ReferenceKind.ASSET, sheet.asset().toString(), "");
            return new Look.Sheet(this.rig(), sheet);
        }
        final RigRef rig = this.rig();
        final Map<String, PartChoice> parts = new LinkedHashMap<>();
        for (final String slot : List.of("hair", "body")) {
            if (this.random.nextBoolean()) {
                final PartRef part = new PartRef(rig.rig(), this.id());
                parts.put(slot, new PartChoice(this.note(NpcApi.PART_KIND, part.target(), part)));
            }
        }
        return new Look.Layered(rig, "adult", parts, this.random.nextBoolean());
    }

    /**
     * Makes an appearance with variants.
     *
     * @return the appearance
     */
    @NotNull
    private Appearance appearance() {
        final Look look = this.look();
        final List<Variant> variants = new ArrayList<>();
        for (int index = this.random.nextInt(2); index > 0; index--) {
            variants.add(new Variant(this.id(), "Winter", this.condition(), 1, 1, this.look()));
        }
        return new Appearance(look, variants);
    }

    /**
     * Makes portraits for some expressions.
     *
     * @return the portraits by expression id
     */
    @NotNull
    private Map<String, AssetRef> portraits() {
        final Map<String, AssetRef> portraits = new LinkedHashMap<>();
        for (final String expression : this.expressions) {
            if (this.random.nextBoolean()) {
                final AssetRef image = AssetRef.of(UUID.nameUUIDFromBytes(this.id().getBytes(
                        StandardCharsets.UTF_8)));
                this.note(ReferenceKind.ASSET, image.asset().toString(), "");
                portraits.put(expression, image);
            }
        }
        return portraits;
    }

    /**
     * Makes a schedule: a plan set with a plan of stops and, at times, a plan that reuses another.
     *
     * @return the schedule
     */
    @NotNull
    private Schedule schedule() {
        final List<Stop> stops = new ArrayList<>();
        for (int index = 1 + this.random.nextInt(3); index > 0; index--) {
            final Optional<ActivityRef> activity = this.random.nextBoolean()
                    ? Optional.of(new ActivityRef(DocumentRef.of(this.cast), this.pick(this.activities)))
                    : Optional.empty();
            activity.ifPresent(ref -> this.note(NpcApi.ACTIVITY_KIND, ref.target(), ref));
            stops.add(new Stop(this.id(), this.location(), this.random.nextBoolean()
                    ? new StopTime.LeaveAt(this.random.nextInt(1440))
                    : new StopTime.ArriveBy(this.random.nextInt(1440)),
                    this.random.nextBoolean() ? Optional.of(Facing.NORTH) : Optional.empty(), activity));
        }
        final List<Plan> plans = new ArrayList<>();
        plans.add(new Plan(this.id(), "Workday", this.condition(), new PlanBody.Stops(stops)));
        if (this.random.nextBoolean()) {
            final PlanRef reused = new PlanRef(DocumentRef.of(this.pick(this.characters)), this.id());
            plans.add(new Plan(this.id(), "Like a friend", Condition.ALWAYS,
                    new PlanBody.Reuse(this.note(NpcApi.PLAN_KIND, reused.target(), reused))));
        }
        return new Schedule(List.of(new PlanSet(this.id(), "Spring", this.condition(), plans,
                NoPlanOutcome.STAY_HOME)));
    }

    /**
     * Makes relations.
     *
     * @return the relations
     */
    @NotNull
    private List<Relation> relations() {
        final List<Relation> relations = new ArrayList<>();
        for (int index = this.random.nextInt(3); index > 0; index--) {
            final CharacterRef other = new CharacterRef(DocumentRef.of(this.pick(this.characters)));
            relations.add(new Relation(this.id(), this.note(NpcApi.CHARACTER_KIND, other.target(), other),
                    this.pick(CastContent.STARTING_RELATION_TYPES).key(), "since childhood"));
        }
        return relations;
    }

    /**
     * Makes social values.
     *
     * @return the values
     */
    @NotNull
    private Social social() {
        return new Social(this.random.nextBoolean() ? Optional.of(new Birthday("spring", 1 + this.random.nextInt(28)))
                : Optional.empty(), this.random.nextBoolean(),
                List.of(new GiftPreference(this.id(), "apple", GiftPreference.Reaction.LOVE)));
    }
}
