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

import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.character.CreateCharacter;
import de.splatgames.parison.npc.api.character.CreatedCharacter;
import de.splatgames.parison.npc.api.character.ExportKeys;
import de.splatgames.parison.npc.api.character.Home;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import de.splatgames.parison.world.api.condition.Condition;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * Makes a character or an archetype from the cast, {@code core.npc.character_create}: a person names it, may build it
 * on an archetype and may say where it lives, and it is complete from the first moment instead of starting with a
 * problem.
 *
 * <p>The export key is made from the name, or from the key the request names, and kept free of every key the person
 * can see; the document is named as typed. The name's text in the Translation table is written by the editor right
 * after, with the action that writes every character text, because a text belongs to a document that exists.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CharacterCreation {

    /**
     * Makes a character or an archetype, {@code core.npc.character_create}.
     */
    @NotNull
    public static final ActionRef<CreateCharacter, CreatedCharacter> CREATE = CreateCharacter.ACTION;

    /**
     * Not instantiated: the action is a function.
     */
    private CharacterCreation() {
    }

    /**
     * Declares the action.
     *
     * @param module the module specification
     * @throws NullPointerException if {@code module} is {@code null}
     */
    public static void declare(@NotNull final ModuleSpec module) {
        Objects.requireNonNull(module, "module");
        module.action(CREATE, CharacterCreation::create)
                .title("Make a character or archetype with its name and home")
                .intent(ToolIntent.ADD)
                .documents(NpcApi.CHARACTER, NpcApi.ARCHETYPE)
                .creates(NpcApi.CHARACTER, wanted -> new CreateCharacter(wanted.name(), Optional.empty(),
                        Optional.empty(), Optional.empty(), Optional.empty(), wanted.folder(), Optional.empty()))
                .creates(NpcApi.ARCHETYPE, wanted -> new CreateCharacter(wanted.name(), Optional.of(true),
                        Optional.empty(), Optional.empty(), Optional.empty(), wanted.folder(), Optional.empty()));
    }

    /**
     * Makes the document.
     *
     * @param call the call
     * @return the new document's id and export key
     * @throws ActionFailure if the name is blank, the archetype is not one the person sees, or the home names a map
     *                       without an object
     */
    @NotNull
    static CreatedCharacter create(@NotNull final ActionCall<CreateCharacter> call) throws ActionFailure {
        final CreateCharacter input = call.input();
        final String name = input.name().strip();
        if (name.isEmpty()) {
            throw new ActionFailure("A character needs a name, so nothing was made.");
        }
        final boolean archetype = input.archetype().orElse(false);
        final Optional<ProjectDocument<CharacterContent>> parent;
        if (input.inherits().isPresent()) {
            parent = call.documents().documents(NpcApi.ARCHETYPE).stream()
                    .filter(document -> document.id().equals(input.inherits().get())).findFirst();
            if (parent.isEmpty()) {
                throw new ActionFailure("The archetype it should be built on is gone or hidden from you, so \""
                        + name + "\" was not made. Choose another one.");
            }
        } else {
            parent = Optional.empty();
        }
        final Optional<List<Home>> homes = home(input, name);
        final Set<String> taken = new HashSet<>();
        for (final ProjectDocument<CharacterContent> document : call.documents().documents(NpcApi.CHARACTER)) {
            taken.addAll(ExportKeys.held(document.content()));
        }
        for (final ProjectDocument<CharacterContent> document : call.documents().documents(NpcApi.ARCHETYPE)) {
            taken.addAll(ExportKeys.held(document.content()));
        }
        final String start = input.key().filter(wanted -> !wanted.isBlank()).orElse(name);
        final String key = ExportKeys.unique(ExportKeys.fromName(start), taken::contains);
        final CharacterValues values = new CharacterValues(Optional.empty(), Optional.empty(), Optional.empty(),
                homes, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty());
        final CharacterContent content = new CharacterContent(key, List.of(),
                parent.map(found -> ArchetypeRef.of(found.id())), values, List.of(), Map.of(), OptionalInt.empty());
        final JsonNode json = CharacterContent.CODEC.encodeStart(JsonNodeOps.INSTANCE, content)
                .getOrThrow(IllegalStateException::new);
        final DocumentRef created = call.edits().createDocumentAs(archetype ? NpcApi.ARCHETYPE : NpcApi.CHARACTER,
                input.folder().orElse(null), name, json);
        return new CreatedCharacter(created.id(), key);
    }

    /**
     * Reads the home of the input.
     *
     * @param input the input
     * @param name  the typed name, for the message
     * @return the one home, applying always, or empty for none
     * @throws ActionFailure if only a map or only an object is given, or they do not make a place
     */
    @NotNull
    private static Optional<List<Home>> home(@NotNull final CreateCharacter input, @NotNull final String name)
            throws ActionFailure {
        if (input.homeMap().isEmpty() && input.homeObject().isEmpty()) {
            return Optional.empty();
        }
        if (input.homeMap().isEmpty() || input.homeObject().isEmpty()) {
            throw new ActionFailure("A home is a place on a map, and only half of one was given, so \"" + name
                    + "\" was not made. Choose the place again.");
        }
        try {
            final LocationRef at = LocationRef.of(input.homeMap().get(), input.homeObject().get());
            return Optional.of(List.of(new Home(StableIds.next(), Condition.ALWAYS, at)));
        } catch (final IllegalArgumentException invalid) {
            throw new ActionFailure("The home is not a place on a map (" + invalid.getMessage() + "), so \"" + name
                    + "\" was not made. Choose the place again.");
        }
    }
}
