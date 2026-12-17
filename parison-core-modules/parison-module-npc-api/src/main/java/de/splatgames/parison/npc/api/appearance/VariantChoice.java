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


package de.splatgames.parison.npc.api.appearance;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Picks the variant a character wears on a game day: of the variants whose condition holds, those with the highest
 * precedence compete, and one of them wins with a chance in proportion to its weight.
 *
 * <p>The pick is stable: the same character on the same day gets the same variant every time it is asked, on the
 * server and in the browser, whatever the order of the variants and whatever variants that cannot win look like. It
 * is a function of the character's id, the day and the competing variants alone: they are put in order of their ids,
 * the {@linkplain #roll(String, long) roll} of the character's day modulo the sum of their weights falls into one
 * variant's share, and that variant wins.
 *
 * {@snippet lang=java :
 * Optional<Variant> today = VariantChoice.pick(appearance.variants(),
 *         variant -> world.test(variant.when(), situation, scope) == Truth.TRUE, characterId, situation.day());
 * }
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class VariantChoice {

    /**
     * The offset basis of 32-bit FNV-1a.
     */
    private static final int FNV_BASIS = 0x811c9dc5;

    /**
     * The prime of 32-bit FNV-1a.
     */
    private static final int FNV_PRIME = 0x01000193;

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private VariantChoice() {
    }

    /**
     * Picks the variant a character wears on a day.
     *
     * @param variants  the character's variants
     * @param holds     whether a variant's condition holds now; a condition whose truth is unknown does not hold
     * @param character the character's document id
     * @param day       the game day, counted from the first day
     * @return the variant worn, or empty if no variant's condition holds and the base look is worn
     * @throws NullPointerException if an argument or an element is {@code null}
     */
    @NotNull
    public static Optional<Variant> pick(@NotNull final List<Variant> variants,
                                         @NotNull final Predicate<Variant> holds,
                                         @NotNull final String character, final long day) {
        Objects.requireNonNull(holds, "holds");
        Objects.requireNonNull(character, "character");
        final List<Variant> competing = new ArrayList<>();
        int top = Integer.MIN_VALUE;
        for (final Variant variant : Objects.requireNonNull(variants, "variants")) {
            if (!holds.test(Objects.requireNonNull(variant, "variant"))) {
                continue;
            }
            if (competing.isEmpty() || variant.precedence() > top) {
                competing.clear();
                top = variant.precedence();
            }
            if (variant.precedence() == top) {
                competing.add(variant);
            }
        }
        if (competing.isEmpty()) {
            return Optional.empty();
        }
        competing.sort(Comparator.comparing(Variant::id));
        long total = 0;
        for (final Variant variant : competing) {
            total += variant.weight();
        }
        long left = roll(character, day) % total;
        for (final Variant variant : competing) {
            if (left < variant.weight()) {
                return Optional.of(variant);
            }
            left -= variant.weight();
        }
        throw new IllegalStateException("The roll lies within the sum of the weights");
    }

    /**
     * Returns the number a character's day rolls: 32-bit FNV-1a over the UTF-8 bytes of
     * {@code "<character>/<day>"} (the day in decimal), then the final mix of MurmurHash3.
     *
     * @param character the character's document id
     * @param day       the game day
     * @return the roll, in {@code 0..2^32-1}
     * @throws NullPointerException if {@code character} is {@code null}
     */
    @Contract(pure = true)
    public static long roll(@NotNull final String character, final long day) {
        int hash = FNV_BASIS;
        for (final byte value : (Objects.requireNonNull(character, "character") + "/" + day)
                .getBytes(StandardCharsets.UTF_8)) {
            hash ^= value & 0xFF;
            hash *= FNV_PRIME;
        }
        hash ^= hash >>> 16;
        hash *= 0x85ebca6b;
        hash ^= hash >>> 13;
        hash *= 0xc2b2ae35;
        hash ^= hash >>> 16;
        return Integer.toUnsignedLong(hash);
    }
}
