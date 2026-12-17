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

package de.splatgames.parison.server.workspace.people.service;

import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import org.jetbrains.annotations.NotNull;

/**
 * Takes away what a feature gave a person, when the person is removed from the server or deleted.
 *
 * <h2>Contract</h2>
 * <p>Every Spring bean of this type is called by {@link People#remove} and {@link People#delete}, inside their
 * transaction, after the person's project memberships are gone and before the account is disabled or deleted. A bean
 * removes the person from what its feature keeps, such as organizations and teams, and writes a security log entry
 * for each removal. It must not fail for a person who has nothing in its feature; a failure it throws undoes the
 * whole removal. Implementations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see People
 */
@FunctionalInterface
public interface PersonDeparture {

    /**
     * Removes a departing person from what the feature keeps.
     *
     * @param actor the administrator who removes them
     * @param user  the departing person
     */
    void depart(@NotNull final UserEntity actor, @NotNull final UserEntity user);
}
