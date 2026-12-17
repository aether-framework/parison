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

package de.splatgames.parison.module.api.parts.object;

import de.splatgames.parison.module.api.parts.Anchored;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.Stamped;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Gives an object the server is about to create what only the document can give it, such as a number counted in the
 * head, and returns the head changed alike.
 *
 * <p>A live creation carries the object as the person's client built it. Some values cannot be chosen safely there:
 * two people creating at once would both take the same next number. A stamp runs on the server, under the document's
 * lock, for every live {@code objects.create} of its kind, so no two creations of one document are stamped at the
 * same time; it returns the object to store and the head after the creation, and both are written in the same save,
 * as one version step. The acknowledgment and the broadcast carry the object as stored, so every client sees the
 * stamped values:
 * {@snippet lang=java id=objectStamp :
 * final ObjectStamp<SceneHead, Pin> stamp = (head, layer, pin) -> new Stamped<>(head,
 *         pin.name().isEmpty() ? new Pin(head.title() + " marker", pin.x(), pin.y()) : pin);
 * }
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>The stamp is pure, fast and without state, as an {@link ObjectRule} is: it sees the head and the object
 *       decoded in the current data version and returns new values; it does no I/O.</li>
 *   <li>It runs for creations only, which include a copy, a paste and an undo that brings a deleted object back.
 *       Updates, moves and deletions are not stamped.</li>
 *   <li>It runs before the kind's rule, which sees the stamped object, and the stored object is filed into the bucket
 *       of the stamped object's anchor.</li>
 *   <li>To change nothing it returns its inputs. A head equal to the stored one is not written.</li>
 *   <li>A stamp that throws or returns {@code null} refuses the creation with the reason {@code refused}; one whose
 *       head or object does not encode with its codec refuses it with {@code invalid}.</li>
 *   <li>A head written by a stamp raises the head's revision, so a client that saves the head from an older read
 *       gets a version conflict and merges, as for any other change of the head by someone else.</li>
 * </ul>
 *
 * @param <H> the Java type of the document's head
 * @param <O> the Java type of the objects
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentParts#withObjects(PartKind, ObjectRule, ObjectStamp)
 * @see Stamped
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface ObjectStamp<H, O extends Anchored> {

    /**
     * Stamps one created object.
     *
     * @param head    the document's head in the current data version, as stored before the creation
     * @param layer   the layer the object is created in
     * @param created the object as the client sent it
     * @return the head after the creation and the object to store; the inputs to change nothing
     */
    @NotNull
    Stamped<H, O> stamp(@NotNull final H head, @NotNull final String layer, @NotNull final O created);
}
