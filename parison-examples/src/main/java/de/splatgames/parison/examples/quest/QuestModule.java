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

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.document.DocumentType;
import org.jetbrains.annotations.NotNull;

// @start region="defineModule"
/**
 * An example module with one document type, a quest log.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class QuestModule implements ParisonModule {

    /**
     * The module id.
     */
    public static final ModuleId ID = ModuleId.of("acme.quests");
    /**
     * The document type of the quest log.
     */
    public static final DocumentType<QuestLog> LOG = DocumentType.of(ID, "log", QuestLog.class);

    /**
     * Creates the module; Parison calls it when it loads the module.
     */
    public QuestModule() {
    }

    /**
     * Declares the module.
     *
     * @param module the specification to declare into
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID)
                .version("1.0.0")
                .requiresHost("^0.1")
                .displayName("Quests")
                .icon("scroll-text");
        module.document(LOG)
                .data(QuestLogData.CURRENT, new QuestLogData())
                .initial(QuestLog::empty);
    }
}
// @end
