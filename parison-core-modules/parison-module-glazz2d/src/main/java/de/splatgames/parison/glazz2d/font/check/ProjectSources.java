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

package de.splatgames.parison.glazz2d.font.check;

import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.translation.api.StringRef;
import de.splatgames.parison.translation.api.TranslationApi;
import de.splatgames.parison.translation.api.TranslationStrings;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The sources of the box-fit check in a project: the project's files as the check's context reads them, and a
 * character's own texts in every language from the Translation module's strings.
 *
 * <p>Only the character's own name and description are read, not texts it inherits. Without the Translation module,
 * or when its service fails, a character has no texts and gets no problem.
 *
 * <p>Instances belong to one check run and its thread.
 *
 * @author Erik Pförtner
 * @since 0.3.0
 */
final class ProjectSources implements BoxFitSources {

    /**
     * The range of the Translation module's strings service this check speaks.
     */
    @NotNull
    private static final String STRINGS_RANGE = "^1.0";

    /**
     * The context of the run.
     */
    @NotNull
    private final CheckContext context;

    /**
     * Creates the sources of one run.
     *
     * @param context the context of the run
     * @throws NullPointerException if {@code context} is {@code null}
     */
    ProjectSources(@NotNull final CheckContext context) {
        this.context = Objects.requireNonNull(context, "context");
    }

    /**
     * Reads a file every member of the project may see.
     *
     * @param path the file's path from the top of the project, such as {@code ui/ui.json}
     * @return its bytes, or empty if there is no such file the check may read
     */
    @NotNull
    @Override
    public Optional<byte[]> file(@NotNull final String path) {
        return this.context.file(path);
    }

    /**
     * Returns a character's own name or description in every language it has a text in, drafts included.
     *
     * @param character the character
     * @param text      {@code name} or {@code description}
     * @return the texts by language tag; empty if the character has no own such text or the strings cannot be read
     */
    @NotNull
    @Unmodifiable
    @Override
    public Map<String, String> texts(@NotNull final ProjectDocument<CharacterContent> character,
                                     @NotNull final String text) {
        Objects.requireNonNull(character, "character");
        Objects.requireNonNull(text, "text");
        final CharacterValues values = character.content().values();
        final Optional<StringRef> ref = switch (text) {
            case "name" -> values.name();
            case "description" -> values.description();
            default -> Optional.empty();
        };
        if (ref.isEmpty()) {
            return Map.of();
        }
        try {
            return this.context.services().find(TranslationApi.STRINGS, STRINGS_RANGE)
                    .map((TranslationStrings strings) -> strings.texts(ref.get().table().id(), ref.get().entry()))
                    .orElse(Map.of());
        } catch (final RuntimeException failure) {
            return Map.of();
        }
    }
}
