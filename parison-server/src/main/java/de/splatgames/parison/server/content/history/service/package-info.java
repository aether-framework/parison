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
 * The content history of documents: what a save changed, merged per person and property, and who changed what.
 *
 * <p>{@link de.splatgames.parison.server.content.history.service.ContentDiff} finds the changed leaf properties of a
 * save, named by {@link de.splatgames.parison.server.content.history.service.ContentPaths};
 * {@link de.splatgames.parison.server.content.history.service.ContentJournal} writes them in the save's transaction;
 * {@link de.splatgames.parison.server.content.history.service.HistoryService} reads them; and
 * {@link de.splatgames.parison.server.content.history.service.HistoryPruner} removes what is older or more than
 * {@link de.splatgames.parison.server.content.history.service.HistoryProperties} allows.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.content.history.service.ContentJournal
 * @see de.splatgames.parison.server.content.history.service.HistoryService
 */
package de.splatgames.parison.server.content.history.service;
