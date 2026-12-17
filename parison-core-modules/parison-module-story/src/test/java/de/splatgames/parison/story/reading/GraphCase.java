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
package de.splatgames.parison.story.reading;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.story.StoryModule;
import de.splatgames.parison.story.StoryProject;
import de.splatgames.parison.story.api.StoryApi;
import de.splatgames.parison.story.api.reading.PointReading;
import de.splatgames.parison.story.api.reading.Reading;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.calendar.Calendar;
import de.splatgames.parison.world.api.declaration.FlagDeclaration;
import de.splatgames.parison.world.api.settings.WorldSettings;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * A small story with the reading expected of it, from {@code story/graph-cases}. The same files describe the reading
 * to the browser's tests.
 *
 * @param name the file's name without its ending
 * @param json the file
 * @author Erik Pförtner
 * @since 0.1.0
 */
record GraphCase(@NotNull String name, @NotNull JsonNode json) {

    /**
     * Every case.
     */
    @NotNull
    static final List<String> NAMES = List.of("empty", "without-points", "order", "thread-with-one-point",
            "point-without-thread", "flags", "people", "deleted-references", "modules-missing", "story-hidden",
            "two-hundred-points");

    /**
     * Reads and writes the files.
     */
    @NotNull
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Loads a case.
     *
     * @param name the case
     * @return the case
     */
    @NotNull
    static GraphCase load(@NotNull final String name) {
        try (InputStream file = Objects.requireNonNull(
                GraphCase.class.getResourceAsStream("/story/graph-cases/" + name + ".json"), name)) {
            return new GraphCase(name, MAPPER.readTree(file));
        } catch (final IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /**
     * Returns the case as a project: the story's documents, and the characters and the world of the modules that are
     * there.
     *
     * @return the project
     */
    @NotNull
    StoryProject project() {
        final List<ProjectDocument<?>> documents = new ArrayList<>();
        if (!this.json.get("story").isNull()) {
            documents.add(document(StoryApi.STORY, this.json.get("story")));
        }
        this.json.get("points").forEach(point -> documents.add(document(StoryApi.POINT, point)));
        this.json.get("arcs").forEach(arc -> documents.add(document(StoryApi.ARC, arc)));
        final JsonNode characters = this.json.get("surroundings").get("characters");
        final JsonNode flags = this.json.get("surroundings").get("flags");
        if (!characters.isNull()) {
            characters.properties().forEach(character -> documents.add(new ProjectDocument<>(NpcApi.CHARACTER,
                    character.getKey(), character.getValue().stringValue(),
                    StoryProject.character(character.getKey(), CharacterValues.INHERIT_ALL))));
        }
        if (!flags.isNull()) {
            documents.add(new ProjectDocument<>(WorldApi.WORLD, "world", "World",
                    new WorldSettings(Calendar.PLAIN, flags.properties().stream().map(flag -> new FlagDeclaration(
                            flag.getKey().substring("world#".length()), flag.getValue().get("key").stringValue(), "",
                            flag.getValue().get("start").booleanValue())).toList(), List.of(), List.of())));
        }
        return new StoryProject(documents, !characters.isNull(), !flags.isNull(), List.of());
    }

    /**
     * Returns the expected reading.
     *
     * @return the reading in the form {@link #describe(Reading)} returns
     */
    @NotNull
    JsonNode expected() {
        return this.json.get("expected");
    }

    /**
     * Writes a reading in the form the files use.
     *
     * @param reading the reading
     * @return the JSON
     */
    @NotNull
    static JsonNode describe(@NotNull final Reading reading) {
        final ObjectNode out = MAPPER.createObjectNode();
        out.set("points", ids(reading.points().stream().map(PointReading::point).toList()));
        out.set("notPlaced", ids(reading.points().stream().filter(point -> point.slot().isEmpty())
                .map(PointReading::point).toList()));
        final ArrayNode slots = out.putArray("slots");
        reading.slots().forEach(slot -> slots.addObject().put("id", slot.slot().id())
                .put("progress", slot.progress().name().toLowerCase(Locale.ROOT)).set("points", ids(slot.points())));
        final ArrayNode threads = out.putArray("threads");
        reading.threads().forEach(thread -> threads.addObject().put("id", thread.thread().id())
                .set("points", ids(thread.points())));
        final ArrayNode people = out.putArray("people");
        reading.people().forEach(person -> {
            final ObjectNode entry = people.addObject().put("id", person.person().id())
                    .put("name", person.person().name())
                    .put("presence", person.person().presence().name().toLowerCase(Locale.ROOT));
            entry.set("points", ids(person.points()));
            entry.put("arc", person.arc().map(DocumentRef::id).orElse(null));
        });
        final ArrayNode flags = out.putArray("flags");
        reading.flags().forEach(flag -> {
            final ObjectNode entry = flags.addObject().put("id", flag.flag().id()).put("key", flag.flag().key())
                    .put("presence", flag.flag().presence().name().toLowerCase(Locale.ROOT));
            entry.set("setBy", ids(flag.setBy()));
            entry.set("neededBy", ids(flag.neededBy()));
        });
        out.set("counts", MAPPER.valueToTree(reading.counts()));
        final ArrayNode findings = out.putArray("findings");
        reading.findings().forEach(finding -> findings.addObject().put("code", finding.kind().code())
                .put("document", finding.place().document().id()).put("path", finding.place().path().toString())
                .put("text", finding.text("en")));
        return out;
    }

    /**
     * Reads a document of a case through the codec that stores it.
     *
     * @param <T>  the content type
     * @param type the document's type
     * @param json the document
     * @return the document
     */
    @NotNull
    private static <T> ProjectDocument<T> document(@NotNull final DocumentType<T> type,
                                                   @NotNull final JsonNode json) {
        return new ProjectDocument<>(type, json.get("id").stringValue(), json.get("name").stringValue(),
                ModuleTester.of(StoryModule.class).definition().document(type).orElseThrow().codec()
                        .parse(JsonNodeOps.INSTANCE, json.get("content")).getOrThrow(IllegalArgumentException::new));
    }

    /**
     * Writes ids.
     *
     * @param documents the documents
     * @return their ids
     */
    @NotNull
    private static ArrayNode ids(@NotNull final List<DocumentRef> documents) {
        final ArrayNode out = MAPPER.createArrayNode();
        documents.forEach(document -> out.add(document.id()));
        return out;
    }

    /**
     * Names the case in a test report.
     *
     * @return the file's name
     */
    @NotNull
    @Override
    public String toString() {
        return this.name;
    }
}
