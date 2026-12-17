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

import de.splatgames.parison.server.common.change.DocumentsChanged;
import de.splatgames.parison.server.common.concurrent.GracefulStop;
import de.splatgames.parison.server.content.live.service.LiveHub;
import de.splatgames.parison.server.content.suggestion.service.SuggestionService;
import de.splatgames.parison.server.content.suggestion.service.SuggestionsChanged;
import java.time.Duration;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Marks suggestions stale soon after the document they are based on changed, so everyone looking sees it at once.
 *
 * <p>It follows every change of a document that has open suggestions: saves, restores, the trash and its undo (the
 * {@link DocumentsChanged} event, after commit), and every operation the live channel applies. A change only marks the
 * document due; a short moment later, on a thread of its own, {@link SuggestionService#refresh(UUID)} checks the open
 * suggestions against the document and marks those whose base no longer holds, which tells the live channel. Many
 * changes in that moment, a stroke of painting, cost one check. The documents with open suggestions are known from a
 * proposal on, and read from the database at start.
 *
 * <p>The marking is for showing only: accepting checks the base again under the document's lock, so a suggestion this
 * watch has not marked yet can still never be applied stale. The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class StaleWatch implements DisposableBean {

    /**
     * How long a change waits before its document is checked, so a burst of changes is checked once.
     */
    public static final Duration DELAY = Duration.ofMillis(150);

    /**
     * Logs failed checks.
     */
    private static final Logger LOG = LoggerFactory.getLogger(StaleWatch.class);

    /**
     * Checks and marks suggestions.
     */
    @NotNull
    private final SuggestionService suggestions;

    /**
     * The live channel, if it runs.
     */
    @NotNull
    private final ObjectProvider<LiveHub> hub;

    /**
     * The documents that have open suggestions, as far as this watch knows.
     */
    @NotNull
    private final Set<UUID> watched = ConcurrentHashMap.newKeySet();

    /**
     * The documents whose check is scheduled.
     */
    @NotNull
    private final Set<UUID> due = ConcurrentHashMap.newKeySet();

    /**
     * Runs the checks.
     */
    @NotNull
    private final ScheduledThreadPoolExecutor checks = new ScheduledThreadPoolExecutor(1, Thread.ofPlatform()
            .name("suggestion-stale-watch").daemon().factory());

    /**
     * Removes the listener from the live channel; a no-op until it is registered.
     */
    @NotNull
    private volatile Runnable unlisten = () -> {
    };

    /**
     * Creates the watch.
     *
     * @param suggestions checks and marks suggestions
     * @param hub         the live channel, if it runs
     * @throws NullPointerException if an argument is {@code null}
     */
    public StaleWatch(@NotNull final SuggestionService suggestions, @NotNull final ObjectProvider<LiveHub> hub) {
        this.suggestions = Objects.requireNonNull(suggestions, "suggestions");
        this.hub = Objects.requireNonNull(hub, "hub");
    }

    /**
     * Gives back the suggestions an accept left claimed when the server stopped, learns the documents with open
     * suggestions and starts following the live channel, once the server is ready.
     *
     * @param ready the event
     */
    @EventListener
    public void start(@NotNull final ApplicationReadyEvent ready) {
        this.suggestions.releaseInterrupted();
        this.watched.addAll(this.suggestions.documentsWithOpen());
        final LiveHub live = this.hub.getIfAvailable();
        if (live != null) {
            this.unlisten = live.onApplied((project, document) -> this.changed(document));
        }
    }

    /**
     * Follows changes of documents outside the live channel, after commit.
     *
     * @param changed the change
     */
    @TransactionalEventListener(fallbackExecution = true)
    public void documentsChanged(@NotNull final DocumentsChanged changed) {
        changed.documents().forEach(this::changed);
    }

    /**
     * Learns that a document has suggestions, after commit.
     *
     * @param changed the change of its suggestions
     */
    @TransactionalEventListener(fallbackExecution = true)
    public void suggestionsChanged(@NotNull final SuggestionsChanged changed) {
        if (changed.documentId() != null) {
            this.watched.add(changed.documentId());
        }
    }

    /**
     * Marks a document due for a check if it has open suggestions.
     *
     * @param documentId the document
     */
    public void changed(@NotNull final UUID documentId) {
        if (this.watched.contains(documentId) && this.due.add(documentId)) {
            try {
                final Future<?> scheduled = this.checks.schedule(() -> this.check(documentId), DELAY.toMillis(),
                        TimeUnit.MILLISECONDS);
                // The check logs its own failures; nobody waits for it.
                Objects.requireNonNull(scheduled, "scheduled");
            } catch (final java.util.concurrent.RejectedExecutionException stopped) {
                this.due.remove(documentId);
            }
        }
    }

    /**
     * Checks a document's open suggestions.
     *
     * @param documentId the document
     */
    private void check(@NotNull final UUID documentId) {
        this.due.remove(documentId);
        try {
            this.suggestions.refresh(documentId);
            if (!this.suggestions.hasOpen(documentId)) {
                this.watched.remove(documentId);
            }
        } catch (final RuntimeException failure) {
            LOG.warn("The suggestions of document {} could not be checked", documentId, failure);
        }
    }

    /**
     * Stops following the live channel and the checks.
     */
    @Override
    public void destroy() {
        this.unlisten.run();
        GracefulStop.stop(this.checks, "check of stale suggestions");
    }
}
