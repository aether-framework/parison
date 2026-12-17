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

package de.splatgames.parison.server.common.names;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Which limit on exported paths an entry breaks, and by how much, so a client can say it in the reader's language.
 *
 * <p>{@link ExportPaths#check(List, boolean)} finds it; {@link #sentence()} says it in English for logs and API
 * clients that show the {@code detail} of a refusal. The {@link #kind()} is the stable part: {@code too-deep} when
 * the entry is nested deeper than {@link ExportPaths#MAX_DEPTH} folders, {@code too-long} when its exported path has
 * more than {@link ExportPaths#MAX_LENGTH} characters.
 *
 * @param kind  {@link #TOO_DEEP} or {@link #TOO_LONG}
 * @param value the measured depth in folders or length in characters
 * @param limit the limit that value breaks
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record PathProblem(@NotNull String kind, int value, int limit) {

    /**
     * The kind of an entry nested deeper than the limit allows.
     */
    @NotNull
    public static final String TOO_DEEP = "too-deep";

    /**
     * The kind of an entry whose exported path is longer than the limit allows.
     */
    @NotNull
    public static final String TOO_LONG = "too-long";

    /**
     * The name of the problem-document member that lists the places of a {@code path-limit} refusal.
     */
    @NotNull
    public static final String PLACES = "places";

    /**
     * The name of the problem-document member that counts the places a refusal leaves out of its list.
     */
    @NotNull
    public static final String MORE = "more";

    /**
     * Describes the members a {@code path-limit} refusal adds, for the API documentation of the endpoints that send
     * one.
     */
    @NotNull
    public static final String MEMBERS = "A path-limit problem document carries the member 'places', the places "
            + "beyond the limits sorted by exported path (at most 20), each {path, kind (too-deep or too-long), value, "
            + "limit}, and the member 'more', how many places it leaves out.";

    /**
     * The most places a refusal lists; {@link #MORE} counts the rest.
     */
    public static final int LISTED = 20;

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code kind} is neither {@link #TOO_DEEP} nor {@link #TOO_LONG}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PathProblem {
        Objects.requireNonNull(kind, "kind");
        if (!kind.equals(TOO_DEEP) && !kind.equals(TOO_LONG)) {
            throw new IllegalArgumentException("A path problem is too-deep or too-long, not " + kind);
        }
    }

    /**
     * Says the problem in English, as the end of a sentence that starts with what breaks the limit.
     *
     * @return the words, such as {@code "is nested 13 folders deep; the limit is 12, so an export can be unpacked on
     *         Windows"}
     */
    @NotNull
    public String sentence() {
        return this.kind.equals(TOO_DEEP)
                ? "is nested " + this.value + " folders deep; the limit is " + this.limit + ", so an export can be "
                        + "unpacked on Windows"
                : "has an exported path of " + this.value + " characters; the limit is " + this.limit + ", so an "
                        + "export can be unpacked on Windows";
    }

    /**
     * Names the problem at a place.
     *
     * @param path the exported path of the entry
     * @return the place
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    public Place at(@NotNull final String path) {
        return new Place(path, this.kind, this.value, this.limit);
    }

    /**
     * Builds a {@code path-limit} refusal that lists the places beyond the limits for clients, beside the English
     * detail.
     *
     * <p>The places are sorted by path; at most {@link #LISTED} are listed in the member {@link #PLACES} and the
     * member {@link #MORE} counts the rest (0 when all are listed).
     *
     * @param conflict whether the refusal is a {@code 409 Conflict} (a state that must change first) rather than a
     *                 {@code 422 Unprocessable Content}
     * @param detail   the English detail
     * @param places   the places beyond the limits
     * @return the exception
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static ApiException refusal(final boolean conflict,
                                       @NotNull final String detail,
                                       @NotNull final List<Place> places) {
        final List<Place> sorted = new ArrayList<>(places);
        sorted.sort(Comparator.comparing(Place::path).thenComparing(Place::kind));
        final List<Place> listed = List.copyOf(sorted.subList(0, Math.min(sorted.size(), LISTED)));
        final ApiException exception = conflict ? ApiException.conflict(ProblemType.PATH_LIMIT, detail)
                : ApiException.invalid(ProblemType.PATH_LIMIT, detail);
        return exception.with(PLACES, listed).with(MORE, sorted.size() - listed.size());
    }

    /**
     * One place beyond the limits on exported paths, as a refusal lists it.
     *
     * @param path  the exported path, escaped segments joined by {@code /}
     * @param kind  {@link #TOO_DEEP} or {@link #TOO_LONG}
     * @param value the measured depth in folders or length in characters
     * @param limit the limit that value breaks
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PathLimitPlace", description = "A place beyond the limits on exported paths, listed in the "
            + "'places' member of a path-limit problem document.")
    public record Place(
            @Schema(description = "The exported path: the escaped names joined by '/'.",
                    example = "Chapters/01 Awakening/Harbor") @NotNull String path,
            @Schema(description = "too-deep when nested deeper than the depth limit, too-long when the exported path "
                    + "is longer than the length limit.", allowableValues = {"too-deep", "too-long"},
                    example = "too-long") @NotNull String kind,
            @Schema(description = "The measured depth in folders or length in characters.", example = "214")
            int value,
            @Schema(description = "The limit the value breaks.", example = "200") int limit) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Place {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(kind, "kind");
        }
    }
}
