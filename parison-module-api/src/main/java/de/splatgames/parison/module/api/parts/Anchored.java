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

package de.splatgames.parison.module.api.parts;

import de.splatgames.parison.module.api.parts.object.ObjectSet;
import org.jetbrains.annotations.Contract;

/**
 * A value with an anchor point, by which an {@link ObjectSet} files it into a spatial bucket.
 *
 * <p>A record with the components {@code double x} and {@code double y} implements the interface without any further
 * code. The encoded form of the value must carry the anchor as the numbers {@code x} and {@code y}, as a codec derived
 * from such a record does, because the server reads the anchor from the stored JSON when it applies a live operation.
 *
 * <p>Implementations should be immutable, as records are.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ObjectSet
 */
public interface Anchored {

    /**
     * Returns the horizontal position of the anchor, in the module's own units, such as pixels of a map.
     *
     * @return a finite number
     */
    @Contract(pure = true)
    double x();

    /**
     * Returns the vertical position of the anchor, in the module's own units.
     *
     * @return a finite number
     */
    @Contract(pure = true)
    double y();
}
