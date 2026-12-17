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
package de.splatgames.parison.server.content.document.following.persistence;

import org.jetbrains.annotations.NotNull;
import org.springframework.dao.PessimisticLockingFailureException;

/**
 * Says that the database took the transaction away, so nothing it wrote is stored and it must not be committed.
 *
 * <p>A database that chooses a transaction as the victim of a deadlock may roll it back as a whole. The next statement
 * then starts a new one, and a commit would succeed without storing what came before. The savepoints are what tells:
 * they are gone too. Nobody but the transaction's own caller may catch this exception; a request is answered as busy
 * and can be repeated.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TransactionLost extends PessimisticLockingFailureException {

    /**
     * The serial version.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param cause what the database answered
     */
    TransactionLost(@NotNull final Throwable cause) {
        super("The database ended the transaction on its own; nothing it wrote is stored", cause);
    }
}
