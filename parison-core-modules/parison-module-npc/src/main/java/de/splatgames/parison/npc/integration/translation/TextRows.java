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

package de.splatgames.parison.npc.integration.translation;

import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.translation.api.owned.OwnedText;
import de.splatgames.parison.translation.api.owned.OwnedTextResult;
import org.jetbrains.annotations.NotNull;

/**
 * Runs requests to Translation's owned texts: inside an action through its nested actions, in a test against a
 * model of the tables.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@FunctionalInterface
interface TextRows {

    /**
     * Runs one request.
     *
     * @param request the request
     * @return Translation's answer
     * @throws ActionFailure if Translation refuses the request; nothing of the action is stored then
     */
    @NotNull
    OwnedTextResult run(@NotNull final OwnedText request) throws ActionFailure;
}
