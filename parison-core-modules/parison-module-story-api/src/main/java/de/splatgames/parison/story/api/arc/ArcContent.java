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

package de.splatgames.parison.story.api.arc;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.story.api.KeptFields;
import de.splatgames.parison.story.api.internal.Checks;
import de.splatgames.parison.story.api.internal.KeepingCodec;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The arc of one character, the content of a {@code core.story:arc} document.
 *
 * <p>Each answer is a field of its own, so history and merging work per question. A project has one arc per
 * character. What the Characters module knows about the character stays there and is never copied.
 *
 * <p>A text has at most 100,000 characters, a key or an id at most 128 and a list at most 10,000 elements; a value
 * past a limit is refused, never shortened.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param character the character, tracked; empty until one is chosen
 * @param role      what the character is to the story
 * @param want      what the character wants; may be empty
 * @param lack      what the character lacks; may be empty
 * @param flaw      what stands in the character's own way; may be empty
 * @param matters   who matters to the character; may be empty
 * @param voice     how the character speaks; may be empty
 * @param change    what changes in the character; may be empty
 * @param kept      the stored fields this version does not know, {@link KeptFields#NONE} for a new value
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ArcContent(@NotNull Optional<CharacterRef> character,
                         @NotNull StoryRole role,
                         @NotNull String want,
                         @NotNull String lack,
                         @NotNull String flaw,
                         @NotNull String matters,
                         @NotNull String voice,
                         @NotNull String change,
                         @NotNull KeptFields kept) {

    /**
     * An arc nobody has written anything about yet, of no character.
     */
    @NotNull
    public static final ArcContent EMPTY = new ArcContent(Optional.empty(), StoryRole.OTHER, "", "", "", "", "", "",
            KeptFields.NONE);

    /**
     * Reads and writes the components by name and keeps unknown fields beside them.
     */
    @NotNull
    public static final Codec<ArcContent> CODEC = KeepingCodec.derive(ArcContent.class);

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component or an element is {@code null}
     * @throws IllegalArgumentException if a component breaks the rules the type names
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ArcContent {
        Objects.requireNonNull(character, "character");
        Objects.requireNonNull(role, "role");
        Checks.text(want, "want");
        Checks.text(lack, "lack");
        Checks.text(flaw, "flaw");
        Checks.text(matters, "who matters");
        Checks.text(voice, "voice");
        Checks.text(change, "change");
        Objects.requireNonNull(kept, "kept");
    }
}
