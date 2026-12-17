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
package de.splatgames.parison.story.agent;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.story.api.arc.ArcContent;
import de.splatgames.parison.story.api.point.PointContent;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The versions an agent reads and hands back when it writes: a short fingerprint of an arc, and one of the story
 * order. A tool that writes takes the version the agent read and refuses when the thing has another one now, so a
 * change made meanwhile by a person or another agent is never overwritten.
 *
 * <p>The order's version covers the id and rank of every point the caller sees, so it changes when a point is added,
 * moved or taken away, and stays when only the texts of a point change.
 *
 * <p>The class has only static members and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ReadVersions {

    /**
     * Creates nothing; the class has only static members.
     */
    private ReadVersions() {
        throw new AssertionError("No instances");
    }

    /**
     * Returns the version of an arc: a fingerprint of everything it holds.
     *
     * @param arc the arc
     * @return the version, sixteen hexadecimal digits
     * @throws NullPointerException if {@code arc} is {@code null}
     */
    @NotNull
    public static String arc(@NotNull final ArcContent arc) {
        Objects.requireNonNull(arc, "arc");
        return fingerprint(ArcContent.CODEC.encodeStart(JsonNodeOps.INSTANCE, arc)
                .getOrThrow(IllegalStateException::new).toString());
    }

    /**
     * Returns the version of the story order the points make.
     *
     * @param points the points the caller sees
     * @return the version, sixteen hexadecimal digits
     * @throws NullPointerException if {@code points} or an element is {@code null}
     */
    @NotNull
    public static String order(@NotNull final List<ProjectDocument<PointContent>> points) {
        Objects.requireNonNull(points, "points");
        final List<Map.Entry<String, String>> ranks = new ArrayList<>(points.size());
        points.forEach(point -> ranks.add(Map.entry(point.id(), point.content().rank())));
        return order(ranks);
    }

    /**
     * Returns the version of the story order from the points' ids and ranks.
     *
     * @param ranks the id and rank of every point the caller sees, in any order
     * @return the version, sixteen hexadecimal digits
     * @throws NullPointerException if {@code ranks} or an element is {@code null}
     */
    @NotNull
    public static String order(@NotNull final Iterable<Map.Entry<String, String>> ranks) {
        Objects.requireNonNull(ranks, "ranks");
        final List<Map.Entry<String, String>> sorted = new ArrayList<>();
        ranks.forEach(sorted::add);
        // The order the board shows: by rank, points that share one by id.
        sorted.sort(Map.Entry.<String, String>comparingByValue().thenComparing(Map.Entry.comparingByKey()));
        final StringBuilder text = new StringBuilder();
        for (final Map.Entry<String, String> point : sorted) {
            text.append(point.getKey()).append(' ').append(point.getValue()).append('\n');
        }
        return fingerprint(text.toString());
    }

    /**
     * Returns the first eight bytes of the SHA-256 hash of a text, in hexadecimal.
     *
     * @param text the text
     * @return the fingerprint
     */
    @NotNull
    private static String fingerprint(@NotNull final String text) {
        try {
            final byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 8);
        } catch (final NoSuchAlgorithmException missing) {
            throw new IllegalStateException("Every Java platform has SHA-256", missing);
        }
    }
}
