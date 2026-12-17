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

package de.splatgames.parison.story.point;

import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.action.NewDocument;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.story.api.KeptFields;
import de.splatgames.parison.story.api.StoryApi;
import de.splatgames.parison.story.api.agent.StoryAgents;
import de.splatgames.parison.story.api.point.Agreement;
import de.splatgames.parison.story.api.point.PointContent;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * The actions of the list of points: make points from sentences, put points in another order, let a document's
 * name follow its title, and move a point to the trash.
 *
 * <p>Each runs as the person who asks, with their rights, and changes everything it means or nothing. The browser gives
 * every sentence the id its point gets before it sends it, so a request that arrives again makes nothing, whatever
 * became of the point since: it may have been moved, rewritten, thrown away or hidden from the person. The answer does
 * not tell which.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PointActions {

    /**
     * The most characters of a document's name that is made from a title.
     */
    static final int NAME_LENGTH = 80;

    /**
     * The most points one request makes; the browser sends a longer paste in several requests.
     */
    static final int MAX_CREATED = 100;

    /**
     * Makes points, {@code core.story.points_create}.
     */
    @NotNull
    public static final ActionRef<Create, Stored> CREATE = ActionRef.of(StoryApi.ID, "points_create", 1,
            Create.class, Stored.class);

    /**
     * Gives points other ranks, {@code core.story.points_order}.
     */
    @NotNull
    public static final ActionRef<Order, Changed> ORDER = ActionRef.of(StoryApi.ID, "points_order", 1,
            Order.class, Changed.class);

    /**
     * Lets the name of a point's document follow its title, {@code core.story.point_name}.
     */
    @NotNull
    public static final ActionRef<Name, Changed> NAME = ActionRef.of(StoryApi.ID, "point_name", 1,
            Name.class, Changed.class);

    /**
     * Moves a point to the trash, {@code core.story.point_trash}.
     */
    @NotNull
    public static final ActionRef<Trash, Changed> TRASH = ActionRef.of(StoryApi.ID, "point_trash", 1,
            Trash.class, Changed.class);

    /**
     * The digits of a rank, ascending by character code, as ranks are compared.
     */
    @NotNull
    private static final String RANK_DIGITS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";

    /**
     * Where a point stores its rank.
     */
    @NotNull
    static final DocumentPath RANK = DocumentPath.ROOT.property("rank");

    /**
     * Not instantiated: the actions are functions.
     */
    private PointActions() {
    }

    /**
     * Declares the actions, and the tools agents add and order points with.
     *
     * @param module the module specification
     * @throws NullPointerException if {@code module} is {@code null}
     */
    public static void declare(@NotNull final ModuleSpec module) {
        Objects.requireNonNull(module, "module");
        module.action(CREATE, PointActions::create)
                .title("Add moments to the story")
                .intent(ToolIntent.ADD)
                .documents(StoryApi.POINT)
                .creates(StoryApi.POINT, PointActions::wanted);
        module.action(ORDER, PointActions::order)
                .title("Put the moments of the story in another order")
                .intent(ToolIntent.CHANGE)
                .documents(StoryApi.POINT);
        module.action(NAME, PointActions::name)
                .title("Name the document of a moment after its title")
                .intent(ToolIntent.CHANGE)
                .documents(StoryApi.POINT);
        module.action(TRASH, PointActions::trash)
                .title("Move a moment of the story to the trash")
                .intent(ToolIntent.DELETE)
                .documents(StoryApi.POINT);
        module.tool(StoryAgents.POINTS_ADD, new PointsAddTool())
                .title("Add story points")
                .description("Adds 1 to 100 points of the story, each a moment with a few words as its title, at one "
                        + "spot of the story order: after the point given, first with start, or last when after is "
                        + "left out, in the order given, as the story board adds them. A point may fill a slot of "
                        + "the story's shape that story_read lists. New points start as ideas. The answer gives the "
                        + "new ids and the version of the story order for points_move; change their texts with "
                        + "document_texts_change, their places with points_move. Points already there whose ranks "
                        + "leave no room take a new rank and keep their order, so this changes them as well. If one "
                        + "point cannot be added, none is.")
                .intent(ToolIntent.CHANGE)
                .documents(StoryApi.POINT);
        module.tool(StoryAgents.POINTS_MOVE, new PointsOrderTool())
                .title("Put story points in another order")
                .description("Moves 1 to 100 points of the story, together and in the order given, to one spot of "
                        + "the story order: after the point given, first with start, or last when after is left "
                        + "out, as a drag on the story board moves them. Only the moved points and those that must "
                        + "make room take a new place; every other point keeps its place. The answer gives the whole "
                        + "order as it is then and its new version. Give the version of the story order story_read "
                        + "gave, or the one the last points_add or points_move answered: if any point was added, "
                        + "moved or taken away since, nothing is moved.")
                .intent(ToolIntent.CHANGE)
                .documents(StoryApi.POINT);
    }

    /**
     * Turns a moment an agent creates through the generic creation tool into the input of {@link #CREATE}, so that
     * it gets a title and a place after every moment there is, as one added in the story editor does.
     *
     * @param wanted the name and folder the agent asked for; the name becomes the moment's title
     * @return the action's input for one point with a fresh id and no rank yet
     */
    @NotNull
    static Create wanted(@NotNull final NewDocument wanted) {
        return new Create(List.of(new Sentence(StableIds.next(), wanted.name(), "", Optional.empty())),
                wanted.folder());
    }

    /**
     * Makes points, each at most once, all of a request or none. A point without a rank goes after every point
     * there is, and after those of the request before it.
     *
     * @param call the call
     * @return how many points of the request are stored, which is all of them
     * @throws ActionFailure if there is no point or too many, an id is none or is named twice, a title is blank or too
     *                       long, or a rank is none
     */
    @NotNull
    static Stored create(@NotNull final ActionCall<Create> call) throws ActionFailure {
        final Create input = call.input();
        if (input.points().isEmpty() || input.points().size() > MAX_CREATED) {
            throw new ActionFailure("One request makes 1 to " + MAX_CREATED + " moments, not "
                    + input.points().size() + ", so nothing was made.");
        }
        final Set<String> ids = new HashSet<>();
        String last = null;
        for (final Sentence sentence : input.points()) {
            if (!StableIds.isValid(sentence.id()) || !ids.add(sentence.id())) {
                throw new ActionFailure("Every moment needs an id of its own, so nothing was made.");
            }
            final String title = sentence.title().strip();
            final Sentence placed;
            if (sentence.rank().isEmpty()) {
                if (last == null) {
                    last = call.documents().documents(StoryApi.POINT).stream()
                            .map(point -> point.content().rank()).max(String::compareTo).orElse(null);
                }
                last = last == null ? PointContent.FIRST_RANK : rankAfter(last);
                placed = new Sentence(sentence.id(), sentence.title(), last, sentence.slotId(), sentence.summary());
            } else {
                placed = sentence;
            }
            call.edits().createDocumentOnce(DocumentRef.of(sentence.id()), StoryApi.POINT,
                    input.folder().orElse(null), documentName(title), contentOf(title, placed));
        }
        return new Stored(input.points().size());
    }

    /**
     * Finds a short rank after one, with room for many more behind it, as the story editor does: the first digit that
     * is not the highest is raised and the rest dropped, or a digit is added.
     *
     * @param rank the rank
     * @return the later rank
     */
    @NotNull
    static String rankAfter(@NotNull final String rank) {
        for (int at = 0; at < rank.length(); at++) {
            final int digit = RANK_DIGITS.indexOf(rank.charAt(at));
            if (digit >= 0 && digit < RANK_DIGITS.length() - 1) {
                return rank.substring(0, at) + RANK_DIGITS.charAt(digit + 1);
            }
        }
        return rank + "1";
    }

    /**
     * Makes the content of a new point.
     *
     * @param title    the title, stripped
     * @param sentence what the person wrote
     * @return the content as JSON
     * @throws ActionFailure if the title is blank or too long, or the rank is none
     */
    @NotNull
    static JsonNode contentOf(@NotNull final String title, @NotNull final Sentence sentence)
            throws ActionFailure {
        if (title.isEmpty()) {
            throw new ActionFailure("A moment needs a few words, so nothing was made.");
        }
        final PointContent content;
        try {
            content = new PointContent(title, sentence.summary().filter(text -> !text.isBlank()).orElse(""),
                    sentence.slotId().orElse(""), sentence.rank(), List.of(), List.of(),
                    List.of(), Agreement.IDEA, List.of(), List.of(), KeptFields.NONE);
        } catch (final IllegalArgumentException invalid) {
            throw new ActionFailure("The moment cannot be stored like this (" + invalid.getMessage()
                    + "), so nothing was made.");
        }
        return PointContent.CODEC.encodeStart(JsonNodeOps.INSTANCE, content)
                .getOrThrow(IllegalStateException::new);
    }

    /**
     * Gives points other ranks. A point that is gone is left out: whoever removed it needs no place for it.
     *
     * @param call the call
     * @return how many points changed
     * @throws ActionFailure if a rank is none, or a point is named twice
     */
    @NotNull
    static Changed order(@NotNull final ActionCall<Order> call) throws ActionFailure {
        final Set<String> seen = new HashSet<>();
        int changed = 0;
        for (final Place place : call.input().places()) {
            if (!seen.add(place.id())) {
                throw new ActionFailure("One moment was given two places at once, so none was moved. Move it again.");
            }
            checkRank(place.rank());
            final DocumentRef point = DocumentRef.of(place.id());
            final Optional<ProjectDocument<PointContent>> found = call.find(StoryApi.POINT, point);
            if (found.isPresent() && !found.get().content().rank().equals(place.rank())) {
                call.edits().setText(point, RANK, found.get().content().rank(), place.rank());
                changed++;
            }
        }
        return new Changed(changed);
    }

    /**
     * Checks the rank of a move.
     *
     * @param rank the rank
     * @throws ActionFailure if a point cannot have it
     */
    private static void checkRank(@NotNull final String rank) throws ActionFailure {
        final PointContent empty = PointContent.EMPTY;
        try {
            new PointContent(empty.title(), empty.summary(), empty.slotId(), rank,
                    empty.threads(), empty.people(), empty.flags(), empty.state(), empty.notes(), empty.serves(),
                    empty.kept());
        } catch (final IllegalArgumentException invalid) {
            throw new ActionFailure("This is no place in the story (" + invalid.getMessage()
                    + "), so nothing was moved. Move it again.");
        }
    }

    /**
     * Names a point's document after its title, unless a person gave the document a name of its own.
     *
     * @param call the call
     * @return whether the name changed, as 1 or 0
     */
    @NotNull
    static Changed name(@NotNull final ActionCall<Name> call) {
        final Name input = call.input();
        final DocumentRef point = DocumentRef.of(input.id());
        final Optional<ProjectDocument<PointContent>> found = call.find(StoryApi.POINT, point);
        if (found.isEmpty()) {
            return new Changed(0);
        }
        final String current = found.get().name();
        final String next = documentName(found.get().content().title());
        if (next.isEmpty() || next.equals(current) || !current.equals(documentName(input.was()))) {
            return new Changed(0);
        }
        call.edits().renameDocument(point, input.version(), next);
        return new Changed(1);
    }

    /**
     * Moves a point to the trash.
     *
     * @param call the call
     * @return how many points were moved, 0 if it was gone already
     */
    @NotNull
    static Changed trash(@NotNull final ActionCall<Trash> call) {
        final DocumentRef point = DocumentRef.of(call.input().id());
        if (call.find(StoryApi.POINT, point).isEmpty()) {
            return new Changed(0);
        }
        call.edits().deleteDocument(point, call.input().version());
        return new Changed(1);
    }

    /**
     * Makes the name of a point's document from its title: one line, cut at a word if it is long.
     *
     * @param title the title
     * @return the name, at most {@value #NAME_LENGTH} characters and an ellipsis; empty for a blank title
     */
    @NotNull
    static String documentName(@NotNull final String title) {
        final String line = title.replaceAll("[\\s\\p{Cntrl}]+", " ").strip();
        if (line.length() <= NAME_LENGTH) {
            return line;
        }
        final int end = Character.isHighSurrogate(line.charAt(NAME_LENGTH - 1)) ? NAME_LENGTH - 1 : NAME_LENGTH;
        final int word = line.lastIndexOf(' ', end);
        return line.substring(0, word > NAME_LENGTH / 2 ? word : end) + "…";
    }

    /**
     * One point to make.
     *
     * @param id      the document id the point gets, a version 7 UUID the browser chose; the same whenever it asks
     *                again because an answer got lost
     * @param title   what happens, in a sentence
     * @param rank    the place among the points; empty puts it after every point there is
     * @param slotId  the id of the slot it stands in, or empty for none
     * @param summary what happens in more words, kept as written; empty, or only blanks, for none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Sentence(@NotNull String id, @NotNull String title, @NotNull String rank,
                           @NotNull Optional<String> slotId, @NotNull Optional<String> summary) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Sentence {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(title, "title");
            Objects.requireNonNull(rank, "rank");
            Objects.requireNonNull(slotId, "slotId");
            Objects.requireNonNull(summary, "summary");
        }

        /**
         * Makes a point without more words than its title.
         *
         * @param id     the document id the point gets
         * @param title  what happens, in a sentence
         * @param rank   the place among the points
         * @param slotId the id of the slot it stands in, or empty for none
         * @throws NullPointerException if an argument is {@code null}
         */
        public Sentence(@NotNull final String id, @NotNull final String title, @NotNull final String rank,
                        @NotNull final Optional<String> slotId) {
            this(id, title, rank, slotId, Optional.empty());
        }
    }

    /**
     * The points to make.
     *
     * @param points the points, 1 to {@value #MAX_CREATED}
     * @param folder the folder to put them in, or empty for the top of the project
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Create(@NotNull @Unmodifiable List<Sentence> points, @NotNull Optional<String> folder) {

        /**
         * Copies the points.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Create {
            points = List.copyOf(points);
            Objects.requireNonNull(folder, "folder");
        }
    }

    /**
     * Says that every point of a request is stored, by this request or by an earlier one.
     *
     * @param count the number of points of the request
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Stored(int count) {
    }

    /**
     * The new place of one point.
     *
     * @param id   the document id of the point
     * @param rank its new rank
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Place(@NotNull String id, @NotNull String rank) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Place {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(rank, "rank");
        }
    }

    /**
     * The points to move.
     *
     * @param places their new places, every point once
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Order(@NotNull @Unmodifiable List<Place> places) {

        /**
         * Copies the places.
         *
         * @throws NullPointerException if {@code places} or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Order {
            places = List.copyOf(places);
        }
    }

    /**
     * The point whose document gets its name from the title.
     *
     * @param id      the document id of the point
     * @param version the version the person saw
     * @param was     the title the document was named after; a document with another name keeps it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Name(@NotNull String id, long version, @NotNull String was) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException     if a component is {@code null}
         * @throws IllegalArgumentException if {@code version} is less than 1
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Name {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(was, "was");
            checkVersion(version);
        }
    }

    /**
     * The point to move to the trash.
     *
     * @param id      the document id of the point
     * @param version the version the person saw; what a colleague wrote since then is not thrown away unseen
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Trash(@NotNull String id, long version) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException     if {@code id} is {@code null}
         * @throws IllegalArgumentException if {@code version} is less than 1
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Trash {
            Objects.requireNonNull(id, "id");
            checkVersion(version);
        }
    }

    /**
     * How much an action changed.
     *
     * @param count the number of points
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Changed(int count) {
    }

    /**
     * Checks a version.
     *
     * @param version the version
     * @throws IllegalArgumentException if it is less than 1
     */
    private static void checkVersion(final long version) {
        if (version < 1) {
            throw new IllegalArgumentException("A version is at least 1, not " + version);
        }
    }
}
