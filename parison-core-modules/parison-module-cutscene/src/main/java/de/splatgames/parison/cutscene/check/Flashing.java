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

package de.splatgames.parison.cutscene.check;

import de.splatgames.parison.cutscene.api.step.Flashes;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.api.step.StepLength;
import de.splatgames.parison.cutscene.replay.fold.SceneOutline;
import de.splatgames.parison.cutscene.replay.time.Timeline;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;

/**
 * Finds the steps that flash too often in one second, alone or together with what runs at the same time or right
 * before or after.
 *
 * <p>A flash is a pair of opposing changes in brightness. More than three flashes in any one second over a fifth of
 * the picture or more can cause seizures; so can a change to or from a saturated red. A change counts when the
 * luminance moves by a tenth or more and the darker side lies below 0.8, or when one side is unknown, such as the
 * picture beneath a flash. The changes of a step are spread evenly over its length; every second of a stretch counts
 * whatever falls into it, so steps that overlap and steps one right after the other are added up, but two ways of
 * one step never run together, so of those only the larger counts.
 *
 * <p>The numbers are what can be worked out from the scene, never a promise that it is safe: a game may draw more.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Flashing {

    /**
     * The most changes allowed in one second: three flashes.
     */
    static final int MOST_CHANGES = 6;

    /**
     * The smallest part of the picture that counts.
     */
    static final double AREA = 0.2;

    /**
     * The length of the window, in milliseconds.
     */
    private static final long WINDOW = 1_000;

    /**
     * What is close enough to a limit to count as on it.
     */
    private static final double EPSILON = 1e-9;

    /**
     * A color as {@code #rgb} or {@code #rrggbb}, perhaps with an alpha behind it.
     */
    private static final Pattern COLOR = Pattern.compile("#(?:[0-9a-fA-F]{3}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})");

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private Flashing() {
    }

    /**
     * Finds the steps that flash too much.
     *
     * @param outline  the steps and how they lie in each other
     * @param flashes  what each step flashes, by its id
     * @param timeline when each step happens; empty when that could not be worked out, so the steps are laid one
     *                 after the other in their own lengths, see {@link #laid(SceneOutline)}
     * @return what was found, at most one finding of each kind for each step, in reading order
     */
    @NotNull
    static List<Found> of(@NotNull final SceneOutline outline, @NotNull final Map<String, Flashes> flashes,
                          @NotNull final Optional<Timeline> timeline) {
        final List<Burst> bursts = new ArrayList<>();
        final Map<String, long[]> laid = timeline.isPresent() ? Map.of() : laid(outline);
        for (final SceneOutline.Node node : outline.order()) {
            final Flashes flash = flashes.getOrDefault(node.id(), Flashes.NONE);
            if (flash.changes() > 0) {
                final Burst burst = burst(node, flash, timeline.map(line -> line.steps().get(node.id())));
                final long[] at = laid.get(node.id());
                bursts.add(at == null ? burst : new Burst(burst.step(), burst.path(), true, (int) at[0], at[1], at[2],
                        burst.changes(), burst.area(), burst.general(), burst.red()));
            }
        }
        final Map<String, Found> found = new LinkedHashMap<>();
        for (final SceneOutline.Node node : outline.order()) {
            found.put(node.id() + " general", null);
            found.put(node.id() + " red", null);
        }
        measure(bursts, Burst::general, false, found);
        measure(bursts, Burst::red, true, found);
        return found.values().stream().filter(Objects::nonNull).toList();
    }

    /**
     * Adds what bursts of one kind do together.
     *
     * @param bursts all bursts
     * @param counts which of them count
     * @param red    whether these are red flashes
     * @param found  what was found, by step and kind
     */
    private static void measure(@NotNull final List<Burst> bursts, @NotNull final Predicate<Burst> counts,
                                final boolean red, @NotNull final Map<String, Found> found) {
        final Map<Object, List<Burst>> groups = new LinkedHashMap<>();
        for (final Burst burst : bursts) {
            if (counts.test(burst)) {
                groups.computeIfAbsent(burst.timed() ? burst.stretch() : burst, key -> new ArrayList<>()).add(burst);
            }
        }
        for (final List<Burst> group : groups.values()) {
            for (final Burst at : group) {
                for (final long start : new long[]{at.from(), at.end(), at.from() - WINDOW, at.end() - WINDOW}) {
                    window(group, start, red, found);
                }
            }
        }
    }

    /**
     * Adds what happens in one window.
     *
     * @param group the bursts that may run together
     * @param start where the window starts
     * @param red   whether these are red flashes
     * @param found what was found, by step and kind
     */
    private static void window(@NotNull final List<Burst> group, final long start, final boolean red,
                               @NotNull final Map<String, Found> found) {
        final List<Part> parts = new ArrayList<>();
        for (final Burst burst : group) {
            final double changes = burst.within(start);
            if (changes > EPSILON) {
                parts.add(new Part(burst, changes));
            }
        }
        final double[] sum = combine(parts, 0);
        if (sum[0] <= MOST_CHANGES + EPSILON || sum[1] < AREA - EPSILON) {
            return;
        }
        for (final Part part : parts) {
            found.merge(part.burst().step() + (red ? " red" : " general"),
                    new Found(part.burst().step(), red, sum[0] / 2, sum[1]),
                    (before, now) -> before == null || now.flashes() > before.flashes() ? now : before);
        }
    }

    /**
     * Adds up the changes of the parts of one window, taking only the larger of two ways that never run together.
     *
     * @param parts the parts
     * @param depth how deep the parts lie in steps that hold ways
     * @return the changes and the part of the picture, at most all of it
     */
    @NotNull
    private static double[] combine(@NotNull final List<Part> parts, final int depth) {
        double changes = 0;
        double area = 0;
        final Map<String, Map<String, List<Part>>> nested = new LinkedHashMap<>();
        for (final Part part : parts) {
            final List<String[]> path = part.burst().path();
            if (path.size() == depth) {
                changes += part.changes();
                area += part.burst().area();
            } else {
                nested.computeIfAbsent(path.get(depth)[0], container -> new LinkedHashMap<>())
                        .computeIfAbsent(path.get(depth)[1], way -> new ArrayList<>()).add(part);
            }
        }
        for (final Map<String, List<Part>> ways : nested.values()) {
            double[] best = {0, 0};
            for (final List<Part> way : ways.values()) {
                final double[] sum = combine(way, depth + 1);
                if (sum[0] > best[0] || (sum[0] == best[0] && sum[1] > best[1])) {
                    best = sum;
                }
            }
            changes += best[0];
            area += best[1];
        }
        return new double[]{changes, Math.min(1, area)};
    }

    /**
     * Lays the steps out in time where no timeline could be worked out, so that flashes one after the other are still
     * counted together: each step starts where the step before it ends if that one holds the scene, else where it
     * starts, and takes its own length or its kind's fixed one. A step whose length cannot be told without its data
     * or the game opens a new stretch, as it does in a timeline; steps in different stretches are never counted
     * together.
     *
     * @param outline the steps in reading order
     * @return for each step its stretch, its start in it and its length, by its id
     */
    @NotNull
    private static Map<String, long[]> laid(@NotNull final SceneOutline outline) {
        final Map<String, long[]> laid = new LinkedHashMap<>();
        int stretch = 0;
        long start = 0;
        long next = 0;
        for (final SceneOutline.Node node : outline.order()) {
            final OptionalLong length = lengthOf(node);
            if (length.isEmpty()) {
                stretch++;
                start = 0;
                next = 0;
                continue;
            }
            start = next;
            laid.put(node.id(), new long[]{stretch, start, length.getAsLong()});
            next = node.step().holds() ? start + length.getAsLong() : start;
        }
        return laid;
    }

    /**
     * Returns how long a step takes as far as it can be told without its data: its own length, else its kind's
     * fixed one.
     *
     * @param node the step
     * @return the milliseconds; empty when they cannot be told so
     */
    @NotNull
    private static OptionalLong lengthOf(@NotNull final SceneOutline.Node node) {
        if (node.step().length().isPresent()) {
            return OptionalLong.of(Math.max(0, node.step().length().getAsInt()));
        }
        final Optional<StepLength> kind = node.kind().map(StepKind::length);
        if (kind.isEmpty()) {
            return OptionalLong.empty();
        }
        return switch (kind.get().kind()) {
            case INSTANT -> OptionalLong.of(0);
            case MILLIS -> kind.get().millis().isPresent()
                    ? OptionalLong.of(kind.get().millis().getAsInt()) : OptionalLong.empty();
            default -> OptionalLong.empty();
        };
    }

    /**
     * Turns a step into a burst.
     *
     * @param node  the step
     * @param flash what it flashes
     * @param step  when it happens, if known
     * @return the burst
     */
    @NotNull
    private static Burst burst(@NotNull final SceneOutline.Node node, @NotNull final Flashes flash,
                               @NotNull final Optional<Timeline.Step> step) {
        final List<String[]> path = new ArrayList<>();
        for (SceneOutline.Node inner = node; inner.around().isPresent(); inner = inner.around().get()) {
            path.addFirst(new String[]{inner.around().get().id(), inner.outcome()});
        }
        final Optional<Timeline.Time> from = step.map(Timeline.Step::from).filter(Timeline.Time::known);
        final boolean timed = from.flatMap(Timeline.Time::millis).isPresent();
        final long length = step.map(Timeline.Step::length).filter(Timeline.Length::known)
                .flatMap(Timeline.Length::millis).orElse(0L);
        return new Burst(node.id(), List.copyOf(path), timed, from.flatMap(Timeline.Time::stretch).orElse(-1),
                from.flatMap(Timeline.Time::millis).orElse(0L), Math.max(0, length), flash.changes(), flash.area(),
                isGeneral(flash.colors()), isRed(flash.colors()));
    }

    /**
     * Tells whether a change between the colors is a flash of brightness.
     *
     * @param colors the colors at both ends; a missing or unreadable one is unknown
     * @return whether it counts
     */
    static boolean isGeneral(@NotNull final List<String> colors) {
        if (colors.size() < 2) {
            return true;
        }
        final OptionalDouble one = luminance(colors.get(0));
        final OptionalDouble other = luminance(colors.get(1));
        if (one.isEmpty() || other.isEmpty()) {
            return true;
        }
        return Math.abs(one.getAsDouble() - other.getAsDouble()) >= 0.1
                && Math.min(one.getAsDouble(), other.getAsDouble()) < 0.8;
    }

    /**
     * Tells whether a change between the colors goes to or from a saturated red.
     *
     * @param colors the colors at both ends
     * @return whether it counts
     */
    static boolean isRed(@NotNull final List<String> colors) {
        if (colors.size() == 2 && colors.get(0).equalsIgnoreCase(colors.get(1))) {
            return false;
        }
        for (final String color : colors) {
            final Optional<int[]> rgb = rgb(color);
            if (rgb.isPresent()) {
                final int sum = rgb.get()[0] + rgb.get()[1] + rgb.get()[2];
                if (sum > 0 && (double) rgb.get()[0] / sum >= 0.8) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Returns the relative luminance of a color, from 0 for black to 1 for white.
     *
     * @param color the color
     * @return the luminance; empty when the color cannot be read
     */
    @NotNull
    static OptionalDouble luminance(@NotNull final String color) {
        return rgb(color).map(rgb -> OptionalDouble.of(0.2126 * channel(rgb[0]) + 0.7152 * channel(rgb[1])
                + 0.0722 * channel(rgb[2]))).orElse(OptionalDouble.empty());
    }

    /**
     * Returns one channel as light.
     *
     * @param value the channel, 0 to 255
     * @return its share of light
     */
    private static double channel(final int value) {
        final double share = value / 255.0;
        return share <= 0.03928 ? share / 12.92 : Math.pow((share + 0.055) / 1.055, 2.4);
    }

    /**
     * Reads a color.
     *
     * @param color the color
     * @return red, green and blue, 0 to 255; empty when the color cannot be read
     */
    @NotNull
    private static Optional<int[]> rgb(@NotNull final String color) {
        final String text = color.strip();
        if (!COLOR.matcher(text).matches()) {
            return Optional.empty();
        }
        if (text.length() == 4) {
            return Optional.of(new int[]{Integer.parseInt(text.substring(1, 2), 16) * 17,
                    Integer.parseInt(text.substring(2, 3), 16) * 17, Integer.parseInt(text.substring(3, 4), 16) * 17});
        }
        return Optional.of(new int[]{Integer.parseInt(text.substring(1, 3), 16),
                Integer.parseInt(text.substring(3, 5), 16), Integer.parseInt(text.substring(5, 7), 16)});
    }

    /**
     * A step that flashes too much.
     *
     * @param step    the step
     * @param red     whether it is about red flashes
     * @param flashes the flashes in the worst second it takes part in
     * @param area    the part of the picture in that second
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Found(@NotNull String step, boolean red, double flashes, double area) {
    }

    /**
     * The flashes of one step.
     *
     * @param step    the step
     * @param path    the steps around it and the ways it lies in, from the outside in
     * @param timed   whether it is known when it starts
     * @param stretch the stretch it lies in
     * @param from    when it starts in its stretch
     * @param length  how long it takes; 0 when it is a moment or unknown
     * @param changes how often the brightness changes
     * @param area    the part of the picture
     * @param general whether it changes brightness enough
     * @param red     whether it goes to or from a saturated red
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Burst(@NotNull String step, @NotNull List<String[]> path, boolean timed, int stretch, long from,
                         long length, int changes, double area, boolean general, boolean red) {

        /**
         * Returns when it is over.
         *
         * @return the end in its stretch
         */
        long end() {
            return this.from + this.length;
        }

        /**
         * Returns how many of its changes fall into a window.
         *
         * @param start where the window starts
         * @return the changes, spread evenly over its length
         */
        double within(final long start) {
            final long close = start + WINDOW;
            if (this.length == 0) {
                return this.from >= start && this.from <= close ? this.changes : 0;
            }
            final long overlap = Math.min(end(), close) - Math.max(this.from, start);
            return overlap <= 0 ? 0 : this.changes * (double) overlap / this.length;
        }
    }

    /**
     * What one burst brings into a window.
     *
     * @param burst   the burst
     * @param changes its changes in the window
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Part(@NotNull Burst burst, double changes) {
    }
}
