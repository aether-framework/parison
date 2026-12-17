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

/**
 * The tools Parison itself offers every agent, for every module: reading projects, documents, their parts and
 * history, searching, the agent's own calls and suggestions, and the generic change of values checked against a
 * type's data model.
 *
 * <p>Every tool is a {@link de.splatgames.parison.server.platform.mcp.tool.core.CoreTool} bean. Reading and writing
 * are separate tools, so a client can let the reading ones run on their own; their names follow
 * {@code <concept>_<intent>}, except {@code search} and {@code fetch}, whose names ChatGPT expects. Every read is the
 * agent's own, narrowed by its effective access, and every write goes through the same router as a module tool's.
 * {@link de.splatgames.parison.server.platform.mcp.core.CoreContext} holds what they share,
 * {@link de.splatgames.parison.server.platform.mcp.core.Schemas} writes their argument schemas, and
 * {@link de.splatgames.parison.server.platform.mcp.core.CoreActions} runs the module actions a core tool writes
 * through, so its result equals what the module's editor makes.
 *
 * <ul>
 *   <li>{@code project}: {@code projects_read};</li>
 *   <li>{@code document}: {@code documents_read}, {@code document_read}, {@code document_parts_read};</li>
 *   <li>{@code search}: {@code search}, {@code fetch};</li>
 *   <li>{@code history}: {@code document_history_read}, {@code agent_calls_read}, {@code agent_work_undo};</li>
 *   <li>{@code comment}: {@code comments_read}, {@code comment_add}, {@code comment_resolve},
 *       {@code comment_delete};</li>
 *   <li>{@code suggestion}: {@code suggestions_read}, {@code suggestions_withdraw};</li>
 *   <li>{@code change}: {@code document_values_change} and its data-model check;</li>
 *   <li>{@code create}: {@code document_create}, {@code document_template_read};</li>
 *   <li>{@code text}: {@code document_texts_change};</li>
 *   <li>{@code entry}: {@code folders_read}, {@code documents_move}, {@code document_rename},
 *       {@code documents_trash}, {@code documents_restore}, {@code folder_create}, {@code folder_rename},
 *       {@code folder_move}, {@code folders_trash}, {@code folders_restore}.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.platform.mcp.core;
