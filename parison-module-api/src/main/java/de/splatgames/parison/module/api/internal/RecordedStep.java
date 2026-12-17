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

package de.splatgames.parison.module.api.internal;

import de.splatgames.parison.module.api.media.SceneStep;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One recorded step of a scene, before it is checked.
 *
 * @param kind   the step's kind
 * @param layer  the first layer, or {@code null}
 * @param to     the second layer, or {@code null}
 * @param millis the duration in milliseconds
 * @author Erik Pförtner
 * @since 0.1.0
 */
record RecordedStep(@NotNull SceneStep.Kind kind,
                            @Nullable String layer,
                            @Nullable String to,
                            int millis) {
}
