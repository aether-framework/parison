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

package de.splatgames.parison.npc.api.schedule.day;

/**
 * Why a character follows no plan on a day. Every reason is shown to the person; none is a silent fallback.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum NoPlanReason {

    /**
     * No plan set's condition holds, or the character has no plan sets at all. The character stays at home.
     */
    NO_PLAN_SET,

    /**
     * A plan set applies, but none of its plans' conditions holds. The plan set's own outcome applies.
     */
    NO_PLAN,

    /**
     * The chosen plan reuses plans that lead back to a plan already on the way, so it has no stops. The plan set's
     * own outcome applies.
     */
    REUSE_CYCLE,

    /**
     * The chosen plan reuses a plan that no longer exists, or a document that is no character or archetype. The plan
     * set's own outcome applies.
     */
    REUSE_MISSING
}
