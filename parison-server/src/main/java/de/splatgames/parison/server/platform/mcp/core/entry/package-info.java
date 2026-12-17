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
 * The core tools that work on the explorer's tree as a person does there: {@code folders_read} lists the folders,
 * {@code documents_move}, {@code document_rename} and {@code documents_trash} move, rename and trash documents and
 * files, {@code documents_restore} brings them back, and {@code folder_create}, {@code folder_rename},
 * {@code folder_move}, {@code folders_trash} and {@code folders_restore} do the same for folders. They run the
 * explorer's own services with the agent as the actor; only document changes can wait for review as suggestions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.platform.mcp.core.entry;
