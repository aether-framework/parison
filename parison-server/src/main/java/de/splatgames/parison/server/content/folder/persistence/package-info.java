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
 * The stored folder tree: folders, the access rules on them, and the copies a folder deletion keeps for its undo.
 *
 * <p>A folder row names its parent; the top of a project is not a row. Rows change only through
 * {@link de.splatgames.parison.server.content.folder.service.FolderService}, which holds the project's lock while it
 * does.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.content.folder.persistence.FolderEntity
 * @see de.splatgames.parison.server.content.folder.persistence.FolderRuleEntity
 * @see de.splatgames.parison.server.content.folder.persistence.FolderTrash
 */
package de.splatgames.parison.server.content.folder.persistence;
