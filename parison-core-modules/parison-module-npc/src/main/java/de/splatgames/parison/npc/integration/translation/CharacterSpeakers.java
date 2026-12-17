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

package de.splatgames.parison.npc.integration.translation;

import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.cast.CastContent;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.expression.Expression;
import de.splatgames.parison.npc.inherit.Archetypes;
import de.splatgames.parison.npc.inherit.Inheritance;
import de.splatgames.parison.npc.service.CharacterService;
import de.splatgames.parison.translation.api.SpeakerRef;
import de.splatgames.parison.translation.api.speaker.Speaker;
import de.splatgames.parison.translation.api.speaker.SpeakerSource;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Characters as the speakers of dialogue lines: a line names a character, and Translation shows its current name and
 * portrait.
 *
 * <p>The name is the character's document name, which a person sees in the explorer, cut to a speaker name's
 * length and without control characters; the character's key stands in for a name that is left with nothing. The
 * portrait is the character's first portrait, inherited ones included, in the order of the cast's expressions.
 *
 * <p>Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CharacterSpeakers implements SpeakerSource {

    /**
     * Creates the source.
     */
    public CharacterSpeakers() {
        // Stateless.
    }

    /**
     * Returns the document types that speak: characters.
     *
     * @return the character type
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<DocumentType<?>> types() {
        return List.of(NpcApi.CHARACTER);
    }

    /**
     * Returns how a character is shown as a speaker.
     *
     * @param ref       the speaker
     * @param documents the project's documents
     * @return the speaker, empty if the reference names no character
     */
    @NotNull
    @Override
    public Optional<Speaker> speaker(@NotNull final SpeakerRef ref, @NotNull final ProjectDocuments documents) {
        final String id = Objects.requireNonNull(ref, "ref").speaker().id();
        for (final ProjectDocument<CharacterContent> character : documents.documents(NpcApi.CHARACTER)) {
            if (character.id().equals(id)) {
                final CharacterValues values = Inheritance.resolve(id, character.content(),
                        Archetypes.of(documents)).values();
                return Optional.of(new Speaker(name(character), portrait(values, CharacterService.cast(documents))));
            }
        }
        return Optional.empty();
    }

    /**
     * Returns a character's name as a speaker name.
     *
     * @param character the character
     * @return a valid speaker name
     */
    @NotNull
    static String name(@NotNull final ProjectDocument<CharacterContent> character) {
        final String name = clean(character.name());
        return name.isEmpty() ? clean(character.content().key()) : name;
    }

    /**
     * Removes control characters, trims and cuts a text to a speaker name's length.
     *
     * @param text the text
     * @return the cleaned text, possibly empty
     */
    @NotNull
    private static String clean(@NotNull final String text) {
        final String plain = text.codePoints().filter(c -> Character.getType(c) != Character.CONTROL)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString().strip();
        if (plain.codePointCount(0, plain.length()) <= Speaker.MAX_NAME_LENGTH) {
            return plain;
        }
        return plain.substring(0, plain.offsetByCodePoints(0, Speaker.MAX_NAME_LENGTH)).strip();
    }

    /**
     * Returns a character's first portrait in the order of the cast's expressions.
     *
     * @param values the character's resolved values
     * @param cast   the cast
     * @return the portrait, empty if it has none
     */
    @NotNull
    static Optional<AssetRef> portrait(@NotNull final CharacterValues values, @NotNull final CastContent cast) {
        final Map<String, AssetRef> portraits = values.portraits().orElse(Map.of());
        if (portraits.isEmpty()) {
            return Optional.empty();
        }
        for (final Expression expression : cast.expressions()) {
            final AssetRef portrait = portraits.get(expression.id());
            if (portrait != null) {
                return Optional.of(portrait);
            }
        }
        return portraits.keySet().stream().sorted().findFirst().map(portraits::get);
    }
}
