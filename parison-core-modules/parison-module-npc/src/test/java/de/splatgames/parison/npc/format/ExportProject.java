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

package de.splatgames.parison.npc.format;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.map.api.Location;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.module.api.format.AssetInfo;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.FormatFixture;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.service.ServiceDefinition;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.appearance.Appearance;
import de.splatgames.parison.npc.api.appearance.Look;
import de.splatgames.parison.npc.api.appearance.PartChoice;
import de.splatgames.parison.npc.api.cast.Activity;
import de.splatgames.parison.npc.api.cast.CastContent;
import de.splatgames.parison.npc.api.cast.Role;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.character.Home;
import de.splatgames.parison.npc.api.expression.Expression;
import de.splatgames.parison.npc.api.extension.CharacterAspect;
import de.splatgames.parison.npc.api.reference.ActivityRef;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.reference.PartRef;
import de.splatgames.parison.npc.api.reference.RigRef;
import de.splatgames.parison.npc.api.relation.Relation;
import de.splatgames.parison.npc.api.rig.BodyType;
import de.splatgames.parison.npc.api.rig.Part;
import de.splatgames.parison.npc.api.rig.RigContent;
import de.splatgames.parison.npc.api.rig.Slot;
import de.splatgames.parison.npc.api.schedule.Facing;
import de.splatgames.parison.npc.api.schedule.NoPlanOutcome;
import de.splatgames.parison.npc.api.schedule.Plan;
import de.splatgames.parison.npc.api.schedule.PlanBody;
import de.splatgames.parison.npc.api.schedule.PlanSet;
import de.splatgames.parison.npc.api.schedule.Schedule;
import de.splatgames.parison.npc.api.schedule.Stop;
import de.splatgames.parison.npc.api.schedule.StopTime;
import de.splatgames.parison.translation.api.StringInfo;
import de.splatgames.parison.translation.api.StringRef;
import de.splatgames.parison.translation.api.StringStatus;
import de.splatgames.parison.translation.api.TranslationApi;
import de.splatgames.parison.translation.api.TranslationStrings;
import de.splatgames.parison.world.api.condition.Condition;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * A small project for the tests of the character export: two characters, Mira and Tom, an archetype Mira inherits
 * from, a cast, a rig, a translation table and the image files they name. Every text a person types in it is the
 * text the test passes, so a test can fill the whole project with hostile text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExportProject {

    /**
     * Mira's id.
     */
    static final String MIRA = "0190a1b2-c3d4-7e5f-8a9b-000000000001";

    /**
     * Tom's id.
     */
    static final String TOM = "0190a1b2-c3d4-7e5f-8a9b-000000000002";

    /**
     * The archetype's id.
     */
    static final String VILLAGER = "0190a1b2-c3d4-7e5f-8a9b-000000000003";

    /**
     * The cast's id.
     */
    static final String CAST = "0190a1b2-c3d4-7e5f-8a9b-000000000004";

    /**
     * The rig's id.
     */
    static final String RIG = "0190a1b2-c3d4-7e5f-8a9b-000000000005";

    /**
     * The translation table's id.
     */
    static final String TABLE = "0190a1b2-c3d4-7e5f-8a9b-000000000006";

    /**
     * The map's id.
     */
    static final String MAP = "0190a1b2-c3d4-7e5f-8a9b-000000000007";

    /**
     * The id of the expression "happy".
     */
    static final String HAPPY = "0190a1b2-c3d4-7e5f-8a9b-000000000008";

    /**
     * The id of the activity "sell".
     */
    static final String SELL = "0190a1b2-c3d4-7e5f-8a9b-000000000009";

    /**
     * The stop in Mira's plan.
     */
    static final String STOP = "0190a1b2-c3d4-7e5f-8a9b-00000000000c";

    /**
     * Mira's plan set.
     */
    static final String PLAN_SET = "0190a1b2-c3d4-7e5f-8a9b-00000000000d";

    /**
     * Mira's plan.
     */
    static final String PLAN = "0190a1b2-c3d4-7e5f-8a9b-00000000000e";

    /**
     * Mira's home.
     */
    static final String HOME = "0190a1b2-c3d4-7e5f-8a9b-00000000000f";

    /**
     * Mira's relation to Tom.
     */
    static final String RELATION = "0190a1b2-c3d4-7e5f-8a9b-000000000010";

    /**
     * The rig's hair part.
     */
    static final String PART = "0190a1b2-c3d4-7e5f-8a9b-000000000011";

    /**
     * The entry of Mira's name in the strings table.
     */
    static final String ENTRY = "0190a1b2-c3d4-7e5f-8a9b-000000000012";

    /**
     * Mira's portrait.
     */
    static final AssetRef PORTRAIT = AssetRef.of(UUID.fromString("0190a1b2-c3d4-7e5f-8a9b-00000000000a"));

    /**
     * The sheet of the rig's only part.
     */
    static final AssetRef HAIR = AssetRef.of(UUID.fromString("0190a1b2-c3d4-7e5f-8a9b-00000000000b"));

    /**
     * An aspect whose module is installed.
     */
    static final PayloadType PRESENT = PayloadType.of(ModuleId.of("acme.quests"), "giver");

    /**
     * An aspect whose module is not installed.
     */
    static final PayloadType ABSENT = PayloadType.of(ModuleId.of("gone.mod"), "mood");

    /**
     * What every field the cast keeps out of exports holds.
     */
    static final String SECRET = "SECRET-never-exported";

    /**
     * Builds JSON values.
     */
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private ExportProject() {
    }

    /**
     * Returns the project's documents.
     *
     * @param text every text a person typed
     * @return the documents
     */
    @NotNull
    static List<ProjectDocument<?>> documents(@NotNull final String text) {
        final List<ProjectDocument<?>> documents = new ArrayList<>();
        documents.add(new ProjectDocument<>(NpcApi.CHARACTER, MIRA, text, mira(text)));
        documents.add(new ProjectDocument<>(NpcApi.CHARACTER, TOM, "Tom", tom()));
        documents.add(new ProjectDocument<>(NpcApi.ARCHETYPE, VILLAGER, "Villager " + text, villager()));
        documents.add(new ProjectDocument<>(NpcApi.CAST, CAST, "Cast", cast(text)));
        documents.add(new ProjectDocument<>(NpcApi.RIG, RIG, "Rig " + text, rig(text)));
        return documents;
    }

    /**
     * Returns Mira: inherits from the villager, has a name, a home, a look, a portrait, a schedule, a relation to
     * Tom, aspects of a present and an absent module, a field that is exported and one that is not.
     *
     * @param text every text a person typed
     * @return Mira
     */
    @NotNull
    static CharacterContent mira(@NotNull final String text) {
        final LocationRef shop = new LocationRef(DocumentRef.of(MAP), "shop");
        final Stop stop = new Stop(STOP, shop, new StopTime.ArriveBy(480), Optional.of(Facing.NORTH),
                Optional.of(new ActivityRef(DocumentRef.of(CAST), SELL)));
        final Schedule schedule = new Schedule(List.of(new PlanSet(PLAN_SET, text, Condition.ALWAYS,
                List.of(new Plan(PLAN, text, Condition.ALWAYS, new PlanBody.Stops(List.of(stop)))),
                NoPlanOutcome.STAY_HOME)));
        final Appearance appearance = new Appearance(new Look.Layered(new RigRef(DocumentRef.of(RIG)), "body",
                Map.of("hair", new PartChoice(new PartRef(DocumentRef.of(RIG), PART))), false), List.of());
        final CharacterValues values = new CharacterValues(Optional.of(new StringRef(DocumentRef.of(TABLE), ENTRY)),
                Optional.empty(), Optional.of("merchant"), Optional.of(List.of(new Home(HOME, Condition.ALWAYS, shop))),
                Optional.of(appearance), Optional.of(Map.of(HAPPY, PORTRAIT)), Optional.of(schedule),
                Optional.of(List.of(new Relation(RELATION, new CharacterRef(DocumentRef.of(TOM)), "friend", text))),
                Optional.empty(), Optional.empty());
        final Map<String, JsonNode> fields = new LinkedHashMap<>();
        fields.put("lore", NODES.stringNode(text));
        fields.put("secret", NODES.stringNode(SECRET));
        fields.put("unknown", NODES.stringNode(SECRET));
        return new CharacterContent("mira", List.of("mira_old"),
                Optional.of(new ArchetypeRef(DocumentRef.of(VILLAGER))), values,
                List.of(new ContributedPayload(PRESENT, new DataVersion(1), NODES.objectNode().put("quest", text)),
                        new ContributedPayload(ABSENT, new DataVersion(4), NODES.objectNode().put("mood", text))),
                fields, OptionalInt.empty());
    }

    /**
     * Returns Tom, who states nothing; Mira's relation shows on his side.
     *
     * @return Tom
     */
    @NotNull
    static CharacterContent tom() {
        return new CharacterContent("tom", List.of(), Optional.empty(), CharacterValues.INHERIT_ALL, List.of(),
                Map.of(),
                OptionalInt.empty());
    }

    /**
     * Returns the villager archetype, which gives a walking speed and a secret field.
     *
     * @return the archetype
     */
    @NotNull
    static CharacterContent villager() {
        final CharacterValues values = new CharacterValues(Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.of(1.5));
        return new CharacterContent("villager", List.of(), Optional.empty(), values, List.of(),
                Map.of("secret", NODES.stringNode(SECRET)), OptionalInt.empty());
    }

    /**
     * Returns the cast: a role, an activity, an expression, the starting relation kinds, a field that is exported and
     * one that is not.
     *
     * @param text every text a person typed
     * @return the cast
     */
    @NotNull
    static CastContent cast(@NotNull final String text) {
        return new CastContent(List.of(new Role("merchant", text)), List.of(new Activity(SELL, "sell", text)),
                List.of(new Expression(HAPPY, "happy", text)), CastContent.STARTING_RELATION_TYPES,
                FieldSchema.of(Field.of("lore", LocalizedText.of(text), FieldType.TEXT),
                        Field.of("secret", LocalizedText.of("Secret"), FieldType.TEXT).asNotExported()),
                true, true);
    }

    /**
     * Returns the rig: one body type, one slot, one part with a license and credits.
     *
     * @param text every text a person typed
     * @return the rig
     */
    @NotNull
    static RigContent rig(@NotNull final String text) {
        return new RigContent(16, 16, List.of(new BodyType("body", "Body")), List.of(new Slot("hair", "Hair")),
                List.of(new Part(PART, "hair", text, HAIR, List.of(), List.of(), Optional.of("CC-BY " + text),
                        Optional.of("by " + text))));
    }

    /**
     * Returns the context an export of the project gets: the aspects of the present module, the translation service,
     * the maps, where the shop is the market stall on the village, and the image files.
     *
     * @param text      every text a person typed
     * @param documents the project's documents
     * @return the context
     */
    @NotNull
    static FormatContext context(@NotNull final String text, @NotNull final List<ProjectDocument<?>> documents) {
        return context(text, documents, places(Map.of("shop", "Market stall")));
    }

    /**
     * Returns the context an export of the project gets, with the given maps or none.
     *
     * @param text      every text a person typed
     * @param documents the project's documents
     * @param maps      the maps service, or {@code null} for a project without maps
     * @return the context
     */
    @NotNull
    static FormatContext context(@NotNull final String text,
                                 @NotNull final List<ProjectDocument<?>> documents,
                                 @Nullable final Maps maps) {
        final ProjectDocuments project = ProjectDocuments.of(documents);
        final FormatContext files = FormatFixture.in("Characters")
                .file(PORTRAIT, "Portraits/mira.png", AssetInfo.image("mira.png", "image/png", 100, 8, 8), png(8))
                .file(HAIR, "Rigs/hair.png", AssetInfo.image("hair.png", "image/png", 100, 16, 16), png(16))
                .build().context(project);
        final Extensions extensions = Extensions.from(List.of(Contributed.of(NpcApi.ASPECTS,
                ModuleId.of("acme.quests"), CharacterAspect.of(PRESENT, LocalizedText.of("Quest giver")))));
        final ServiceCall call = ServiceCall.of("project", new ServiceCaller("export", NpcApi.ID), project);
        final List<ServiceDefinition<?>> definitions = new ArrayList<>();
        definitions.add(ServiceDefinition.of(TranslationApi.STRINGS, "1.0", opened -> new Strings(text)));
        if (maps != null) {
            definitions.add(ServiceDefinition.of(MapApi.MAPS, "1.0", opened -> maps));
        }
        final Services services = Services.of(call, definitions);
        return FormatContext.of(extensions, project, services, files.assets(), files.documents(), files.decoding());
    }

    /**
     * Returns maps whose only map, the village, holds the given named objects; every other question fails the test.
     *
     * @param names the objects' names by object id; an empty name is an unnamed object
     * @return the maps
     */
    @NotNull
    static Maps places(@NotNull final Map<String, String> names) {
        return (Maps) Proxy.newProxyInstance(Maps.class.getClassLoader(), new Class<?>[] {Maps.class},
                (proxy, method, arguments) -> {
                    if (method.getName().equals("object") && arguments != null && arguments.length == 1
                            && arguments[0] instanceof LocationRef ref) {
                        final String name = ref.map().id().equals(MAP) ? names.get(ref.object()) : null;
                        return name == null ? Optional.empty() : Optional.of(new Location(ref, "Village", "objects",
                                new MapObject(48.0, 64.0, 1, "a0", name, "", ObjectShape.RECTANGLE, 16.0, 16.0, 0.0,
                                        0L, true, 1.0, Optional.empty(), List.of(), Optional.empty(), List.of(),
                                        Optional.empty()), Optional.empty(), new CellPoint(3, 4)));
                    }
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "toString" -> "places " + names;
                            case "hashCode" -> System.identityHashCode(proxy);
                            default -> arguments != null && System.identityHashCode(proxy)
                                    == System.identityHashCode(arguments[0]);
                        };
                    }
                    throw new AssertionError("The sheet asks the maps only for the objects of places, not " + method);
                });
    }

    /**
     * Returns a plain PNG image.
     *
     * @param size its width and height
     * @return the PNG bytes
     */
    @NotNull
    static byte[] png(final int size) {
        final BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, 0xFF336699);
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(image, "png", out);
        } catch (final IOException failure) {
            throw new UncheckedIOException(failure);
        }
        return out.toByteArray();
    }

    /**
     * A translation service that knows every string, whose source text is the given text.
     *
     * @param text the source text of every string
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Strings(@NotNull String text) implements TranslationStrings {

        /**
         * Finds no string by key.
         *
         * @param key the key
         * @return nothing
         */
        @NotNull
        @Override
        public List<StringInfo> find(@NotNull final String key) {
            return List.of();
        }

        /**
         * Returns the string, written in English with the given text and missing in German.
         *
         * @param table the table's id
         * @param entry the string's id
         * @return the string
         */
        @NotNull
        @Override
        public Optional<StringInfo> string(@NotNull final String table, @NotNull final String entry) {
            return Optional.of(new StringInfo(table, "Names", entry, "npc.mira.name", "en", Optional.of(this.text),
                    Map.of("en", StringStatus.DONE, "de", StringStatus.MISSING)));
        }

        /**
         * Finds no payload.
         *
         * @param table the table's id
         * @param entry the string's id
         * @param type  the payload's type
         * @return nothing
         */
        @NotNull
        @Override
        public Optional<ContributedPayload> payload(@NotNull final String table, @NotNull final String entry,
                                                    @NotNull final PayloadType type) {
            return Optional.empty();
        }
    }
}
