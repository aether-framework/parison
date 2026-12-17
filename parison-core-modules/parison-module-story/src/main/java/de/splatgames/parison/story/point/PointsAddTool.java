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

import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.story.agent.ReadVersions;
import de.splatgames.parison.story.api.StoryApi;
import de.splatgames.parison.story.api.agent.AddPoints;
import de.splatgames.parison.story.api.agent.AddedPoints;
import de.splatgames.parison.story.api.story.StoryContent;
import de.splatgames.parison.story.api.story.StorySlot;
import de.splatgames.parison.story.point.PointActions.Sentence;
import de.splatgames.parison.story.point.PointRanks.Placed;
import de.splatgames.parison.story.point.PointRanks.Ranked;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;

/**
 * Adds story points at one spot of the order, {@code core.story.points_add}, as the board adds them: each new point is
 * an idea with a title, ranked between its neighbors; points that share the rank before the spot are spread out to
 * make room, and points whose ranks grew too long are ranked afresh.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PointsAddTool implements ToolProvider<AddPoints, AddedPoints> {

    /**
     * Creates the tool.
     */
    PointsAddTool() {
        // Nothing to set up.
    }

    /**
     * Adds the points.
     *
     * @param call the call
     * @return the ids of the new points
     * @throws ToolFailure if no point is given, a title is empty, a slot is not one of the story's, or the point to
     *                     follow is not one the caller may see; nothing is written then
     */
    @NotNull
    @Override
    public ToolResult<AddedPoints> call(@NotNull final ToolCall<AddPoints> call) throws ToolFailure {
        final AddPoints input = call.input();
        if (input.points().isEmpty() || input.points().size() > PointActions.MAX_CREATED) {
            throw new ToolFailure("Nothing was written: give 1 to " + PointActions.MAX_CREATED + " points");
        }
        final Set<String> slots = call.documents().documents(StoryApi.STORY).stream()
                .map(ProjectDocument::content).map(StoryContent::slots).flatMap(List::stream)
                .map(StorySlot::id).collect(Collectors.toSet());
        for (int at = 0; at < input.points().size(); at++) {
            final AddPoints.NewPoint point = input.points().get(at);
            if (point.title().isBlank()) {
                throw new ToolFailure("Nothing was written: point " + (at + 1) + " needs a few words as its title");
            }
            if (point.slot().isPresent() && !slots.contains(point.slot().get())) {
                throw new ToolFailure("Nothing was written: the story has no slot " + point.slot().get()
                        + "; story_read lists its slots");
            }
        }
        final List<Ranked> order = PointRanks.order(call.documents().documents(StoryApi.POINT));
        final int index = spot(order, input.after());
        final Placed placed = PointRanks.place(order, index, input.points().size());
        for (final Map.Entry<String, String> moved : placed.moved().entrySet()) {
            final String was = order.stream().filter(point -> point.id().equals(moved.getKey())).findFirst()
                    .orElseThrow().rank();
            call.edits().setText(DocumentRef.of(moved.getKey()), PointActions.RANK, was, moved.getValue());
        }
        final List<String> ids = new ArrayList<>();
        for (int at = 0; at < input.points().size(); at++) {
            final AddPoints.NewPoint point = input.points().get(at);
            final String title = point.title().strip();
            final String id = StableIds.next();
            final Sentence sentence = new Sentence(id, title, placed.ranks().get(at), point.slot(),
                    point.summary());
            try {
                call.edits().createDocumentOnce(DocumentRef.of(id), StoryApi.POINT, input.folder().orElse(null),
                        PointActions.documentName(title), PointActions.contentOf(title, sentence));
            } catch (final ActionFailure refused) {
                throw new ToolFailure("Nothing was written: point " + (at + 1) + " cannot be stored: "
                        + refused.getMessage());
            }
            ids.add(id);
        }
        final Map<String, String> ranks = new HashMap<>();
        order.forEach(point -> ranks.put(point.id(), placed.moved().getOrDefault(point.id(), point.rank())));
        for (int at = 0; at < ids.size(); at++) {
            ranks.put(ids.get(at), placed.ranks().get(at));
        }
        return ToolResult.of(new AddedPoints(ids, placed.moved().size(), ReadVersions.order(ranks.entrySet())),
                call.edits());
    }

    /**
     * Returns the spot of the order new or moved points come to.
     *
     * @param order the points in their order, without any that move
     * @param after the point they follow, {@link AddPoints#START}, or empty for the end
     * @return the spot
     * @throws ToolFailure if the point to follow is not in the order
     */
    static int spot(@NotNull final List<Ranked> order, @NotNull final Optional<String> after) throws ToolFailure {
        if (after.isEmpty()) {
            return order.size();
        }
        if (AddPoints.START.equals(after.get())) {
            return 0;
        }
        for (int at = 0; at < order.size(); at++) {
            if (order.get(at).id().equals(after.get())) {
                return at + 1;
            }
        }
        throw new ToolFailure("Nothing was written: there is no point " + after.get() + " you may see to follow; "
                + "points_read and story_read list them");
    }
}
