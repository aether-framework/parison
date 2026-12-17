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
package de.splatgames.parison.module.api.work;

/**
 * The state of one item of a document, in the five words every module's progress shares.
 *
 * <p>A module reports how many of the items of a {@link ProgressFacet} are in each state, so Parison can tell people
 * what is left and what needs them without knowing the module: the explorer marks a document by its most urgent state,
 * and the start page lists the work that waits, by state. The states are generic on purpose. A translation module maps
 * a missing translation to {@link #MISSING} and an outdated one to {@link #ATTENTION}; a map editor could map
 * unplaced tiles to {@link #MISSING} and tiles that collide to {@link #PROBLEM}.
 *
 * <h2>Usage</h2>
 * {@snippet lang=java id=progressBreakdown :
 * final ProgressFacet dialogue = ProgressFacet.of("dialogue", Map.of(
 *         ProgressState.DONE, 12,
 *         ProgressState.IN_PROGRESS, 3,
 *         ProgressState.ATTENTION, 2,
 *         ProgressState.PROBLEM, 1,
 *         ProgressState.MISSING, 22));
 * }
 *
 * <h2>Meaning</h2>
 * The constants are declared from the most urgent to the least urgent kind of open work, followed by
 * {@link #DONE}. {@link #ordinal()} is not part of the contract, but the order is: {@link #MISSING} first, because
 * nothing exists yet, and {@link #DONE} last.
 *
 * <p>The set of states may grow; code that shows states treats an unknown state like {@link #ATTENTION}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProgressFacet#breakdown()
 */
public enum ProgressState {

    /**
     * Nothing exists yet: the item has no content and somebody has to start it.
     */
    MISSING,

    /**
     * Somebody has started, but the item is not finished or not yet confirmed, for example a draft or a text that
     * waits for a review.
     */
    IN_PROGRESS,

    /**
     * The item had been finished, but something changed around it, so somebody should look at it again, for example
     * a translation whose source text changed.
     */
    ATTENTION,

    /**
     * The item breaks a rule of the module and needs a fix before it can count as done, for example a placeholder
     * that is missing from a translation.
     */
    PROBLEM,

    /**
     * Nothing is left to do for the item.
     */
    DONE
}
