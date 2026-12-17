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
import de.splatgames.parison.dialog.agent.DialogAgents.RemovePart;
import de.splatgames.parison.dialog.agent.DialogAgents.RemoveParts;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolResult;
import org.jetbrains.annotations.NotNull;

/**
 * Removes nodes with everything inside them, or lets what a node holds take its place, and removes answers with the
 * nodes inside them.
 *
 * <p>A removal that would leave a jump leading nowhere is refused, so the agent removes the jump too or points it
 * elsewhere first.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NodesRemoveTool implements ToolProvider<RemoveParts, ChangedDialog> {

    /**
     * Makes the tool.
     */
    NodesRemoveTool() {
        // Nothing to set up.
    }

    /**
     * Removes the parts, all or none, and returns every node that went with them.
     *
     * @param call the call
     * @return the new version and what was removed
     * @throws ToolFailure if a removal is refused; nothing is written then
     */
    @NotNull
    @Override
    public ToolResult<ChangedDialog> call(@NotNull final ToolCall<RemoveParts> call) throws ToolFailure {
        final RemoveParts input = call.input();
        DialogChange.bounded(input.parts().size());
        return DialogChange.apply(call, input.dialog(), input.version(), work -> {
            for (final RemovePart part : input.parts()) {
                if (part.choice().isPresent()) {
                    if (part.keepInner().isPresent()) {
                        throw new ToolFailure("Nothing was written: keepInner is for a node; the nodes inside an "
                                + "answer go with it");
                    }
                    work.nodes = NodeEdits.removeAnswer(work.nodes, part.choice().get(), part.id());
                    work.checked.add(part.choice().get());
                } else if (part.keepInner().orElse(false)) {
                    work.nodes = NodeEdits.dissolve(work.nodes, part.id());
                } else {
                    work.nodes = NodeEdits.remove(work.nodes, part.id());
                }
            }
        });
    }
}
