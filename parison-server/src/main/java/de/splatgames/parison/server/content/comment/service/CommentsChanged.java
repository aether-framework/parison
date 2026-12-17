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

import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * Published when a thread of comments changed, so the people who have the document open hear of it once the change
 * committed.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param documentId  the document
 * @param threadId    the thread
 * @param change      what happened: {@code created}, {@code replied}, {@code edited}, {@code deleted},
 *                    {@code resolved}, {@code reopened} or {@code imported}
 * @param userId      who did it
 * @param username    their login name
 * @param displayName their display name
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CommentLive
 */
public record CommentsChanged(@NotNull UUID documentId,
                              @NotNull UUID threadId,
                              @NotNull String change,
                              @NotNull UUID userId,
                              @NotNull String username,
                              @NotNull String displayName) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CommentsChanged {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(threadId, "threadId");
        Objects.requireNonNull(change, "change");
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(displayName, "displayName");
    }
}
