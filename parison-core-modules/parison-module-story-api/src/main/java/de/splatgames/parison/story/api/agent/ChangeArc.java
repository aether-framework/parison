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
package de.splatgames.parison.story.api.agent;

import de.splatgames.parison.module.api.tool.ToolField;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The arguments of {@link StoryAgents#ARC_CHANGE}: what a character's arc says, field by field. A field left out
 * stays as it is; an empty text clears a text field. A character that has an arc needs the version of the arc the
 * agent read, so a change made meanwhile is never overwritten; a character without one needs none.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param character the id of the character
 * @param version   the version of the arc as {@link StoryAgents#STORY_READ} gave it; absent to begin an arc
 * @param role      the role in the story: lead, opposition, ally or other; never empty
 * @param want      what the character wants
 * @param lack      what the character lacks
 * @param flaw      the flaw that stands in the way
 * @param matters   who matters to the character
 * @param voice     how the character speaks
 * @param change    how the character changes
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ChangeArc(
        @ToolField(value = "The id of the character, as the NPC tools list them", maxLength = 36)
        @NotNull String character,
        @ToolField(value = "The version of the character's arc as story_read gave it; required when the character "
                + "has an arc, left out to begin one", maxLength = 16)
        @NotNull Optional<String> version,
        @ToolField(value = "The role in the story: lead, opposition, ally or other; it cannot be cleared, use other "
                + "for a character with no role of the three", maxLength = 20)
        @NotNull Optional<String> role,
        @ToolField(value = "What the character wants, outwardly", maxLength = 100_000) @NotNull Optional<String> want,
        @ToolField(value = "What the character lacks, inwardly", maxLength = 100_000) @NotNull Optional<String> lack,
        @ToolField(value = "The flaw that stands in the way", maxLength = 100_000) @NotNull Optional<String> flaw,
        @ToolField(value = "Who matters to the character: one person is enough, also one who never appears",
                maxLength = 100_000) @NotNull Optional<String> matters,
        @ToolField(value = "How the character speaks", maxLength = 100_000) @NotNull Optional<String> voice,
        @ToolField(value = "How the character changes over the story", maxLength = 100_000)
        @NotNull Optional<String> change) {
}
