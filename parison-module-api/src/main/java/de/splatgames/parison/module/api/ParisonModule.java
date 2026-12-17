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

package de.splatgames.parison.module.api;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * The entry point of a Parison module: one class per module that declares everything the module contributes.
 *
 * <p>The declaration is code, not a configuration file. The module's build reads it to generate the module manifest,
 * and the server reads it when it loads the module, so every id exists in exactly one place.
 *
 * <h2>Usage</h2>
 * {@snippet lang=java id=defineModule :
 * public final class QuestModule implements ParisonModule {
 *
 *     public static final ModuleId ID = ModuleId.of("acme.quests");
 *     public static final DocumentType<QuestLog> LOG = DocumentType.of(ID, "log", QuestLog.class);
 *
 *     public QuestModule() {
 *     }
 *
 *     @Override
 *     public void define(@NotNull final ModuleSpec module) {
 *         module.id(ID)
 *                 .version("1.0.0")
 *                 .requiresHost("^0.1")
 *                 .displayName("Quests")
 *                 .icon("scroll-text");
 *         module.document(LOG)
 *                 .data(QuestLogData.CURRENT, new QuestLogData())
 *                 .initial(QuestLog::empty);
 *     }
 * }
 * }
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>{@link #define(ModuleSpec)} only declares: it calls the given specification and returns. It must not start
 *       threads, open files or connections, or keep the specification, because it also runs at build time without a
 *       server.</li>
 *   <li>It must declare the same things on every call; Parison may call it more than once.</li>
 *   <li>The class needs a public no-argument constructor.</li>
 * </ul>
 * {@link ModuleDefinition#of(ParisonModule)} runs the declaration and checks it; a module's tests should call it, so a
 * mistake shows up there and not first on a server.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleSpec
 * @see ModuleDefinition
 */
@ApiStatus.OverrideOnly
public interface ParisonModule {

    /**
     * Declares the module: its identity, its dependencies and its document types.
     *
     * @param module the specification to declare into, valid only during this call
     */
    void define(@NotNull final ModuleSpec module);
}
