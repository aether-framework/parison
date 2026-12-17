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

package de.splatgames.parison.cutscene.replay;

import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.replay.fold.SceneOutline;
import de.splatgames.parison.cutscene.replay.fold.TooLargeException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * How much can be timed at once.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ReplayLimits {

    /**
     * How many steps a scene may have, and how many of them may get an answer or a text.
     */
    private static final int MAX_STEPS = 2_000;

    /**
     * How many people a scene may have, and how many of them may be put somewhere.
     */
    private static final int MAX_PEOPLE = 64;

    /**
     * How deep steps may lie in each other.
     */
    private static final int MAX_LEVELS = 8;

    /**
     * How many looks and how many dimensions of the maps a memory may set.
     */
    private static final int MAX_SET = 64;

    /**
     * How many values may be sent in all.
     */
    private static final int MAX_VALUES = 200_000;

    /**
     * How many characters all answers and all texts may have together.
     */
    private static final long MAX_CHARACTERS = 1_000_000;

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private ReplayLimits() {
    }

    /**
     * Checks what was sent before any of it is read.
     *
     * @param sent the scene, the differences of the world and the places
     * @throws TooLargeException if it is too much
     */
    static void checkSent(@NotNull final Iterable<? extends JsonNode> sent) {
        final Deque<JsonNode> open = new ArrayDeque<>();
        for (final JsonNode one : sent) {
            checkScene(one.path("steps").size(), one.path("cast").size());
            open.add(one);
        }
        int values = 0;
        // Not by recursion, which something deep enough would break.
        while (!open.isEmpty()) {
            values++;
            if (values > MAX_VALUES) {
                throw new TooLargeException("This scene holds more than " + number(MAX_VALUES)
                        + " values. Split it into several scenes");
            }
            open.removeLast().forEach(open::add);
        }
    }

    /**
     * Checks what was assumed and said.
     *
     * @param answers the answers by step
     * @param places  who was put somewhere
     * @param texts   what is said, by step
     * @throws TooLargeException if it is too much
     */
    static void checkTold(@NotNull final Map<String, String> answers, @NotNull final Map<String, ?> places,
                          @NotNull final Map<String, String> texts) {
        checkSize(answers.size(), MAX_STEPS, "answers");
        checkSize(places.size(), MAX_PEOPLE, "places");
        checkSize(texts.size(), MAX_STEPS, "texts");
        for (final Map<String, String> told : List.of(answers, texts)) {
            checkSize(told.values().stream().mapToLong(String::length).sum(), MAX_CHARACTERS, "characters");
        }
    }

    /**
     * Checks a scene before anything is worked out on it.
     *
     * @param scene   the scene
     * @param outline its steps as they lie in each other
     * @throws TooLargeException if it is too large
     */
    static void check(@NotNull final Scene scene, @NotNull final SceneOutline outline) {
        checkScene(scene.steps().size(), scene.cast().size());
        for (final SceneOutline.Node node : outline.order()) {
            if (node.depth() > MAX_LEVELS) {
                throw new TooLargeException("The steps of this scene lie more than " + MAX_LEVELS
                        + " levels deep. Move the inner ones up, or into a scene of their own");
            }
            node.data(CoreSteps.MEMORY).ifPresent(memory -> {
                checkSize(memory.looks().size(), MAX_SET, "looks in one memory");
                checkSize(memory.variant().size(), MAX_SET, "dimensions in one memory");
            });
        }
    }

    /**
     * Checks how large a scene is.
     *
     * @param steps  how many steps it has
     * @param people how many people it has
     * @throws TooLargeException if one is too many
     */
    private static void checkScene(final int steps, final int people) {
        if (steps > MAX_STEPS) {
            throw new TooLargeException("This scene has " + number(steps) + " steps. Up to " + number(MAX_STEPS)
                    + " can be timed at once; split it into several scenes");
        }
        if (people > MAX_PEOPLE) {
            throw new TooLargeException("This scene has " + number(people) + " people. Up to " + MAX_PEOPLE
                    + " can be timed at once; take out who has nothing to do");
        }
    }

    /**
     * Checks a number.
     *
     * @param size how many there are
     * @param most how many there may be
     * @param what what they are
     * @throws TooLargeException if there are more
     */
    private static void checkSize(final long size, final long most, @NotNull final String what) {
        if (size > most) {
            throw new TooLargeException("These are " + number(size) + " " + what + ". Up to " + number(most)
                    + " can be timed at once");
        }
    }

    /**
     * Writes a number for a person.
     *
     * @param value the number
     * @return its digits in groups, the same on every server
     */
    @NotNull
    private static String number(final long value) {
        return String.format(Locale.ROOT, "%,d", value);
    }
}
