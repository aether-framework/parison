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

package de.splatgames.parison.cutscene.replay.fold;

/**
 * Why a run goes on in one way although the scene leaves it open.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum Assumed {

    /**
     * Nobody can tell whether the step plays, and the run goes on as if it does.
     */
    PLAYS,

    /**
     * Nobody can tell which way is taken, and the run goes on with the first one that may be, or the one that was
     * given.
     */
    WAY,

    /**
     * The player answers and no answer was given, so the run goes on with the first one that is offered.
     */
    ANSWER,

    /**
     * No pace was told, so somebody walks at the usual one.
     */
    PACE
}
