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

package de.splatgames.parison.server.content.live.parts;

import de.splatgames.parison.server.common.change.DocumentsChanged;
import de.splatgames.parison.server.content.live.service.LiveHub;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Tells the people who have a document open that it changed outside the live channel, once the change committed.
 *
 * <p>A save of parts over REST, a whole save, a restore from the history, a deletion or the trash and its undo all
 * change what live views show without an operation. Every subscriber of such a document hears {@code resync}, with
 * the keys that changed when they are known, and reads those parts again; so a live view never shows, and its undo
 * never writes over, a change it did not see. The cell writers and the object index of the document are dropped, since
 * cells and objects may now be someone else's.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class PartsChangeListener {

    /**
     * The live channel.
     */
    @NotNull
    private final LiveHub hub;

    /**
     * Who wrote which cells.
     */
    @NotNull
    private final CellWriters writers;

    /**
     * The index of objects.
     */
    @NotNull
    private final ObjectPlaces places;

    /**
     * Creates the listener.
     *
     * @param hub     the live channel
     * @param writers who wrote which cells
     * @param places  the index of objects
     * @throws NullPointerException if an argument is {@code null}
     */
    public PartsChangeListener(@NotNull final LiveHub hub,
                               @NotNull final CellWriters writers,
                               @NotNull final ObjectPlaces places) {
        this.hub = Objects.requireNonNull(hub, "hub");
        this.writers = Objects.requireNonNull(writers, "writers");
        this.places = Objects.requireNonNull(places, "places");
    }

    /**
     * Reacts to documents changed outside the live channel, after the change committed; outside a transaction at once.
     *
     * @param changed the change
     */
    @TransactionalEventListener(fallbackExecution = true)
    public void changed(@NotNull final DocumentsChanged changed) {
        for (final UUID documentId : changed.documents()) {
            this.writers.forget(documentId);
            this.places.forget(documentId);
            this.hub.stale(documentId, changed.keys());
        }
    }
}
