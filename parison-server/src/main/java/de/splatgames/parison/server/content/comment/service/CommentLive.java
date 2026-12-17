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

package de.splatgames.parison.server.content.comment.service;

import de.splatgames.parison.server.content.live.service.LiveHub;
import de.splatgames.parison.server.content.live.service.access.LivePerson;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Tells the people who have a document open that its comments changed, once the change committed.
 *
 * <p>The message names the thread and what happened, never what a comment says; each browser reads the thread again
 * through the REST API, with its own access checked. A change that rolled back is never announced.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LiveHub#comments
 */
@Component
public class CommentLive {

    /**
     * The live channel.
     */
    @NotNull
    private final LiveHub hub;

    /**
     * Creates the listener.
     *
     * @param hub the live channel
     * @throws NullPointerException if {@code hub} is {@code null}
     */
    public CommentLive(@NotNull final LiveHub hub) {
        this.hub = Objects.requireNonNull(hub, "hub");
    }

    /**
     * Announces a change of comments after it committed; outside a transaction at once.
     *
     * @param changed the change
     */
    @TransactionalEventListener(fallbackExecution = true)
    public void changed(@NotNull final CommentsChanged changed) {
        this.hub.comments(changed.documentId(), changed.threadId(), changed.change(),
                new LivePerson(changed.userId(), changed.username(), changed.displayName()));
    }
}
