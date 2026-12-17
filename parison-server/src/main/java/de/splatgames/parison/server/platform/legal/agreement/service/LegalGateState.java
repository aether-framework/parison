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
package de.splatgames.parison.server.platform.legal.agreement.service;

import de.splatgames.parison.server.platform.legal.agreement.persistence.LegalAgreementQueries;
import de.splatgames.parison.server.platform.legal.document.persistence.LegalDocumentQueries;
import de.splatgames.parison.server.platform.legal.document.service.LegalChanged;
import de.splatgames.parison.server.platform.legal.document.service.LegalSettings;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * What the gate needs to know, cheaply: whether any document asks for agreement, whether API tokens and agents are
 * gated, and what one person still has to agree to.
 *
 * <p>The first two answers are cached until the documents or the legal settings change; a change drops them once
 * its transaction committed, so the next request reads what was committed. A generation counter keeps a reader that
 * started before the change from storing its stale answer afterwards. What a person has to agree to is never cached:
 * while some document asks for agreement it costs one query per gated request, and an account deleted and created
 * again under the same name never inherits an answer.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class LegalGateState {

    /**
     * The documents.
     */
    @NotNull
    private final LegalDocumentQueries documents;

    /**
     * The agreements.
     */
    @NotNull
    private final LegalAgreementQueries agreements;

    /**
     * The legal settings.
     */
    @NotNull
    private final LegalSettings settings;

    /**
     * Counts the changes, so a reader notices one that happened while it read.
     */
    @NotNull
    private final AtomicLong generation = new AtomicLong();

    /**
     * The cached answers, or {@code null} until read.
     */
    @Nullable
    private volatile Cached cached;

    /**
     * Creates the state.
     *
     * @param documents  the documents
     * @param agreements the agreements
     * @param settings   the legal settings
     * @throws NullPointerException if an argument is {@code null}
     */
    public LegalGateState(@NotNull final LegalDocumentQueries documents,
                          @NotNull final LegalAgreementQueries agreements,
                          @NotNull final LegalSettings settings) {
        this.documents = Objects.requireNonNull(documents, "documents");
        this.agreements = Objects.requireNonNull(agreements, "agreements");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Returns the current versions a person still has to agree to.
     *
     * @param username the person's account name
     * @return the versions; empty at once while no document asks for agreement
     */
    @NotNull
    @Unmodifiable
    public List<LegalGate.PendingLabel> pending(@NotNull final String username) {
        if (!this.read().active()) {
            return List.of();
        }
        return this.agreements.pendingByUsername(username).stream()
                .map(row -> new LegalGate.PendingLabel(row.slug(), row.label())).toList();
    }

    /**
     * Tells whether API tokens and agents are gated too.
     *
     * @return {@code true} if the operator switched that on
     */
    public boolean gateTokens() {
        return this.read().gateTokens();
    }

    /**
     * Drops the cached answers.
     */
    public void invalidate() {
        this.generation.incrementAndGet();
        this.cached = null;
    }

    /**
     * Drops the cached answers once a change of the documents or settings committed, before any other listener asks
     * for them.
     *
     * @param changed the change
     */
    @Order(Ordered.HIGHEST_PRECEDENCE)
    @TransactionalEventListener(fallbackExecution = true)
    public void onChanged(@NotNull final LegalChanged changed) {
        this.invalidate();
    }

    /**
     * Returns the cached answers, reading them if needed.
     *
     * @return the answers
     */
    @NotNull
    private Cached read() {
        final Cached known = this.cached;
        if (known != null) {
            return known;
        }
        final long before = this.generation.get();
        final Cached fresh = new Cached(this.documents.anyAgreementNeeded(), this.settings.gateTokens());
        if (this.generation.get() == before) {
            this.cached = fresh;
        }
        return fresh;
    }

    /**
     * The cached answers.
     *
     * @param active     whether any document asks for agreement
     * @param gateTokens whether API tokens and agents are gated too
     */
    private record Cached(boolean active, boolean gateTokens) {
    }
}
