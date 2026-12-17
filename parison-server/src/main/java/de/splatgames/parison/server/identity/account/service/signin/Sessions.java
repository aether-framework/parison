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

package de.splatgames.parison.server.identity.account.service.signin;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ends the browser sessions of an account.
 *
 * <p>Sessions live in the Spring Session JDBC tables, which Flyway creates, indexed by the username of the signed-in
 * account. The rows are deleted directly rather than through Spring Session's repository, so the same code works in
 * the web server and in a command run on the host, where no session repository exists. A deleted session is gone at
 * once: its next request finds no session and is answered as not signed in. The attributes of a session go with it
 * (the foreign key cascades).
 *
 * <p>The component is thread-safe; each method joins the caller's transaction, or runs in its own without one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class Sessions {

    /**
     * Runs the statements.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * Creates the component.
     *
     * @param jdbc runs the statements
     * @throws NullPointerException if {@code jdbc} is {@code null}
     */
    public Sessions(@NotNull final JdbcClient jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Ends every session of an account.
     *
     * @param username the account's username
     * @return the number of ended sessions
     * @throws NullPointerException if {@code username} is {@code null}
     */
    @Transactional
    public int endAll(@NotNull final String username) {
        return this.jdbc.sql("DELETE FROM spring_session WHERE principal_name = ?")
                .param(Objects.requireNonNull(username, "username")).update();
    }

    /**
     * Ends every session of an account except one, for example the session that just changed the password.
     *
     * @param username  the account's username
     * @param keepId    the id of the session to keep, as {@code HttpSession.getId()} returns it
     * @return the number of ended sessions
     * @throws NullPointerException if an argument is {@code null}
     */
    @Transactional
    public int endOthers(@NotNull final String username, @NotNull final String keepId) {
        return this.jdbc.sql("DELETE FROM spring_session WHERE principal_name = ? AND session_id <> ?")
                .param(Objects.requireNonNull(username, "username")).param(Objects.requireNonNull(keepId, "keepId"))
                .update();
    }

    /**
     * Counts the sessions of an account.
     *
     * @param username the account's username
     * @return the number of sessions, expired ones that were not yet cleaned up included
     * @throws NullPointerException if {@code username} is {@code null}
     */
    @Transactional(readOnly = true)
    public int count(@NotNull final String username) {
        return this.jdbc.sql("SELECT COUNT(*) FROM spring_session WHERE principal_name = ?")
                .param(Objects.requireNonNull(username, "username")).query(Integer.class).single();
    }
}
