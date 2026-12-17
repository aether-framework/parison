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
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.agent.AddCharacter;
import de.splatgames.parison.npc.api.agent.AddedCharacter;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.character.ExportKeys;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * Adds a character or an archetype with nothing set, optionally inheriting from an archetype.
 *
 * <p>The export key is the one given, or one derived from the name that no document the caller sees holds; Parison
 * refuses the call when a key is taken all the same, by a document the caller does not see. Values and texts are set
 * afterwards with {@code npc__character_change}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CharacterAddTool implements ToolProvider<AddCharacter, AddedCharacter> {

    /**
     * Creates the tool.
     */
    CharacterAddTool() {
    }

    /**
     * Adds the document.
     *
     * @param call the call
     * @return the new document's id and key
     * @throws ToolFailure if the name is empty, the archetype is not one the caller may read or the key is not valid
     */
    @NotNull
    @Override
    public ToolResult<AddedCharacter> call(@NotNull final ToolCall<AddCharacter> call) throws ToolFailure {
        final AddCharacter input = call.input();
        final String name = input.name().strip();
        if (name.isEmpty()) {
            throw new ToolFailure("Nothing was written: a character needs a name");
        }
        final boolean archetype = input.archetype().orElse(false);
        Optional<ProjectDocument<CharacterContent>> parent = Optional.empty();
        if (input.inherits().isPresent()) {
            parent = call.documents().documents(NpcApi.ARCHETYPE).stream()
                    .filter(document -> document.id().equals(input.inherits().get())).findFirst();
            if (parent.isEmpty()) {
                throw new ToolFailure("Nothing was written: there is no archetype " + input.inherits().get()
                        + " you may read; list archetypes with npc__characters_read and archetypes true");
            }
        }
        final Set<String> taken = new HashSet<>();
        for (final ProjectDocument<CharacterContent> document : AgentDocuments.all(call.documents())) {
            taken.addAll(ExportKeys.held(document.content()));
        }
        final String key;
        if (input.key().isPresent()) {
            key = input.key().get();
            if (taken.contains(key)) {
                throw new ToolFailure("Nothing was written: the export key " + key + " is taken; choose another one");
            }
        } else {
            key = ExportKeys.unique(ExportKeys.fromName(name), taken::contains);
        }
        final CharacterContent content;
        try {
            content = new CharacterContent(key, List.of(), parent.map(found -> ArchetypeRef.of(found.id())),
                    CharacterValues.INHERIT_ALL, List.of(), Map.of(), OptionalInt.empty());
        } catch (final IllegalArgumentException invalid) {
            throw new ToolFailure("Nothing was written: " + invalid.getMessage());
        }
        final DocumentRef created = call.edits().createDocumentAs(archetype ? NpcApi.ARCHETYPE : NpcApi.CHARACTER,
                input.folder().orElse(null), name, AgentDocuments.encode(content));
        final String what = archetype ? "archetype" : "character";
        final String summary = "Added the " + what + " \"" + name + "\" with the export key " + key
                + parent.map(found -> "; it inherits every value from the archetype \"" + found.name() + "\"")
                .orElse("; nothing is set yet")
                + ". Change it with npc__character_change.";
        return ToolResult.of(new AddedCharacter(created.id(), key, summary), call.edits());
    }
}
