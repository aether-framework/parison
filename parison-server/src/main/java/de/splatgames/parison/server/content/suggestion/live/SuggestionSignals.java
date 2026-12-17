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

package de.splatgames.parison.server.content.suggestion.live;

import de.splatgames.parison.server.content.live.service.LiveHub;
import de.splatgames.parison.server.content.suggestion.service.SuggestionsChanged;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Tells the people who look at a document or its project that its suggestions changed, once the change committed.
 *
 * <p>The message carries no suggestion; every receiver reads them again with its own access. A change that rolls back
 * tells nobody. Without the live channel nothing is sent. The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class SuggestionSignals {

    /**
     * The live channel, if it runs.
     */
    @NotNull
    private final ObjectProvider<LiveHub> hub;

    /**
     * Creates the signals.
     *
     * @param hub the live channel, if it runs
     * @throws NullPointerException if {@code hub} is {@code null}
     */
    public SuggestionSignals(@NotNull final ObjectProvider<LiveHub> hub) {
        this.hub = Objects.requireNonNull(hub, "hub");
    }

    /**
     * Sends the change to the document's subscribers and the project's watchers, after commit; outside a transaction
     * at once.
     *
     * @param changed the change
     */
    @TransactionalEventListener(fallbackExecution = true)
    public void changed(@NotNull final SuggestionsChanged changed) {
        final LiveHub live = this.hub.getIfAvailable();
        if (live != null) {
            live.suggestions(changed.projectId(), changed.documentId());
        }
    }
}
