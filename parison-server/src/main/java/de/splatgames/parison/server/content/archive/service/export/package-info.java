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
 * Exports: which formats each document type goes out in, where every file and document lies in the archive, the export
 * settings of a project, and the log of past exports.
 *
 * <p>{@link de.splatgames.parison.server.content.archive.service.export.ExportFormats} decides the formats an export
 * writes, from the formats a type offers, the ones other modules contribute and a project's saved choice, and refuses
 * formats that would write over each other.
 * {@link de.splatgames.parison.server.content.archive.service.export.ExportPlaces} answers the formats' questions about
 * the files, documents and revisions of the export and holds the byte budget they share.
 * {@link de.splatgames.parison.server.content.archive.service.export.ExportProfiles} reads and saves a project's choice
 * of formats, and {@link de.splatgames.parison.server.content.archive.service.export.ExportLog} records every export
 * and lists those a user may see. The export itself is run by
 * {@link de.splatgames.parison.server.content.archive.service.ArchiveService}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.content.archive.service.export.ExportFormats
 * @see de.splatgames.parison.server.content.archive.service.export.ExportPlaces
 */
package de.splatgames.parison.server.content.archive.service.export;
