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
 * The stored export log and its repository.
 *
 * <p>One row per export: which project, who exported it and whether with an API token, when, and with which formats.
 * {@link de.splatgames.parison.server.content.archive.persistence.KnownIds} tells an import which of an archive's ids
 * the server already knows.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.content.archive.persistence.ProjectExportEntity
 */
package de.splatgames.parison.server.content.archive.persistence;
