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


package de.splatgames.parison.dialog.agent;

import de.splatgames.parison.dialog.agent.DialogAgents.ChangedDialog;
import de.splatgames.parison.dialog.agent.DialogAgents.MovePart;
import de.splatgames.parison.dialog.agent.DialogAgents.MoveParts;
import de.splatgames.parison.dialog.agent.Places.Spot;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolResult;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Moves nodes, each with everything inside it, to another place or position, and answers within their choice.
 *
 * <p>The rules are the editor's: a node cannot move into itself or anything it holds, nor into a way that is gone, nor
 * so deep that what it holds would lie deeper than a dialog allows. A move changes where things stand, never what they
 * say.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NodesMoveTool implements ToolProvider<MoveParts, ChangedDialog> {

    /**
     * Makes the tool.
     */
    NodesMoveTool() {
        // Nothing to set up.
    }

    /**
     * Moves the parts in the given order, all or none, each with what is in it.
     *
     * @param call the call
     * @return the new version
     * @throws ToolFailure if a move is refused; nothing is written then
     */
    @NotNull
    @Override
    public ToolResult<ChangedDialog> call(@NotNull final ToolCall<MoveParts> call) throws ToolFailure {
        final MoveParts input = call.input();
        DialogChange.bounded(input.moves().size());
        return DialogChange.apply(call, input.dialog(), input.version(), work -> {
            for (final MovePart move : input.moves()) {
                final boolean first = move.first().orElse(false);
                if (first && move.after().isPresent()) {
                    throw new ToolFailure("Nothing was written: give either after or first, not both");
                }
                if (move.choice().isPresent()) {
                    if (move.in().isPresent()) {
                        throw new ToolFailure("Nothing was written: an answer stays in its choice; give after or "
                                + "first only");
                    }
                    final String after = move.after().orElse(null);
                    work.nodes = NodeEdits.moveAnswer(work.nodes, move.choice().get(), move.id(),
                            first || after != null ? Optional.ofNullable(after)
                                    : lastAnswer(work, move.choice().get(), move.id()));
                } else {
                    work.nodes = NodeEdits.move(work.nodes, move.id(),
                            new Spot(move.in().map(NodesAddTool::placeOf), move.after(), first), work.kinds);
                }
            }
        });
    }

    /**
     * Returns the answer a moved answer follows when it goes to the end of its choice.
     *
     * @param work   the change
     * @param choice the id of the choice
     * @param id     the id of the moved answer
     * @return the last other answer; empty if there is none, which puts it first
     */
    @NotNull
    private static Optional<String> lastAnswer(@NotNull final DialogChange.Work work,
                                                         @NotNull final String choice, @NotNull final String id) {
        final var node = Places.nodeOf(work.nodes, choice);
        if (node == null) {
            return Optional.empty();
        }
        String last = null;
        for (final var answer : node.path("choice").path("answers")) {
            final String each = answer.path("id").stringValue(null);
            if (each != null && !each.equals(id)) {
                last = each;
            }
        }
        return Optional.ofNullable(last);
    }
}
