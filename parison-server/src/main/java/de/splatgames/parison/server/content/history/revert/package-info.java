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
 * Undoing everything an agent did: across a project in one step, with a preview of what is undone and what is left
 * because others built on it.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>Only the agent's untouched work is undone: a value goes back where it still holds what the agent wrote; created
 *       things are removed only when untouched since. Open suggestions are not touched: rejecting them is a separate
 *       decision, and one whose base the undo changes turns stale through the suggestions' own tracking.</li>
 *   <li>Everything anyone changed since, the person behind the agent included, is left alone and listed with who
 *       changed it.</li>
 *   <li>The undo is one change, attributed to the person who runs it, and is itself undoable; running it twice changes
 *       nothing the second time.</li>
 *   <li>Documents the agent created, deleted, renamed or moved are taken back as a whole: a created one goes to the
 *       trash, a deleted one comes back, a name or a folder goes back, each only while nobody built on it.</li>
 *   <li>One document never stops the rest: a document whose undone content its module refuses, or whose save is
 *       refused, is left alone as a whole with the reason, and everything else is still undone.</li>
 *   <li>A preview carries a token; running with a token that no longer matches the current state returns a fresh
 *       preview instead of running.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.content.history.revert;
