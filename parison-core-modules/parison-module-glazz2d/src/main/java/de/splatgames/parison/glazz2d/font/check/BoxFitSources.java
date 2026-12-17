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

import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.npc.api.character.CharacterContent;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What the box-fit check reads besides the character: the project's files and the texts of a character in every
 * language.
 *
 * <p>Implementations read the project's current state and are confined to the check run they belong to.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public interface BoxFitSources {

    /**
     * Reads a file of the project's assets.
     *
     * @param path the file's path relative to the assets' root, such as {@code ui/ui.json}
     * @return its bytes, or empty if there is no such file
     */
    @NotNull
    Optional<byte[]> file(@NotNull final String path);

    /**
     * Returns a text of a character in every language it has.
     *
     * @param character the character
     * @param text      which text: {@code name} or {@code description}
     * @return the text by language tag, such as {@code ja}; empty if the character has no such text
     */
    @NotNull
    @Unmodifiable
    Map<String, String> texts(@NotNull final ProjectDocument<CharacterContent> character, @NotNull final String text);
}
