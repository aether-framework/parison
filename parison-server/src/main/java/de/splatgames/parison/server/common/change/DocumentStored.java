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

package de.splatgames.parison.server.common.change;

import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Tells that the content of a document was stored: created, saved, imported or changed by the server itself.
 *
 * <p>The event is published only once the transaction that stored the content committed, so a listener reads what was
 * stored and never reacts to a change that was rolled back; without a transaction it is published at once. Each store
 * publishes one event, whether the document is kept whole or in parts. A change of the name, place or other
 * attributes only, and a deletion, publish none.
 *
 * <p>A listener runs on the thread that committed, outside the transaction; work that takes time or writes belongs
 * in a transaction or a task of its own.
 *
 * @param projectId  the project of the document
 * @param documentId the document
 * @param moduleId   the id of the module whose type the document has
 * @param typeName   the name of the document type within the module
 * @param version    the version of the document as stored
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record DocumentStored(@NotNull UUID projectId,
                             @NotNull UUID documentId,
                             @NotNull String moduleId,
                             @NotNull String typeName,
                             long version) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DocumentStored {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(moduleId, "moduleId");
        Objects.requireNonNull(typeName, "typeName");
    }

    /**
     * Publishes this event once the current transaction committed, or at once if no transaction is active.
     *
     * <p>A transaction that rolls back publishes nothing.
     *
     * @param events the publisher
     * @throws NullPointerException if {@code events} is {@code null}
     */
    public void publishAfterCommit(@NotNull final ApplicationEventPublisher events) {
        Objects.requireNonNull(events, "events");
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new AfterCommit(events, this));
        } else {
            events.publishEvent(this);
        }
    }

    /**
     * Publishes an event once the transaction it was registered in committed.
     *
     * @param events the publisher
     * @param event  the event
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record AfterCommit(@NotNull ApplicationEventPublisher events, @NotNull DocumentStored event)
            implements TransactionSynchronization {

        /**
         * Publishes the event now that the transaction committed.
         */
        @Override
        public void afterCommit() {
            this.events.publishEvent(this.event);
        }
    }
}
