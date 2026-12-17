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


package de.splatgames.parison.npc.appearance;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.appearance.Look;
import de.splatgames.parison.npc.api.appearance.Variant;
import de.splatgames.parison.npc.api.appearance.VariantChoice;
import de.splatgames.parison.npc.api.reference.RigRef;
import de.splatgames.parison.world.api.condition.Condition;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Checks on random variant sets that the pick of a character's variant is stable for the character and the game day:
 * the same answer every time, whatever the order of the variants, and untouched by variants that cannot win.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class VariantChoiceTest {

    /**
     * The look every variant carries; the pick never reads it.
     */
    private static final Look LOOK = new Look.Sheet(RigRef.of("01900000-0000-7000-8000-0000000000aa"),
            AssetRef.of(UUID.fromString("a0000000-0000-4000-8000-000000000001")));

    /**
     * Lists the seeds.
     *
     * @return the seeds the gate runs
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(20, LongStream.range(1, 401).toArray());
    }

    /**
     * Draws random variant sets, characters and days and checks every property of the pick.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    void pickIsStable(final long seed) {
        final Random random = new Random(seed);
        for (int round = 0; round < 200; round++) {
            final List<Variant> variants = variants(random);
            final Set<String> holding = new HashSet<>();
            variants.stream().filter(variant -> random.nextInt(3) > 0).forEach(variant -> holding.add(variant.id()));
            final Predicate<Variant> holds = variant -> holding.contains(variant.id());
            final String character = id(random);
            final long day = random.nextInt(4) == 0 ? random.nextLong() : random.nextInt(10_000);
            final Optional<Variant> picked = VariantChoice.pick(variants, holds, character, day);
            final String why = "seed " + seed + " round " + round;

            // Only a holding variant of the highest holding precedence is picked, and one is whenever one holds.
            final Optional<Integer> top = variants.stream().filter(holds).map(Variant::precedence)
                    .max(Integer::compare);
            assertThat(picked.isPresent()).as(why).isEqualTo(top.isPresent());
            picked.ifPresent(variant -> {
                assertThat(holding).as(why).contains(variant.id());
                assertThat(variant.precedence()).as(why).isEqualTo(top.orElseThrow());
            });

            // The same character on the same day gets the same answer, in any order of the variants.
            assertThat(VariantChoice.pick(variants, holds, character, day)).as(why).isEqualTo(picked);
            final List<Variant> shuffled = new ArrayList<>(variants);
            Collections.shuffle(shuffled, random);
            assertThat(VariantChoice.pick(shuffled, holds, character, day)).as(why).isEqualTo(picked);

            // Variants that cannot win change nothing: those that do not hold, and those below the top.
            final List<Variant> changed = new ArrayList<>();
            for (final Variant variant : variants) {
                final boolean loser = !holding.contains(variant.id()) || variant.precedence() < top.orElseThrow();
                changed.add(loser ? new Variant(variant.id(), variant.name(), variant.when(), variant.precedence(),
                        1 + random.nextInt(100), variant.look()) : variant);
            }
            changed.add(new Variant(id(random), "Never", Condition.ALWAYS, random.nextInt(100), 5, LOOK));
            assertThat(VariantChoice.pick(changed, holds, character, day)).as(why)
                    .isEqualTo(picked.map(variant -> changed.get(variants.indexOf(variant))));
        }
    }

    /**
     * Checks over many days that each variant of the top band is picked about as often as its weight says.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    void pickFollowsWeights(final long seed) {
        final Random random = new Random(seed);
        final List<Variant> variants = new ArrayList<>();
        int total = 0;
        for (int index = 0; index < 2 + random.nextInt(4); index++) {
            final int weight = 1 + random.nextInt(9);
            total += weight;
            variants.add(new Variant(id(random), "Variant", Condition.ALWAYS, 0, weight, LOOK));
        }
        final String character = id(random);
        final Map<String, Integer> counts = new HashMap<>();
        final int days = 20_000;
        for (long day = 0; day < days; day++) {
            counts.merge(VariantChoice.pick(variants, variant -> true, character, day).orElseThrow().id(), 1,
                    Integer::sum);
        }
        for (final Variant variant : variants) {
            final double share = counts.getOrDefault(variant.id(), 0) / (double) days;
            assertThat(share).as("seed %d variant of weight %d of %d", seed, variant.weight(), total)
                    .isCloseTo(variant.weight() / (double) total, org.assertj.core.data.Offset.offset(0.025));
        }
    }

    @Test
    @DisplayName("two characters on the same day, and one character on two days, do not all get the same pick")
    void pickVariesAcrossCharactersAndDays() {
        final Random random = new Random(7);
        final List<Variant> variants = List.of(
                new Variant(id(random), "A", Condition.ALWAYS, 0, 1, LOOK),
                new Variant(id(random), "B", Condition.ALWAYS, 0, 1, LOOK));
        final Set<String> picks = new HashSet<>();
        for (int index = 0; index < 20; index++) {
            picks.add(VariantChoice.pick(variants, variant -> true, id(random), 3).orElseThrow().id());
            picks.add(VariantChoice.pick(variants, variant -> true, "same", index).orElseThrow().id());
        }
        assertThat(picks).hasSize(2);
    }

    /**
     * Makes up to eight random variants.
     *
     * @param random the random source
     * @return the variants
     */
    @NotNull
    private static List<Variant> variants(@NotNull final Random random) {
        final List<Variant> variants = new ArrayList<>();
        for (int index = random.nextInt(9); index > 0; index--) {
            variants.add(new Variant(id(random), "Variant", Condition.ALWAYS, random.nextInt(5) - 2,
                    1 + random.nextInt(random.nextBoolean() ? 3 : 1000), LOOK));
        }
        return variants;
    }

    /**
     * Makes a random stable id.
     *
     * @param random the random source
     * @return the id
     */
    @NotNull
    private static String id(@NotNull final Random random) {
        return String.format("%08x-%04x-7%03x-8%03x-%012x", random.nextInt() & 0xFFFFFFFFL, random.nextInt(0x10000),
                random.nextInt(0x1000), random.nextInt(0x1000), random.nextLong() & 0xFFFFFFFFFFFFL);
    }
}
