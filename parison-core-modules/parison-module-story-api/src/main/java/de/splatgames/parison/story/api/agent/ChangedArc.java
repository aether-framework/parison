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
package de.splatgames.parison.story.api.agent;

import de.splatgames.parison.module.api.tool.ToolField;
import org.jetbrains.annotations.NotNull;

/**
 * What {@link StoryAgents#ARC_CHANGE} did.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param arc     the id of the arc
 * @param begun   whether the arc was begun by this call
 * @param changed how many fields changed
 * @param version the version of the arc once the change is stored
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ChangedArc(
        @ToolField("The id of the character's arc") @NotNull String arc,
        @ToolField("Whether the character had no arc and this call began it") boolean begun,
        @ToolField("How many fields changed") int changed,
        @ToolField("The version of the arc once the change is stored, for the next change;"
                + " if the answer says the change was kept as a suggestion, it is still the version you read")
        @NotNull String version) {
}
