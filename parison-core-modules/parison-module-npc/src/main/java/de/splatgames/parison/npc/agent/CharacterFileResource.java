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

import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ListedDocument;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.resource.ResourceCall;
import de.splatgames.parison.module.api.resource.ResourceContent;
import de.splatgames.parison.module.api.resource.ResourceEntry;
import de.splatgames.parison.module.api.resource.ResourceProvider;
import de.splatgames.parison.module.api.resource.ResourceRef;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.agent.NpcAgents;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.format.CharacterJsonFormat;
import de.splatgames.parison.npc.format.CharacterSheetFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One character as a file an agent reads: the canonical JSON the exporter writes, for characters and archetypes, or
 * the readable sheet for writers, voice actors and artists, for characters.
 *
 * <p>Only documents the caller may read are listed or read; any other id reads as unknown. The sheet resolves names,
 * texts and relations through the documents and services the caller sees, so it names nothing hidden from the caller.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CharacterFileResource implements ResourceProvider {

    /**
     * Whether this is the readable sheet rather than the canonical JSON.
     */
    private final boolean sheet;

    /**
     * Creates the resource.
     *
     * @param sheet {@code true} for the readable sheet, {@code false} for the canonical JSON
     */
    CharacterFileResource(final boolean sheet) {
        this.sheet = sheet;
    }

    /**
     * Returns the resource the provider serves.
     *
     * @return the reference
     */
    @NotNull
    private ResourceRef ref() {
        return this.sheet ? NpcAgents.CHARACTER_SHEET : NpcAgents.CHARACTER_JSON;
    }

    /**
     * Lists every character, and for the JSON every archetype, the caller may read.
     *
     * @param call the call
     * @return one entry per document
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<ResourceEntry> list(@NotNull final ResourceCall call) {
        final List<ListedDocument> listed = new ArrayList<>(call.listed(NpcApi.CHARACTER));
        if (!this.sheet) {
            listed.addAll(call.listed(NpcApi.ARCHETYPE));
        }
        final List<ResourceEntry> entries = new ArrayList<>();
        for (final ListedDocument document : listed) {
            entries.add(new ResourceEntry(this.ref().uri(call.project(), Map.of("character", document.id())),
                    document.name() + (this.sheet ? ".html" : ".json"),
                    (this.sheet ? "The readable sheet of " : "The canonical JSON of ") + document.name(),
                    this.ref().mimeType()));
        }
        return List.copyOf(entries);
    }

    /**
     * Writes one document.
     *
     * @param call      the call
     * @param variables the template's variables: {@code character}, the document's id
     * @return the file as text
     * @throws ToolFailure if the caller may read no such document
     */
    @NotNull
    @Override
    public ResourceContent read(@NotNull final ResourceCall call, @NotNull final Map<String, String> variables)
            throws ToolFailure {
        final String id = variables.getOrDefault("character", "");
        final List<ProjectDocument<CharacterContent>> candidates = this.sheet
                ? call.documents().documents(NpcApi.CHARACTER) : AgentDocuments.all(call.documents());
        for (final ProjectDocument<CharacterContent> document : candidates) {
            if (document.id().equals(id)) {
                final FileSet files = this.sheet
                        ? new CharacterSheetFormat().write(document.content(),
                                FormatContext.of(Extensions.none(), call.documents(), call.services()))
                        : new CharacterJsonFormat(document.type()).write(document.content());
                return ResourceContent.text(files.text(files.paths().getFirst()), this.ref().mimeType());
            }
        }
        throw new ToolFailure("There is no " + (this.sheet ? "character " : "character or archetype ") + id
                + " you may read");
    }
}
