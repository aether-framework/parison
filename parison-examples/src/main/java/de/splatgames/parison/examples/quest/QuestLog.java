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

package de.splatgames.parison.examples.quest;

import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * The content of the example quest log: the quests of a game, each with a title and whether it is finished.
 *
 * @param quests the quests in the order they are listed
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record QuestLog(@NotNull List<Quest> quests) {

    /**
     * Returns a quest log without quests.
     *
     * @return the content of a new quest log
     */
    @NotNull
    public static QuestLog empty() {
        return new QuestLog(List.of());
    }

    /**
     * One quest of the log.
     *
     * @param title    the title people know the quest by
     * @param finished whether the quest is finished
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Quest(@NotNull String title, boolean finished) {
    }
}
