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
 * Writes and reads project archives and keeps the export log.
 *
 * <p>{@link de.splatgames.parison.server.content.archive.service.ArchiveService} builds an archive from a project and
 * creates a project from an archive, with {@link de.splatgames.parison.server.content.archive.service.ArchiveManifest}
 * as the archive's own description; {@link de.splatgames.parison.server.content.archive.service.export.ExportLog}
 * records and lists exports. The archive mirrors the project's folder tree: {@code ArchiveLayout} decides where folders
 * and format files go, {@link de.splatgames.parison.server.content.archive.service.ArchiveTree} carries folder access
 * out and plans and creates an import's folders, and {@code ArchiveManifestData} upgrades older manifests through
 * Aether Datafixers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.content.archive.service.ArchiveService
 * @see de.splatgames.parison.server.content.archive.service.export.ExportLog
 */
package de.splatgames.parison.server.content.archive.service;
