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

package de.splatgames.parison.server.testing;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

/**
 * A transaction manager without a database, for tests of code that runs its own transactions around collaborators
 * that are mocks: it counts how the transactions end.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CountingTransactions implements PlatformTransactionManager {

    /**
     * How many transactions committed.
     */
    private int committed;

    /**
     * How many transactions rolled back.
     */
    private int rolledBack;

    /**
     * Creates the manager.
     */
    public CountingTransactions() {
        // Nothing ended yet.
    }

    /**
     * Begins a transaction.
     *
     * @param definition the definition
     * @return its status
     */
    @NotNull
    @Override
    public TransactionStatus getTransaction(@Nullable final TransactionDefinition definition) {
        return new SimpleTransactionStatus();
    }

    /**
     * Commits a transaction, or rolls it back if it was marked so.
     *
     * @param status its status
     */
    @Override
    public void commit(@NotNull final TransactionStatus status) {
        if (status.isRollbackOnly()) {
            this.rolledBack++;
        } else {
            this.committed++;
        }
    }

    /**
     * Rolls a transaction back.
     *
     * @param status its status
     */
    @Override
    public void rollback(@NotNull final TransactionStatus status) {
        this.rolledBack++;
    }

    /**
     * Returns how many transactions committed.
     *
     * @return the number
     */
    public int committed() {
        return this.committed;
    }

    /**
     * Returns how many transactions rolled back.
     *
     * @return the number
     */
    public int rolledBack() {
        return this.rolledBack;
    }
}
