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
package de.splatgames.parison.dialog.play;

import de.splatgames.parison.dialog.document.DialogDocument;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * Walks through a conversation with every pick there is.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Walks {

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private Walks() {
    }

    /**
     * Returns the nodes that some walk passes or stands at.
     *
     * @param dialog the conversation
     * @return their ids
     */
    @NotNull
    public static Set<String> reached(@NotNull final DialogDocument dialog) {
        final Set<String> reached = new HashSet<>();
        for (final DialogWalk.Walked walked : all(dialog)) {
            walked.steps().forEach(step -> reached.add(step.node()));
            walked.stop().node().ifPresent(reached::add);
        }
        return reached;
    }

    /**
     * Tells whether some walk comes out of some nodes again.
     *
     * @param dialog the conversation
     * @param nodes  the ids of the nodes
     * @return whether a walk passes one of them and then goes elsewhere or is over
     */
    public static boolean isLeft(@NotNull final DialogDocument dialog, @NotNull final Collection<String> nodes) {
        for (final DialogWalk.Walked walked : all(dialog)) {
            final List<String> passed = new ArrayList<>(walked.steps().stream().map(Played.Step::node).toList());
            passed.add(walked.stop().node().orElse("over"));
            passed.subList(0, passed.indexOf(passed.stream().filter(nodes::contains).findFirst()
                    .orElseGet(passed::getFirst))).clear();
            if (nodes.contains(passed.getFirst()) && !nodes.containsAll(passed)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the jumps at which some walk is stopped in a circle in which nothing changes.
     *
     * @param dialog the conversation
     * @return their ids
     */
    @NotNull
    public static Set<String> certainLoops(@NotNull final DialogDocument dialog) {
        final Set<String> loops = new HashSet<>();
        for (final DialogWalk.Walked walked : all(dialog)) {
            if ("loop".equals(walked.stop().why())) {
                final List<Played.Step> steps = walked.steps();
                final int last = steps.size() - 1;
                int first = last - 1;
                while (first >= 0 && !steps.get(first).equals(steps.get(last))) {
                    first--;
                }
                final Set<String> inside = new HashSet<>(steps.subList(Math.max(0, first), last).stream()
                        .map(Played.Step::node).toList());
                if (dialog.nodes().stream().filter(node -> inside.contains(node.id())).noneMatch(node ->
                        switch (node.body().getClass().getSimpleName()) {
                            case "Changes", "Added", "Unknown" -> true;
                            default -> false;
                        })) {
                    loops.add(walked.stop().node().orElseThrow());
                }
            }
        }
        return loops;
    }

    /**
     * Walks until no pick leads to a place that was not stood at.
     *
     * @param dialog the conversation
     * @return the walks
     */
    @NotNull
    private static List<DialogWalk.Walked> all(@NotNull final DialogDocument dialog) {
        final List<DialogWalk.Walked> walks = new ArrayList<>();
        final Set<List<Object>> seen = new HashSet<>();
        final Deque<List<PlayRequest.Pick>> open = new ArrayDeque<>(List.of(List.of()));
        while (!open.isEmpty()) {
            final List<PlayRequest.Pick> picks = open.remove();
            final DialogWalk.Walked walked = Talk.play(dialog, Optional.empty(), picks);
            walks.add(walked);
            final boolean isNew = seen.add(List.of(walked.stop().why(), walked.stop().node().orElse(""),
                    walked.moment().situation().flags(), Set.copyOf(walked.taken())));
            if (isNew && picks.size() < 40) {
                for (final Played.Option option : walked.stop().options()) {
                    if ("offered".equals(option.state()) || "maybe".equals(option.state())) {
                        final List<PlayRequest.Pick> next = new ArrayList<>(picks);
                        next.add(new PlayRequest.Pick(walked.stop().node().orElseThrow(), option.outcome()));
                        open.add(next);
                    }
                }
            }
        }
        return walks;
    }
}
