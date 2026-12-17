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

package de.splatgames.parison.server.content.live.service.access;

import de.splatgames.parison.server.content.live.service.LiveHub;
import de.splatgames.parison.server.platform.legal.document.service.LegalChanged;
import de.splatgames.parison.server.workspace.project.permission.AccessChanged;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Tells the live channel when what people or agents may do changed, in a project or because of new legal documents,
 * once the change is committed, so open documents turn read only, writable or closed at once instead of at the next
 * periodic check.
 *
 * <p>The component is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class LiveAccessEvents {

    /**
     * The live hub; absent where the server runs without the live channel.
     */
    @NotNull
    private final ObjectProvider<LiveHub> hub;

    /**
     * Creates the component.
     *
     * @param hub the live hub
     * @throws NullPointerException if {@code hub} is {@code null}
     */
    public LiveAccessEvents(@NotNull final ObjectProvider<LiveHub> hub) {
        this.hub = Objects.requireNonNull(hub, "hub");
    }

    /**
     * Re-checks the project's open documents after a rule or policy change is committed; a change made outside a
     * transaction is passed on at once.
     *
     * @param event the change
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void accessChanged(@NotNull final AccessChanged event) {
        final LiveHub live = this.hub.getIfAvailable();
        if (live != null) {
            live.accessChanged(event.projectId());
        }
    }

    /**
     * Checks everyone connected after the legal documents or their settings changed: the live channel of a person who
     * has to agree first ends, as their requests are refused, and opens again once they agreed.
     *
     * @param event the change
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void legalChanged(@NotNull final LegalChanged event) {
        final LiveHub live = this.hub.getIfAvailable();
        if (live != null) {
            live.admissionChanged();
        }
    }
}
