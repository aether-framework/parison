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


package de.splatgames.parison.npc.agent;

import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.agent.FoundCharacters;
import de.splatgames.parison.npc.api.agent.ReadCharacters;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.inherit.Archetypes;
import de.splatgames.parison.npc.inherit.Break;
import de.splatgames.parison.npc.inherit.Inheritance;
import de.splatgames.parison.npc.inherit.Resolution;
import de.splatgames.parison.npc.inherit.Slot;
import de.splatgames.parison.translation.api.StringInfo;
import de.splatgames.parison.translation.api.StringRef;
import de.splatgames.parison.translation.api.TranslationApi;
import de.splatgames.parison.translation.api.TranslationStrings;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * Lists characters and archetypes with their effective values and where each comes from.
 *
 * <p>The tool reads only the documents the host hands it, the ones the caller may read, so an archetype hidden from
 * the caller reads as missing: its values are not shown, and the chain is reported as broken, exactly as the
 * character editor shows it. A text is read through the Translation service, which answers only for rows the caller
 * may read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CharactersReadTool implements ToolProvider<ReadCharacters, FoundCharacters> {

    /**
     * Creates the tool.
     */
    CharactersReadTool() {
    }

    /**
     * Lists the documents the input asks for.
     *
     * @param call the call
     * @return the documents found
     * @throws ToolFailure if an id names no document the caller may read
     */
    @NotNull
    @Override
    public ToolResult<FoundCharacters> call(@NotNull final ToolCall<ReadCharacters> call) throws ToolFailure {
        final ReadCharacters input = call.input();
        final ProjectDocuments documents = call.documents();
        final List<ProjectDocument<CharacterContent>> candidates = new ArrayList<>();
        for (final ProjectDocument<CharacterContent> document : AgentDocuments.all(documents)) {
            final boolean archetype = document.type().equals(NpcApi.ARCHETYPE);
            if (input.archetypes().map(only -> only == archetype).orElse(true) && matches(document, input)) {
                candidates.add(document);
            }
        }
        for (final String id : input.ids()) {
            if (candidates.stream().noneMatch(document -> document.id().equals(id))) {
                throw new ToolFailure("There is no character or archetype " + id + " you may read; list them with "
                        + "npc__characters_read without ids");
            }
        }
        final List<ProjectDocument<CharacterContent>> picked = input.ids().isEmpty() ? candidates
                : candidates.stream().filter(document -> input.ids().contains(document.id())).toList();
        final Archetypes archetypes = Archetypes.of(documents);
        final Optional<TranslationStrings> strings = strings(call.services());
        final List<FoundCharacters.Found> found = new ArrayList<>();
        for (final ProjectDocument<CharacterContent> document : picked.subList(0,
                Math.min(picked.size(), ReadCharacters.LIMIT))) {
            found.add(found(document, archetypes, documents, strings));
        }
        return ToolResult.of(new FoundCharacters(found, picked.size() - found.size()));
    }

    /**
     * Tells whether a document matches the search of the input.
     *
     * @param document the document
     * @param input    the input
     * @return whether its name or export key contains the searched text
     */
    private static boolean matches(@NotNull final ProjectDocument<CharacterContent> document,
                                   @NotNull final ReadCharacters input) {
        if (input.search().isEmpty()) {
            return true;
        }
        final String search = input.search().get().toLowerCase(Locale.ROOT);
        return document.name().toLowerCase(Locale.ROOT).contains(search)
                || document.content().key().toLowerCase(Locale.ROOT).contains(search);
    }

    /**
     * Finds the Translation service, absent when the Translation module is not installed.
     *
     * @param services the call's services
     * @return the service, or empty
     */
    @NotNull
    static Optional<TranslationStrings> strings(@NotNull final Services services) {
        try {
            return services.find(TranslationApi.STRINGS, "^1.0");
        } catch (final RuntimeException absent) {
            return Optional.empty();
        }
    }

    /**
     * Describes one document.
     *
     * @param document   the document
     * @param archetypes the archetypes the caller sees
     * @param documents  the documents the caller sees
     * @param strings    the Translation service, if present
     * @return the description
     */
    @NotNull
    static FoundCharacters.Found found(@NotNull final ProjectDocument<CharacterContent> document,
                                       @NotNull final Archetypes archetypes,
                                       @NotNull final ProjectDocuments documents,
                                       @NotNull final Optional<TranslationStrings> strings) {
        final CharacterContent content = document.content();
        final Resolution resolution = Inheritance.resolve(document.id(), content, archetypes);
        final JsonNode effective = AgentDocuments.encode(AgentDocuments.withValues(content, resolution.values()))
                .path("values");
        final List<FoundCharacters.Value> values = new ArrayList<>();
        final List<FoundCharacters.Text> texts = new ArrayList<>();
        for (final Slot slot : Slot.values()) {
            final String from = from(content, resolution, slot);
            final Optional<String> owner = from.equals("inherited")
                    ? Optional.ofNullable(resolution.valueFrom().get(slot)) : Optional.empty();
            if (AgentDocuments.text(slot)) {
                texts.add(text(slot, from, owner, resolution, strings));
            } else {
                final JsonNode value = effective.get(slot.key());
                values.add(new FoundCharacters.Value(slot.key(), from, owner,
                        value == null || value.isNull() ? Optional.empty() : Optional.of(value.toString())));
            }
        }
        final Map<String, String> fields = new LinkedHashMap<>();
        resolution.fields().forEach((id, value) -> fields.put(id, value.toString()));
        return new FoundCharacters.Found(document.id(), document.type().equals(NpcApi.ARCHETYPE), document.name(),
                content.key(), content.inherits().map(reference -> reference.archetype().id()),
                resolution.broken().map(broken -> broken(broken, documents)), values, texts, fields);
    }

    /**
     * Tells where a slot's value comes from.
     *
     * @param content    the document's own content
     * @param resolution the resolved values
     * @param slot       the slot
     * @return {@code own}, {@code inherited} or {@code unset}
     */
    @NotNull
    static String from(@NotNull final CharacterContent content, @NotNull final Resolution resolution,
                       @NotNull final Slot slot) {
        if (slot.of(content.values()).isPresent()) {
            return "own";
        }
        return slot.of(resolution.values()).isPresent() ? "inherited" : "unset";
    }

    /**
     * Describes a text slot.
     *
     * @param slot       the slot
     * @param from       where the text comes from
     * @param owner      the archetype an inherited text comes from
     * @param resolution the resolved values
     * @param strings    the Translation service, if present
     * @return the description
     */
    @NotNull
    private static FoundCharacters.Text text(@NotNull final Slot slot, @NotNull final String from,
                                             @NotNull final Optional<String> owner,
                                             @NotNull final Resolution resolution,
                                             @NotNull final Optional<TranslationStrings> strings) {
        final Optional<StringRef> reference = slot.of(resolution.values()).map(StringRef.class::cast);
        if (reference.isEmpty()) {
            return new FoundCharacters.Text(slot.key(), from, owner, Optional.empty(), Optional.empty(),
                    Optional.empty(), Optional.empty());
        }
        final Optional<StringInfo> info = strings.flatMap(service -> service.string(reference.get().table().id(),
                reference.get().entry()));
        return new FoundCharacters.Text(slot.key(), from, owner, Optional.of(reference.get().table().id()),
                Optional.of(reference.get().entry()), info.map(StringInfo::sourceLocale),
                info.flatMap(StringInfo::source));
    }

    /**
     * Says why a chain stops early, without naming what the caller may not read.
     *
     * @param broken    where the chain stops
     * @param documents the documents the caller sees
     * @return the sentence
     */
    @NotNull
    private static String broken(@NotNull final Break broken, @NotNull final ProjectDocuments documents) {
        if (broken.kind() == Break.Kind.CYCLE) {
            return "The archetype " + AgentDocuments.named(documents, broken.archetype())
                    + " inherits from itself through other archetypes; values past it are not inherited";
        }
        return "The archetype " + broken.archetype() + " is missing, in the trash or hidden from you; values past it "
                + "are not inherited";
    }
}
