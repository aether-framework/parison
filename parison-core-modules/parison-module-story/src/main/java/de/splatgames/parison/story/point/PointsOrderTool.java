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

import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.story.agent.ReadVersions;
import de.splatgames.parison.story.api.StoryApi;
import de.splatgames.parison.story.api.agent.OrderPoints;
import de.splatgames.parison.story.api.agent.OrderedPoints;
import de.splatgames.parison.story.point.PointRanks.Placed;
import de.splatgames.parison.story.point.PointRanks.Ranked;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * Moves story points, together and in the order given, to one spot of the order, {@code core.story.points_move}, as
 * a drag on the board moves them: each moved point takes a rank between its new neighbors, and only the points that
 * must make room take another rank. The move happens only while the order is still the version the agent read, so a
 * point a person moved or added meanwhile keeps its place.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PointsOrderTool implements ToolProvider<OrderPoints, OrderedPoints> {

    /**
     * Creates the tool.
     */
    PointsOrderTool() {
        // Nothing to set up.
    }

    /**
     * Moves the points.
     *
     * @param call the call
     * @return the new order
     * @throws ToolFailure if no point is given, the order changed since the version given, a point is given twice,
     *                     one is not a point the caller may see, or the point to follow is one of those moved or not
     *                     there; nothing is written then
     */
    @NotNull
    @Override
    public ToolResult<OrderedPoints> call(@NotNull final ToolCall<OrderPoints> call) throws ToolFailure {
        final OrderPoints input = call.input();
        if (input.points().isEmpty() || input.points().size() > PointActions.MAX_CREATED) {
            throw new ToolFailure("Nothing was written: give 1 to " + PointActions.MAX_CREATED + " points to move");
        }
        final List<Ranked> order = PointRanks.order(call.documents().documents(StoryApi.POINT));
        final Map<String, String> ranks = new HashMap<>();
        order.forEach(point -> ranks.put(point.id(), point.rank()));
        final String version = ReadVersions.order(ranks.entrySet());
        if (!version.equals(input.version())) {
            throw new ToolFailure("Nothing was written: the story order changed since you read it (you read version "
                    + input.version() + ", it is " + version + " now); read it again with story_read and move the"
                    + " points on the order as it is now");
        }
        final Set<String> moving = new HashSet<>();
        for (final String id : input.points()) {
            if (!ranks.containsKey(id)) {
                throw new ToolFailure("Nothing was written: there is no point " + id + " you may see");
            }
            if (!moving.add(id)) {
                throw new ToolFailure("Nothing was written: the point " + id + " is given twice");
            }
        }
        if (input.after().filter(moving::contains).isPresent()) {
            throw new ToolFailure("Nothing was written: the points cannot follow " + input.after().get()
                    + ", which is one of the points moved");
        }
        final List<Ranked> rest = order.stream().filter(point -> !moving.contains(point.id())).toList();
        final int index = PointsAddTool.spot(rest, input.after());
        final Placed placed = PointRanks.place(rest, index, input.points().size());
        final Map<String, String> next = new HashMap<>(placed.moved());
        for (int at = 0; at < input.points().size(); at++) {
            next.put(input.points().get(at), placed.ranks().get(at));
        }
        int moved = 0;
        for (final Map.Entry<String, String> change : next.entrySet()) {
            final String was = ranks.get(change.getKey());
            if (!was.equals(change.getValue())) {
                call.edits().setText(DocumentRef.of(change.getKey()), PointActions.RANK, was, change.getValue());
                moved++;
            }
        }
        final List<Ranked> after = new ArrayList<>();
        ranks.forEach((id, rank) -> after.add(new Ranked(id, next.getOrDefault(id, rank))));
        after.sort(PointRanks.ORDER);
        return ToolResult.of(new OrderedPoints(after.stream().map(Ranked::id).toList(), moved,
                ReadVersions.order(after.stream().map(point -> Map.entry(point.id(), point.rank())).toList())),
                call.edits());
    }
}
