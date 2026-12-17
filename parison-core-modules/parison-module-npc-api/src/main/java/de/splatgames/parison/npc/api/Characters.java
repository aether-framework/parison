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

package de.splatgames.parison.npc.api;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The characters of the project the caller works in, as the caller's person may see them.
 *
 * <p>Another module asks for it with {@link NpcApi#CHARACTERS} where it runs.
 *
 * <p>Implementations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface Characters {

    /**
     * Returns the characters of the project.
     *
     * @return the characters, archetypes not included
     */
    @NotNull
    @Unmodifiable
    List<CharacterRef> characters();

    /**
     * Returns a character's values with everything it inherits resolved.
     *
     * @param character the character
     * @return the values, or empty if there is no such character the caller may see
     * @throws NullPointerException if {@code character} is {@code null}
     */
    @NotNull
    Optional<CharacterValues> resolved(@NotNull final CharacterRef character);

    /**
     * Returns a character's aspect of one payload type, resolved by inheritance as the character's values are.
     *
     * <p>The character's own aspect of the type counts; a character without one takes it from the nearest archetype
     * of its chain that has one, unless the module that contributes the aspect declares it
     * {@linkplain de.splatgames.parison.npc.api.extension.CharacterAspect#inheritable() not inheritable}. The payload
     * is returned as stored, in whatever data version it is in; {@link #aspect(CharacterRef, PayloadType, DataVersion,
     * Codec)} reads it typed.
     *
     * @param character the character
     * @param type      the aspect's payload type
     * @return the aspect, or empty if there is no such character the caller may see, or neither it nor its archetypes
     *         hold the aspect
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.1.0
     */
    @NotNull
    Optional<ContributedPayload> aspect(@NotNull final CharacterRef character, @NotNull final PayloadType type);

    /**
     * Returns a character's aspect of one payload type, resolved by inheritance and read with the contributor's
     * codec, if it is in the contributor's current data version.
     *
     * <p>This is how a module reads what it keeps on characters wherever it runs, in a check, a condition term or a
     * service, so a character that inherits its aspect from an archetype is seen with it:
     *
     * <pre>{@code
     * Optional<Shop> shop = context.services().find(NpcApi.CHARACTERS)
     *         .flatMap(characters -> characters.aspect(mira, SHOP, ShopData.CURRENT, Shop.CODEC));
     * }</pre>
     *
     * @param <T>       the Java type of the aspect's data
     * @param character the character
     * @param type      the aspect's payload type
     * @param current   the contributor's current data version, as it declares the payload type
     * @param codec     the codec of the data in that version
     * @return the data, or empty as {@link #aspect(CharacterRef, PayloadType)} is, or if the aspect is in another
     *         data version or the codec refuses it
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.1.0
     */
    @NotNull
    default <T> Optional<T> aspect(@NotNull final CharacterRef character,
                                   @NotNull final PayloadType type,
                                   @NotNull final DataVersion current,
                                   @NotNull final Codec<T> codec) {
        Objects.requireNonNull(current, "current");
        Objects.requireNonNull(codec, "codec");
        return this.aspect(character, type).flatMap(payload -> payload.read(current, codec));
    }
}
