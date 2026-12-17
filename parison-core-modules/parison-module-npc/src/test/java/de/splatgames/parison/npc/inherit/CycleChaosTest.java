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


package de.splatgames.parison.npc.inherit;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Lets three people change at random which archetype archetypes inherit from, each judged against a view that may be
 * stale, as saves at the same time are. A change that would loop in the person's view is refused; loops that only the
 * combination of saves makes are found on every read, resolution never runs in circles, never changes a value, and
 * cutting each loop at one archetype repairs it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CycleChaosTest {

    /**
     * The number of archetypes.
     */
    private static final int ARCHETYPES = 8;

    /**
     * Lists the seeds.
     *
     * @return the seeds of this run
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(20, LongStream.range(1, 401).toArray());
    }

    /**
     * Runs one seed.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    @DisplayName("loops are refused where seen, found where saves made them, and never lose a value")
    void loopsAreRefusedOrFound(final long seed) {
        final Random random = new Random(seed);
        final Map<String, CharacterContent> store = new LinkedHashMap<>();
        final Map<String, CharacterContent> initial = new LinkedHashMap<>();
        for (int index = 0; index < ARCHETYPES; index++) {
            final String id = InheritanceChaosTest.id(String.format("%02x", 0x40 + index));
            final CharacterContent content = new CharacterContent("archetype_" + index, List.of(), Optional.empty(),
                    Slot.WALK_SPEED.with(CharacterValues.INHERIT_ALL, Optional.of(0.5 + index)), List.of(),
                    Map.of(), OptionalInt.empty());
            store.put(id, content);
            initial.put(id, content);
        }
        final List<String> ids = new ArrayList<>(store.keySet());
        final Set<String> trashed = new HashSet<>();
        final List<Map<String, CharacterContent>> views = new ArrayList<>();
        for (int person = 0; person < 3; person++) {
            views.add(visible(store, trashed));
        }
        final Map<String, Deque<CharacterContent>> history = new HashMap<>();
        for (int step = 0; step < 160; step++) {
            final int roll = random.nextInt(100);
            final String id = ids.get(random.nextInt(ids.size()));
            final String when = "step " + step;
            if (roll < 60) {
                final int person = random.nextInt(views.size());
                final Map<String, CharacterContent> view = views.get(person);
                final boolean fresh = view.equals(visible(store, trashed));
                final int pick = random.nextInt(ids.size() + 1);
                final String parent = pick < ids.size() ? ids.get(pick) : null;
                final CharacterContent before = view.getOrDefault(id, store.get(id));
                final CharacterContent after = withParent(store.get(id), parent);
                final String refusal = Inheritance.refusal(id, before, after, Archetypes.of(view));
                final boolean loops = !Objects.equals(before.inherits(), after.inherits())
                        && InheritanceChaosTest.Run.reachesSelf(id, parent, view);
                assertThat(refusal != null).as("%s: refusal of %s -> %s", when, id, parent).isEqualTo(loops);
                if (refusal == null) {
                    history.computeIfAbsent(id, _ -> new ArrayDeque<>()).push(store.get(id));
                    store.put(id, after);
                    final boolean changed = !Objects.equals(before.inherits(), after.inherits());
                    if (fresh && changed && !trashed.contains(id)) {
                        assertThat(InheritanceChaosTest.Run.reachesSelf(id, parent, visible(store, trashed)))
                                .as("%s: a change of inherits judged on a fresh view never loops", when).isFalse();
                    }
                }
            } else if (roll < 75) {
                views.set(random.nextInt(views.size()), visible(store, trashed));
            } else if (roll < 88) {
                final Deque<CharacterContent> earlier = history.get(id);
                if (earlier != null && !earlier.isEmpty()) {
                    store.put(id, earlier.pop());
                }
            } else if (!trashed.remove(id)) {
                trashed.add(id);
            }
            check(when, store, trashed, initial);
        }
        for (final String id : ids) {
            trashed.remove(id);
        }
        for (int round = 0; round <= ARCHETYPES; round++) {
            final Archetypes archetypes = Archetypes.of(visible(store, trashed));
            final Optional<String> looping = ids.stream()
                    .map(id -> Inheritance.resolve(id, store.get(id), archetypes).broken())
                    .flatMap(Optional::stream)
                    .filter(broken -> broken.kind() == Break.Kind.CYCLE)
                    .map(Break::archetype)
                    .findFirst();
            if (looping.isEmpty()) {
                break;
            }
            final String cut = looping.get();
            final CharacterContent before = store.get(cut);
            final CharacterContent after = withParent(before, null);
            assertThat(Inheritance.refusal(cut, before, after, archetypes)).as("cutting a loop is allowed").isNull();
            store.put(cut, after);
            check("repair " + round, store, trashed, initial);
        }
        final Archetypes archetypes = Archetypes.of(visible(store, trashed));
        for (final String id : ids) {
            assertThat(Inheritance.resolve(id, store.get(id), archetypes).broken())
                    .as("after the repair %s", id).isEmpty();
        }
    }

    /**
     * Checks every archetype: its resolution ends, matches the model's walk, and no value changed.
     *
     * @param when    the step, for messages
     * @param store   the stored contents
     * @param trashed the archetypes in the trash
     * @param initial the contents as made, whose values never change
     */
    private static void check(@NotNull final String when, @NotNull final Map<String, CharacterContent> store,
                              @NotNull final Set<String> trashed,
                              @NotNull final Map<String, CharacterContent> initial) {
        final Archetypes archetypes = Archetypes.of(visible(store, trashed));
        for (final Map.Entry<String, CharacterContent> entry : store.entrySet()) {
            final String id = entry.getKey();
            assertThat(entry.getValue().values()).as("%s: values of %s", when, id)
                    .isEqualTo(initial.get(id).values());
            final Resolution resolution = Inheritance.resolve(id, entry.getValue(), archetypes);
            final List<String> chain = new ArrayList<>();
            final Set<String> seen = new HashSet<>();
            seen.add(id);
            Break broken = null;
            String next = parentOf(entry.getValue());
            while (next != null) {
                if (!store.containsKey(next) || trashed.contains(next)) {
                    broken = new Break(Break.Kind.MISSING, next);
                    break;
                }
                if (!seen.add(next)) {
                    broken = new Break(Break.Kind.CYCLE, next);
                    break;
                }
                chain.add(next);
                next = parentOf(store.get(next));
            }
            assertThat(resolution.chain()).as("%s: chain of %s", when, id).isEqualTo(chain);
            assertThat(resolution.broken()).as("%s: break of %s", when, id).isEqualTo(Optional.ofNullable(broken));
            assertThat(resolution.chain().size()).as("%s: chain length", when).isLessThan(ARCHETYPES);
            assertThat(resolution.valueFrom().get(Slot.WALK_SPEED)).as("%s: own value of %s wins", when, id)
                    .isEqualTo(id);
        }
    }

    /**
     * Lists the archetypes a person sees: those not in the trash.
     *
     * @param store   the stored contents
     * @param trashed the archetypes in the trash
     * @return a copy of the visible ones
     */
    @NotNull
    private static Map<String, CharacterContent> visible(@NotNull final Map<String, CharacterContent> store,
                                                         @NotNull final Set<String> trashed) {
        final Map<String, CharacterContent> visible = new LinkedHashMap<>(store);
        visible.keySet().removeAll(trashed);
        return visible;
    }

    /**
     * Reads the archetype a content inherits from.
     *
     * @param content the content
     * @return the archetype's id, or {@code null}
     */
    @Nullable
    private static String parentOf(@NotNull final CharacterContent content) {
        return content.inherits().map(ref -> ref.archetype().id()).orElse(null);
    }

    /**
     * Changes the archetype a content inherits from.
     *
     * @param content the content
     * @param parent  the archetype's id, or {@code null} for none
     * @return the changed content
     */
    @NotNull
    private static CharacterContent withParent(@NotNull final CharacterContent content, @Nullable final String parent) {
        return new CharacterContent(content.key(), content.formerKeys(),
                Optional.ofNullable(parent).map(ArchetypeRef::of), content.values(), content.aspects(),
                content.fields(), content.instanceLimit());
    }
}
