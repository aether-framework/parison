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
package de.splatgames.parison.npc.api.character;

import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.npc.api.NpcApi;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * One request to the NPC module's action {@link #ACTION}, {@code core.npc.character_create}: make a character or an
 * archetype with its name, perhaps built on an archetype and living at a place on a map.
 *
 * <p>The new character is complete from the first moment: its export key is made from the name and kept free of every
 * key the person can see, and the document is named as typed. Browser code runs the action when a person adds
 * somebody to the cast; another module's action runs it inside its own call when it brings characters of its own,
 * such as an example scene with the people who speak in it, so the characters and that module's documents are stored
 * together or not at all:
 * {@snippet lang=java :
 * final CreatedCharacter mira = call.actions().run(CreateCharacter.ACTION, CreateCharacter.named("Mira"));
 * final CharacterRef speaker = CharacterRef.of(mira.id());
 * }
 * The name's text in a translation table is not written here, since a text belongs to a document that exists: the
 * NPC module's editor writes it right after with the action that writes every character text.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param name       the name, as typed; it becomes the document's name and must not be blank
 * @param archetype  whether to make an archetype rather than a character; empty for a character
 * @param inherits   the id of the archetype to build it on, or empty
 * @param homeMap    the map of the place it lives at, or empty for no home of its own
 * @param homeObject the object on that map, or empty for no home of its own; given together with {@code homeMap}
 * @param folder     the folder to put it in, or empty for the top of the project
 * @param key        the export key to start from instead of the name, kept free of every key the person can see as
 *                   one made from the name is; empty or blank to make it from the name. A module that makes several
 *                   characters in one call names one per character, since a name without Latin letters makes the
 *                   same key for all of them and characters made in the same call do not see each other's keys
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CreatedCharacter
 */
public record CreateCharacter(@NotNull String name, @NotNull Optional<Boolean> archetype,
                              @NotNull Optional<String> inherits, @NotNull Optional<String> homeMap,
                              @NotNull Optional<String> homeObject, @NotNull Optional<String> folder,
                              @NotNull Optional<String> key) {

    /**
     * Makes a character or an archetype, {@code core.npc.character_create} in version 1.
     */
    @NotNull
    public static final ActionRef<CreateCharacter, CreatedCharacter> ACTION = ActionRef.of(NpcApi.ID,
            "character_create", 1, CreateCharacter.class, CreatedCharacter.class);

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CreateCharacter {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(archetype, "archetype");
        Objects.requireNonNull(inherits, "inherits");
        Objects.requireNonNull(homeMap, "homeMap");
        Objects.requireNonNull(homeObject, "homeObject");
        Objects.requireNonNull(folder, "folder");
        Objects.requireNonNull(key, "key");
    }

    /**
     * Creates a request whose export key is made from the name.
     *
     * @param name       the name, as typed
     * @param archetype  whether to make an archetype rather than a character; empty for a character
     * @param inherits   the id of the archetype to build it on, or empty
     * @param homeMap    the map of the place it lives at, or empty for no home of its own
     * @param homeObject the object on that map, or empty for no home of its own
     * @param folder     the folder to put it in, or empty for the top of the project
     * @throws NullPointerException if an argument is {@code null}
     */
    public CreateCharacter(@NotNull final String name, @NotNull final Optional<Boolean> archetype,
                           @NotNull final Optional<String> inherits, @NotNull final Optional<String> homeMap,
                           @NotNull final Optional<String> homeObject, @NotNull final Optional<String> folder) {
        this(name, archetype, inherits, homeMap, homeObject, folder, Optional.empty());
    }

    /**
     * Returns the request for a character of its own, with no archetype, no home and at the top of the project.
     *
     * @param name the name, as typed
     * @return the request
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static CreateCharacter named(@NotNull final String name) {
        return new CreateCharacter(name, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty());
    }

    /**
     * Returns this request with a home at a place on a map.
     *
     * @param map    the id of the map
     * @param object the stable id of the object on it
     * @return the request with the home
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public CreateCharacter livingAt(@NotNull final String map, @NotNull final String object) {
        return new CreateCharacter(this.name, this.archetype, this.inherits,
                Optional.of(Objects.requireNonNull(map, "map")), Optional.of(Objects.requireNonNull(object, "object")),
                this.folder, this.key);
    }

    /**
     * Returns this request with the export key to start from.
     *
     * @param key the key to start from; it is still kept free of every key the person can see
     * @return the request with the key
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public CreateCharacter keyed(@NotNull final String key) {
        return new CreateCharacter(this.name, this.archetype, this.inherits, this.homeMap, this.homeObject,
                this.folder, Optional.of(Objects.requireNonNull(key, "key")));
    }
}
