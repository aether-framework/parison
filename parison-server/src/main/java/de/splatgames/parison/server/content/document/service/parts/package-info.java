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
 * Documents stored in parts: reading and saving them part by part, their bounds, live edits of their parts, and the
 * search of their objects by name.
 *
 * <p>{@link de.splatgames.parison.server.content.document.service.parts.PartedStorage} writes, reads, migrates and
 * assembles the parts and records their states and history;
 * {@link de.splatgames.parison.server.content.document.service.parts.PartedDocument} holds the requests, results and
 * per-call bounds of reading and saving, and
 * {@link de.splatgames.parison.server.content.document.service.parts.PartsProperties} the configured bound of a whole
 * document. A {@link de.splatgames.parison.server.content.document.service.parts.LivePartsEdit} is one live edit
 * computed under the document's lock.
 * {@link de.splatgames.parison.server.content.document.service.parts.ObjectNameIndex} keeps the name index of the
 * objects in step and searches it by the rules of
 * {@link de.splatgames.parison.server.content.document.service.parts.ObjectSearch}, within the
 * {@link de.splatgames.parison.server.content.document.service.parts.SearchBudget} of each person. The document rules
 * themselves stay with {@link de.splatgames.parison.server.content.document.service.DocumentService}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.content.document.service.parts.PartedStorage
 * @see de.splatgames.parison.server.content.document.service.parts.PartedDocument
 */
package de.splatgames.parison.server.content.document.service.parts;
