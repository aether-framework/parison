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
 * The stored change history and recent documents and their repositories.
 *
 * <p>The change history is append-only: a change is added and, within a short window, continued by the same user, never
 * rewritten otherwise. The recent documents keep one row per user and  document.
 * The project visits keep one row per user and project.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.workspace.activity.persistence.DocumentChangeEntity
 * @see de.splatgames.parison.server.workspace.activity.persistence.RecentDocumentEntity
 * @see de.splatgames.parison.server.workspace.activity.persistence.ProjectVisitEntity
 */
package de.splatgames.parison.server.workspace.activity.persistence;
