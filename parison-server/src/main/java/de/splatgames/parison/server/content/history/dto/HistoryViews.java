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

package de.splatgames.parison.server.content.history.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import de.splatgames.parison.server.common.actor.dto.AgentView;
import de.splatgames.parison.server.content.history.service.ContentChangeKind;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * The JSON bodies of the content history API.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.content.history.web.v1.HistoryController
 */
public final class HistoryViews {

    /**
     * Prevents instantiation; the class only groups the body types.
     */
    private HistoryViews() {
    }

    /**
     * The person who made a change.
     *
     * @param username    the login name
     * @param displayName the name other users see
     * @param colorIndex  the person's place among the project's members ordered by login name, from 0, which picks
     *                    their color from the people palette; {@code null} if they are no member any more
     * @param agent       the agent that made the change for the person, or {@code null} when the person made it
     *                    themselves
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "HistoryPerson", description = "The person who made a change.")
    public record Person(
            @Schema(description = "The login name.", example = "aiko") @NotNull String username,
            @Schema(description = "The name other users see.", example = "Aiko Tanaka") @NotNull String displayName,
            @Schema(description = "The person's place among the project's current members ordered by login name, "
                    + "from 0. Clients pick the person's color with it: the people palette's color at that place, "
                    + "and the color for others beyond the palette's end, so a person has the same color on every "
                    + "screen of the project. null if the person is no member of the project any more.",
                    example = "0", nullable = true) @Nullable Integer colorIndex,
            @Schema(description = "The agent that made the change for the person; absent when the person made it "
                    + "themselves.", nullable = true) @JsonInclude(JsonInclude.Include.NON_NULL)
            @Nullable AgentView agent) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code username} or {@code displayName} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Person {
            Objects.requireNonNull(username, "username");
            Objects.requireNonNull(displayName, "displayName");
        }

        /**
         * Describes a person who made a change themselves.
         *
         * @param username    the login name
         * @param displayName the name other users see
         * @param colorIndex  the person's place among the project's members, or {@code null}
         * @throws NullPointerException if {@code username} or {@code displayName} is {@code null}
         */
        public Person(@NotNull final String username,
                      @NotNull final String displayName,
                      @Nullable final Integer colorIndex) {
            this(username, displayName, colorIndex, null);
        }

        /**
         * Returns this person with the agent that acted for them in one change.
         *
         * @param acting the agent, or {@code null} when the person acted themselves
         * @return the person with the agent
         */
        @NotNull
        public Person withAgent(@Nullable final AgentView acting) {
            return new Person(this.username, this.displayName, this.colorIndex, acting);
        }
    }

    /**
     * What a side of a change holds.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "HistoryValueState", enumAsRef = true, description = "What one side of a change holds: ABSENT "
            + "if the property did not exist (before) or was removed (after), PRESENT if the value is kept, TOO_LARGE "
            + "if it was longer than 16 KiB of JSON and only its length is kept.")
    public enum ValueState {

        /**
         * The property did not exist before, or was removed by the change.
         */
        ABSENT,

        /**
         * The value is kept.
         */
        PRESENT,

        /**
         * The value was too large to keep; only its length is known.
         */
        TOO_LARGE
    }

    /**
     * One side of a change.
     *
     * @param state  what the side holds
     * @param value  the value if {@link ValueState#PRESENT}, otherwise {@code null}; a present JSON {@code null} is a
     *               {@link tools.jackson.databind.node.NullNode}
     * @param length the UTF-8 length of the JSON text if {@link ValueState#TOO_LARGE}, otherwise {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "HistoryValue", description = "One side of a change: the value before or after it.")
    public record Value(
            @Schema(description = "What the side holds.") @NotNull ValueState state,
            @Schema(description = "The JSON value if the state is PRESENT, otherwise null. A present JSON null is a "
                    + "value too; the state tells it from an absent property.", nullable = true)
            @Nullable JsonNode value,
            @Schema(description = "The length of the value's JSON text in UTF-8 bytes if the state is TOO_LARGE, "
                    + "otherwise null.", example = "20480", nullable = true) @Nullable Integer length) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException     if {@code state} is {@code null}
         * @throws IllegalArgumentException if {@code value} or {@code length} does not match the state
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Value {
            Objects.requireNonNull(state, "state");
            if ((value != null) != (state == ValueState.PRESENT) || (length != null) != (state
                    == ValueState.TOO_LARGE)) {
                throw new IllegalArgumentException("A " + state + " value has "
                        + (state == ValueState.PRESENT ? "a value" : state == ValueState.TOO_LARGE ? "a length"
                        : "neither a value nor a length"));
            }
        }
    }

    /**
     * One change of one property of a document's content.
     *
     * @param id          the change id; pass it as {@code before} to read the page after it
     * @param path        the property's normalized path
     * @param kind        why the property changed
     * @param revision    the document's version after the latest save the change covers
     * @param dataVersion the data version the values are in
     * @param at          when the latest save the change covers happened
     * @param user        who made the change, or {@code null} for a deleted account
     * @param before      the value before the change
     * @param after       the value after the change
     * @param restorable  whether {@code after} can be written back: it is kept and in the document's current data
     *                    version
     * @param suggestion  the accepted suggestion the change wrote, or {@code null} for a change written directly
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "HistoryRevision", description = "One change of one property of a document's content. A "
            + "person's changes of the same property within ten minutes of each other are one change, from the "
            + "first value before to the latest value after.")
    public record Revision(
            @Schema(description = "The change id; pass it as 'before' to read the next page.") @NotNull UUID id,
            @Schema(description = "The property's normalized path: segments introduced by '/'; a property name with "
                    + "'~' written as ~0, '/' as ~1 and '{' as ~2; an element of an array of objects with unique "
                    + "string ids as its id in braces.", example = "/entries/{019a0000-0000-7000-8000-000000000001}"
                    + "/texts/ja/text") @NotNull String path,
            @Schema(description = "Why the property changed: EDIT, RESTORE (an earlier value written back) or "
                    + "IMPORT (from a file).") @NotNull ContentChangeKind kind,
            @Schema(description = "The document's version after the latest save this change covers.", example = "7")
            long revision,
            @Schema(description = "The data version the values are in. A change in an older data version than the "
                    + "document's is shown, but cannot be restored.", example = "2") int dataVersion,
            @Schema(description = "When the latest save this change covers happened.") @NotNull Instant at,
            @Schema(description = "Who made the change; null if the account was deleted, shown as a former member.",
                    nullable = true) @Nullable Person user,
            @Schema(description = "The value before the change.") @NotNull Value before,
            @Schema(description = "The value after the change.") @NotNull Value after,
            @Schema(description = "True if the value after the change can be written back to the document as it is: "
                    + "it was kept and is in the document's current data version. Writing it back needs the role "
                    + "EDITOR as every change does.") boolean restorable,
            @Schema(description = "The suggestion this change was written by accepting, with the agent that suggested "
                    + "it and who accepted it; absent for a change written directly.", nullable = true)
            @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable Suggested suggestion) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component other than {@code user} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Revision {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(before, "before");
            Objects.requireNonNull(after, "after");
        }

        /**
         * Describes a change written directly, not by accepting a suggestion.
         *
         * @param id          the change id
         * @param path        the property's normalized path
         * @param kind        why the property changed
         * @param revision    the document's version after the latest save the change covers
         * @param dataVersion the data version the values are in
         * @param at          when the latest save the change covers happened
         * @param user        who made the change, or {@code null} for a deleted account
         * @param before      the value before the change
         * @param after       the value after the change
         * @param restorable  whether {@code after} can be written back
         * @throws NullPointerException if a component other than {@code user} is {@code null}
         */
        public Revision(@NotNull final UUID id,
                        @NotNull final String path,
                        @NotNull final ContentChangeKind kind,
                        final long revision,
                        final int dataVersion,
                        @NotNull final Instant at,
                        @Nullable final Person user,
                        @NotNull final Value before,
                        @NotNull final Value after,
                        final boolean restorable) {
            this(id, path, kind, revision, dataVersion, at, user, before, after, restorable, null);
        }
    }

    /**
     * The latest change of one property.
     *
     * @param user who made it, or {@code null} for a deleted account
     * @param at   when it happened
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "HistoryLastChange", description = "Who changed a property last, and when.")
    public record LastChange(
            @Schema(description = "Who made the change; null if the account was deleted.", nullable = true)
            @Nullable Person user,
            @Schema(description = "When the change happened.") @NotNull Instant at) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code at} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public LastChange {
            Objects.requireNonNull(at, "at");
        }
    }

    /**
     * A rectangle in a grid's cells or an object set's units.
     *
     * @param x      the leftmost column or unit
     * @param y      the top row or unit
     * @param width  the columns or units across
     * @param height the rows or units down
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "HistoryBox", description = "A rectangle in a grid's cells or an object set's units.")
    public record Box(
            @Schema(description = "The leftmost column or unit.", example = "120") long x,
            @Schema(description = "The top row or unit.", example = "40") long y,
            @Schema(description = "The columns or units across, at least 1.", example = "12") long width,
            @Schema(description = "The rows or units down, at least 1.", example = "3") long height) {
    }

    /**
     * The cells a grid stroke changed, before and after it.
     *
     * @param id     the journal entry's id
     * @param target the part kind and layer
     * @param cells  the cells as {@code x, y, before, after} in a row
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "HistoryStrokeCells", description = "The cells a grid stroke changed: each as it was just before "
            + "the stroke's first slice and just after its last one, by the document versions the journal recorded.")
    public record StrokeCells(
            @Schema(description = "The journal entry's id.") @NotNull UUID id,
            @Schema(description = "The part kind and layer.", example = "tiles/ground") @NotNull String target,
            @Schema(description = "The changed cells, four numbers each: column, row, the value before and the value "
                    + "after.", example = "[10, 4, 0, 3]") @NotNull List<Long> cells) {

        /**
         * Checks that no component is missing.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public StrokeCells {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(target, "target");
            cells = List.copyOf(cells);
        }
    }

    /**
     * One stroke of a live edit: a brush stroke, a fill, a clear, or an object created, changed, moved or deleted.
     *
     * @param id        the stroke's entry id; pass it as {@code before} to read the next page
     * @param stroke    the client's stroke id
     * @param kind      what the stroke did
     * @param target    the part kind and layer
     * @param count     the cells written or objects changed
     * @param box       the rectangle the stroke touched
     * @param revision  the document's version after the stroke's latest slice
     * @param startedAt when the first slice was applied
     * @param at        when the latest slice was applied
     * @param user      who made the stroke, or {@code null} for a deleted account
     * @param suggestion the accepted suggestion the stroke wrote, or {@code null} for a stroke written directly
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "HistoryStroke", description = "One stroke of a live edit, however many slices it was sent in: "
            + "a brush stroke, a fill or a clear of grid cells, or an object created, changed, moved or deleted.")
    public record Stroke(
            @Schema(description = "The entry id; pass it as 'before' to read the next page.") @NotNull UUID id,
            @Schema(description = "The client's stroke id, shared by the stroke's slices.", example = "s-1f2e")
            @NotNull String stroke,
            @Schema(description = "What the stroke did: paint, fill, clear, create, update, move or delete.",
                    example = "paint") @NotNull String kind,
            @Schema(description = "The part kind and layer the stroke changed.", example = "tiles/ground")
            @NotNull String target,
            @Schema(description = "The cells written, or the objects changed, over all slices; a cell painted twice "
                    + "in one stroke counts twice.", example = "312") int count,
            @Schema(description = "The rectangle the stroke touched, in cells or the objects' units.") @NotNull Box box,
            @Schema(description = "The document's version after the stroke's latest slice.", example = "42")
            long revision,
            @Schema(description = "When the first slice was applied.") @NotNull Instant startedAt,
            @Schema(description = "When the latest slice was applied.") @NotNull Instant at,
            @Schema(description = "Who made the stroke; null if the account was deleted.", nullable = true)
            @Nullable Person user,
            @Schema(description = "The suggestion this stroke was written by accepting, with the agent that suggested "
                    + "it and who accepted it; absent for a stroke written directly.", nullable = true)
            @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable Suggested suggestion) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component other than {@code user} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Stroke {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(stroke, "stroke");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(box, "box");
            Objects.requireNonNull(startedAt, "startedAt");
            Objects.requireNonNull(at, "at");
        }
    }

    /**
     * The suggestion a change was written by accepting: who suggested it and who accepted it. The change itself is
     * written as the agent for its person, or, when the accepting person took the suggestion over because the agent
     * could no longer make it, in the accepting person's own name.
     *
     * @param id         the suggestion's id
     * @param agent      the agent that suggested it, with the person it suggested for; {@code null} once that person's
     *                   account is gone
     * @param acceptedBy who accepted it; {@code null} once their account is gone
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "HistorySuggestion", description = "The suggestion a change was written by accepting: the agent "
            + "that suggested it, for which person, and who accepted it.")
    public record Suggested(
            @Schema(description = "The suggestion's id.") @NotNull UUID id,
            @Schema(description = "The agent that suggested the change, with the person it suggested it for; null "
                    + "if that person's account was deleted.", nullable = true) @Nullable AgentView agent,
            @Schema(description = "Who accepted the suggestion; null if the account was deleted.", nullable = true)
            @Nullable Person acceptedBy) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code id} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Suggested {
            Objects.requireNonNull(id, "id");
        }
    }
}
