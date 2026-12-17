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
package de.splatgames.parison.server.identity.agent.service.signal;

import de.splatgames.parison.server.content.live.agent.AgentPresence;
import de.splatgames.parison.server.content.live.service.LiveHub;
import de.splatgames.parison.server.workspace.project.permission.AccessChanged;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Tells the live channel what a change to agent connections means for open documents: an agent that may no longer
 * work leaves their presence at once, and a project whose agents' rights changed checks again what everyone may do.
 *
 * <p>Inside a transaction the signals take effect after it commits, never for one that rolls back, so the live channel
 * never acts on a change that did not happen; outside one they are sent at once. A failing signal is logged and does
 * not undo the change: the access checks of the next call refuse a revoked agent anyway. The component is
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class LiveSignals {

    /**
     * Logs signals that failed.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(LiveSignals.class);

    /**
     * Takes agents out of presence.
     */
    @NotNull
    private final ObjectProvider<AgentPresence> presence;

    /**
     * Checks again what everyone in a project's open documents may do.
     */
    @NotNull
    private final ObjectProvider<LiveHub> hub;

    /**
     * Publishes the changes of rights of single projects.
     */
    @NotNull
    private final ApplicationEventPublisher events;

    /**
     * Creates the component.
     *
     * @param presence takes agents out of presence; absent on a server without the live channel
     * @param hub      checks again what everyone may do; absent on a server without the live channel
     * @param events   publishes the changes of rights of single projects
     */
    public LiveSignals(@NotNull final ObjectProvider<AgentPresence> presence,
                       @NotNull final ObjectProvider<LiveHub> hub,
                       @NotNull final ApplicationEventPublisher events) {
        this.presence = Objects.requireNonNull(presence, "presence");
        this.hub = Objects.requireNonNull(hub, "hub");
        this.events = Objects.requireNonNull(events, "events");
    }

    /**
     * Takes agents out of every document's presence, once the current transaction commits.
     *
     * @param connectionIds the connections that may no longer work
     */
    public void gone(@NotNull final Collection<UUID> connectionIds) {
        final List<UUID> ids = List.copyOf(connectionIds);
        if (!ids.isEmpty()) {
            this.afterCommit(() -> {
                final AgentPresence target = this.presence.getIfAvailable();
                if (target != null) {
                    ids.forEach(target::gone);
                }
            });
        }
    }

    /**
     * Makes projects check again what everyone in their open documents may do, once the current transaction commits.
     *
     * <p>Publishes {@link AccessChanged} for each project, the event every change of rights publishes; the live
     * channel listens to it after the commit.
     *
     * @param projectIds the projects
     */
    public void accessChanged(@NotNull final Collection<UUID> projectIds) {
        new LinkedHashSet<>(projectIds).forEach(id -> this.events.publishEvent(new AccessChanged(id)));
    }

    /**
     * Makes every project check again what everyone in its open documents may do, once the current transaction
     * commits.
     */
    public void accessChangedEverywhere() {
        this.afterCommit(() -> {
            final LiveHub target = this.hub.getIfAvailable();
            if (target != null) {
                target.accessChanged();
            }
        });
    }

    /**
     * Runs work after the current transaction commits, or at once outside one.
     *
     * @param work the work
     */
    private void afterCommit(@NotNull final Runnable work) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new AfterCommit(work));
        } else {
            run(work);
        }
    }

    /**
     * Runs a signal and logs a failure.
     *
     * @param work the signal
     */
    private static void run(@NotNull final Runnable work) {
        try {
            work.run();
        } catch (final RuntimeException exception) {
            LOG.warn("A live signal about agent connections failed: {}", exception.toString());
        }
    }

    /**
     * Runs a signal once a transaction commits.
     *
     * @param work the signal
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record AfterCommit(@NotNull Runnable work) implements TransactionSynchronization {

        /**
         * Runs the signal.
         */
        @Override
        public void afterCommit() {
            run(this.work);
        }
    }
}
