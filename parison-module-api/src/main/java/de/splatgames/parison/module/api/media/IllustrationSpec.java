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

package de.splatgames.parison.module.api.media;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.document.DocumentType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Receives the declaration of one illustration: a picture in the module's jar, and optionally the steps of a scene
 * that shows in a few seconds how a piece of work goes.
 *
 * <p>A scene is the picture plus a short sequence of steps from a fixed set of motions that Parison plays, in the
 * order declared and then from the start again, while the card that shows it is chosen or focused. The module never
 * animates anything itself: it names the layers of its picture ({@code data-scene="..."} in the SVG) and says what
 * happens to them. Parison draws the pointer, times every motion, offers a pause control, and shows a still frame to
 * people who asked their system for less motion.
 * {@snippet lang=java id=declareScene :
 * module.illustration("keep-cast")
 *         .pointTo("speaker")
 *         .click()
 *         .layerIn("link")
 *         .swap("speaker-open", "speaker-set")
 *         .still()
 *         .hold(1800);
 * }
 *
 * <h2>The steps</h2>
 * <ul>
 *   <li>{@link #pointTo(String)} moves the pointer to the middle of a layer, in
 *       {@value SceneStep#POINT_TO_MILLIS} ms; the pointer appears with the first such step.</li>
 *   <li>{@link #click()} presses the pointer where it is, in {@value SceneStep#CLICK_MILLIS} ms; it needs a
 *       {@code pointTo} before it.</li>
 *   <li>{@link #layerIn(String)} and {@link #layerOut(String)} let a layer appear or disappear, in
 *       {@value SceneStep#LAYER_MILLIS} ms each.</li>
 *   <li>{@link #swap(String, String)} replaces one layer by another in place, in {@value SceneStep#SWAP_MILLIS} ms,
 *       such as a short line turning into a long one.</li>
 *   <li>{@link #hold(int)} keeps the picture as it is for a while, so people can see what happened.</li>
 *   <li>{@link #still()} marks the moment that stands for the whole scene: the frame shown before the scene plays,
 *       while it is paused, and instead of it for people who asked for less motion. Without it, the frame after the
 *       last step is the still frame.</li>
 * </ul>
 * A layer that a scene first lets appear ({@code layerIn}, or the second layer of a {@code swap}) is hidden when the
 * scene starts; every other layer is visible. Each time the scene starts again, the picture returns to that state.
 *
 * <h2>Rules</h2>
 * Like {@link ModuleSpec}, the methods record what they get and {@link ModuleDefinition#of(ParisonModule)} reports
 * every problem together; only {@code null} arguments are rejected right away.
 * <ul>
 *   <li>Layer names have 1 to {@value DocumentType#MAX_NAME_LENGTH} characters: lower-case letters, digits and single
 *       inner hyphens, starting with a letter. Whether the picture has such layers is checked with the file, see
 *       {@link Illustration}.</li>
 *   <li>A scene has at most {@value SceneStep#MAX_STEPS} steps and at least one that moves something; one pass of it
 *       lasts at most {@value SceneStep#MAX_SCENE_MILLIS} ms.</li>
 *   <li>A hold lasts {@value SceneStep#MIN_HOLD_MILLIS} to {@value SceneStep#MAX_HOLD_MILLIS} ms.</li>
 *   <li>{@code still()} is declared at most once; {@code swap} names two different layers; {@code click()} follows a
 *       {@code pointTo}.</li>
 * </ul>
 *
 * <p>Instances are confined to the thread that runs {@code define}; Parison implements the interface, modules do not.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleSpec#illustration(String)
 * @see IllustrationDefinition
 */
@ApiStatus.NonExtendable
public interface IllustrationSpec {

    /**
     * Moves the pointer to the middle of a layer.
     *
     * @param layer the name of a layer of the picture, its {@code data-scene} attribute
     * @return this specification
     * @throws NullPointerException if {@code layer} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    IllustrationSpec pointTo(@NotNull final String layer);

    /**
     * Presses the pointer where it is, as a click on what lies under it.
     *
     * @return this specification
     */
    @NotNull
    @Contract("-> this")
    IllustrationSpec click();

    /**
     * Lets a layer appear.
     *
     * @param layer the name of a layer of the picture
     * @return this specification
     * @throws NullPointerException if {@code layer} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    IllustrationSpec layerIn(@NotNull final String layer);

    /**
     * Lets a layer disappear.
     *
     * @param layer the name of a layer of the picture
     * @return this specification
     * @throws NullPointerException if {@code layer} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    IllustrationSpec layerOut(@NotNull final String layer);

    /**
     * Replaces one layer by another in place: the first disappears while the second appears.
     *
     * @param from the name of the layer that disappears
     * @param to   the name of the layer that appears
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> this")
    IllustrationSpec swap(@NotNull final String from, @NotNull final String to);

    /**
     * Keeps the picture as it is for a while.
     *
     * @param milliseconds how long, {@value SceneStep#MIN_HOLD_MILLIS} to {@value SceneStep#MAX_HOLD_MILLIS} ms
     * @return this specification
     */
    @NotNull
    @Contract("_ -> this")
    IllustrationSpec hold(final int milliseconds);

    /**
     * Marks the current moment as the scene's still frame.
     *
     * @return this specification
     */
    @NotNull
    @Contract("-> this")
    IllustrationSpec still();
}
