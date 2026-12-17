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

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.format.ListedDocument;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.npc.api.Characters;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.story.api.reading.FlagName;
import de.splatgames.parison.story.api.reading.PersonName;
import de.splatgames.parison.story.api.reading.Presence;
import de.splatgames.parison.story.api.reading.Surroundings;
import de.splatgames.parison.story.catalog.ShapeSlot;
import de.splatgames.parison.story.catalog.StoryCatalog;
import de.splatgames.parison.translation.api.StringInfo;
import de.splatgames.parison.translation.api.TranslationApi;
import de.splatgames.parison.translation.api.TranslationStrings;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.settings.WorldSettings;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Names the characters and flags of a project through the modules that hold them, and the slots from the catalog.
 *
 * <p>A tool may list the characters' documents, so a character is called there as it is called in the project's tree.
 * A service may not: there the character is called by its name in the game, the source text in
 * Translation, and has no name while it has no such text or the text cannot be read.
 *
 * <p>A module that is missing, switched off, closed to the caller or published in another version answers nothing, and
 * what it holds is {@link Presence#UNAVAILABLE}.
 *
 * <p>Instances are immutable and thread-safe, as far as the services are.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ProjectSurroundings implements Surroundings {

    /**
     * The characters, or {@code null} if the Characters module does not answer.
     */
    @Nullable
    private final Characters characters;

    /**
     * The names in the tree by document id, or {@code null} if the documents may not be listed.
     */
    @Nullable
    private final Map<String, String> names;

    /**
     * The texts of the game, or {@code null} if the Translation module does not answer.
     */
    @Nullable
    private final TranslationStrings strings;

    /**
     * The world's settings, or {@code null} if the World module does not answer.
     */
    @Nullable
    private final WorldSettings world;

    /**
     * Creates the surroundings.
     *
     * @param services the services of the other modules
     * @param names    the names of the characters in the tree by document id, or {@code null}
     */
    private ProjectSurroundings(@NotNull final Services services, @Nullable final Map<String, String> names) {
        this.characters = services.find(NpcApi.CHARACTERS).orElse(null);
        this.names = names;
        this.strings = services.find(TranslationApi.STRINGS).orElse(null);
        this.world = services.find(WorldApi.WORLD_SERVICE).map(World::settings).orElse(null);
    }

    /**
     * Names characters by their name in the game.
     *
     * @param services the services of the other modules, for the person the reading is made for
     * @return the surroundings
     * @throws NullPointerException if {@code services} is {@code null}
     */
    @NotNull
    public static ProjectSurroundings of(@NotNull final Services services) {
        return new ProjectSurroundings(Objects.requireNonNull(services, "services"), null);
    }

    /**
     * Names characters by their name in the project's tree.
     *
     * @param services   the services of the other modules
     * @param characters the documents of the characters the reader may see
     * @return the surroundings
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static ProjectSurroundings of(@NotNull final Services services,
                                         @NotNull final List<ListedDocument> characters) {
        Objects.requireNonNull(services, "services");
        final Map<String, String> names = new HashMap<>();
        for (final ListedDocument character : Objects.requireNonNull(characters, "characters")) {
            names.put(character.id(), character.name());
        }
        return new ProjectSurroundings(services, names);
    }

    /**
     * Names a character.
     *
     * @param character the character
     * @return the character with its name, or with the reason why it has none
     */
    @NotNull
    @Override
    public PersonName person(@NotNull final CharacterRef character) {
        if (this.characters == null) {
            return new PersonName(character, Presence.UNAVAILABLE, "");
        }
        if (this.names != null) {
            final String name = this.names.get(character.character().id());
            return new PersonName(character, name == null ? Presence.GONE : Presence.FOUND, name == null ? "" : name);
        }
        final Optional<CharacterValues> values = this.characters.resolved(character);
        if (values.isEmpty()) {
            return new PersonName(character, Presence.GONE, "");
        }
        final TranslationStrings texts = this.strings;
        return new PersonName(character, Presence.FOUND, values.get().name().filter(name -> texts != null)
                .flatMap(name -> Objects.requireNonNull(texts).string(name.table().id(), name.entry()))
                .flatMap(StringInfo::source).orElse(""));
    }

    /**
     * Names a flag.
     *
     * @param flag the flag
     * @return the flag with its key, or with the reason why it has none
     */
    @NotNull
    @Override
    public FlagName flag(@NotNull final FlagRef flag) {
        if (this.world == null) {
            return new FlagName(flag, Presence.UNAVAILABLE, "", false);
        }
        return this.world.flag(flag.flag())
                .map(found -> new FlagName(flag, Presence.FOUND, found.key(), found.start()))
                .orElseGet(() -> new FlagName(flag, Presence.GONE, "", false));
    }

    /**
     * Returns the name of a slot of a shipped shape.
     *
     * @param shapeSlot the slot's key in the catalog
     * @return the name, or empty if the catalog has no such slot
     */
    @NotNull
    @Override
    public Optional<LocalizedText> slotLabel(@NotNull final String shapeSlot) {
        return StoryCatalog.shipped().slot(shapeSlot).map(ShapeSlot::label);
    }

    /**
     * Returns the question a slot of a shipped shape asks.
     *
     * @param shapeSlot the slot's key in the catalog
     * @return the question, or empty if the catalog has no such slot
     */
    @NotNull
    @Override
    public Optional<LocalizedText> slotQuestion(@NotNull final String shapeSlot) {
        return StoryCatalog.shipped().slot(shapeSlot).map(ShapeSlot::question);
    }
}
