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

import de.splatgames.parison.server.common.actor.Attribution;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Who caused a change that documents follow: the person, and the agent if one acted for them.
 *
 * @param userId the person, or {@code null} if the server changed something itself
 * @param agent  the agent that acted for the person, {@link Attribution#NONE} for the person alone
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Cause(@Nullable UUID userId, @NotNull Attribution agent) {

    /**
     * The server itself.
     */
    @NotNull
    public static final Cause SERVER = new Cause(null, Attribution.NONE);

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code agent} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Cause {
        Objects.requireNonNull(agent, "agent");
    }

    /**
     * Returns a person as they act in the current request or task.
     *
     * @param userId the person, or {@code null}
     * @return the person with the agent that acts for them, if any
     */
    @NotNull
    public static Cause acting(@Nullable final UUID userId) {
        return userId == null ? SERVER : new Cause(userId, Attribution.forPerson(userId));
    }

    /**
     * Returns this cause, or an older one if this one names nobody.
     *
     * @param older the older cause
     * @return the cause that names a person, this one first
     */
    @NotNull
    Cause or(@NotNull final Cause older) {
        return this.userId == null ? older : this;
    }
}
