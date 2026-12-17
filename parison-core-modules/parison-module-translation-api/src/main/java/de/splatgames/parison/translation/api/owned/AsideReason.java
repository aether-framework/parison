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
package de.splatgames.parison.translation.api.owned;

/**
 * Why a row of a translation table that a module's document owns is set aside.
 *
 * <p>A row is in use exactly while it has no reason. A row with at least one reaches no game, no translator's list, no
 * count, no check and no agent's search, and it keeps its key, its text and its translations, so it can come back. Each
 * reason is set and taken away by its own cause only: a line deleted from a scene stays deleted when the scene goes
 * into the trash and comes back, and a scene in the trash stays there when its line is written.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TextOwner
 */
public enum AsideReason {

    /**
     * The stored document has no such text any more, for example because the line was deleted, or not yet, because the
     * text arrived before the line did. The row is in use again as soon as the document has the text: when the deletion
     * is undone, or when the line arrives.
     */
    SLOT_GONE,

    /**
     * The document is in the trash. The reason goes when the document is restored.
     */
    OWNER_TRASHED,

    /**
     * The document is gone for good. The reason never goes; a person keeps the row as a string of the table or deletes
     * it.
     */
    OWNER_REMOVED
}
