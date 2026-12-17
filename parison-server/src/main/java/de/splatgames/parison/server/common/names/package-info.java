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
 * The rules for the names of folders and documents, and for the paths they become when a project is exported.
 *
 * <p>Folders and documents form one tree per project, and an export writes that tree as directories and files that
 * must work on Windows, macOS and Linux and in git. {@link de.splatgames.parison.server.common.names.EntryNames}
 * decides which names a person may type and when two names count as the same;
 * {@link de.splatgames.parison.server.common.names.ExportPaths} turns names into path segments and checks the depth
 * and length limits. Every place that shows, checks or writes an exported path uses these two classes, so the check
 * at the moment of a change and the archive written later always agree.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.common.names.EntryNames
 * @see de.splatgames.parison.server.common.names.ExportPaths
 */
package de.splatgames.parison.server.common.names;
