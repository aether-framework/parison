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
package de.splatgames.parison.npc.api.extension;

import de.splatgames.parison.module.api.payload.ContributedPayload;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The input of {@link AspectActions#SET}: which character's aspect to change, the aspect as the module read it, and
 * the aspect to store.
 *
 * <p>Both aspects are of the same payload type, the calling module's own. An empty {@code replaces} says the character
 * had no aspect of its own of the type; an empty {@code aspect} removes the character's own aspect, so it inherits the
 * archetype's again.
 *
 * @param character the id of the character or archetype
 * @param replaces  the character's own aspect of the type as the module read it, or empty if it had none
 * @param aspect    the aspect to store, or empty to remove the character's own one
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record SetAspect(@NotNull String character,
                        @NotNull Optional<ContributedPayload> replaces,
                        @NotNull Optional<ContributedPayload> aspect) {

    /**
     * Checks the input.
     *
     * @param character the id of the character or archetype
     * @param replaces  the aspect as read, or empty
     * @param aspect    the aspect to store, or empty
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if both aspects are empty, or they are of different payload types
     */
    public SetAspect {
        Objects.requireNonNull(character, "character");
        Objects.requireNonNull(replaces, "replaces");
        Objects.requireNonNull(aspect, "aspect");
        if (replaces.isEmpty() && aspect.isEmpty()) {
            throw new IllegalArgumentException("Name the aspect to store or the one to remove");
        }
        if (replaces.isPresent() && aspect.isPresent() && !replaces.get().type().equals(aspect.get().type())) {
            throw new IllegalArgumentException("The aspect " + aspect.get().type().id() + " cannot replace one of "
                    + replaces.get().type().id());
        }
    }

    /**
     * Returns the input that replaces the aspect as read with another one.
     *
     * @param character the id of the character or archetype
     * @param replaces  the character's own aspect as read, or {@code null} if it had none
     * @param aspect    the aspect to store
     * @return the input
     * @throws NullPointerException     if {@code character} or {@code aspect} is {@code null}
     * @throws IllegalArgumentException if the aspects are of different payload types
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static SetAspect replacing(@NotNull final String character,
                                      @Nullable final ContributedPayload replaces,
                                      @NotNull final ContributedPayload aspect) {
        return new SetAspect(character, Optional.ofNullable(replaces), Optional.of(Objects.requireNonNull(aspect,
                "aspect")));
    }

    /**
     * Returns the input that removes the character's own aspect.
     *
     * @param character the id of the character or archetype
     * @param replaces  the character's own aspect as read
     * @return the input
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static SetAspect removing(@NotNull final String character, @NotNull final ContributedPayload replaces) {
        return new SetAspect(character, Optional.of(Objects.requireNonNull(replaces, "replaces")), Optional.empty());
    }
}
