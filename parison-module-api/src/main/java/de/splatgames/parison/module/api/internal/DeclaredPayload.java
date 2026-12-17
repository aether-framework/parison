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

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.parison.module.api.payload.PayloadType;
import org.jetbrains.annotations.NotNull;

/**
 * One declared payload type.
 *
 * @param type      the payload type
 * @param current   the current data version
 * @param bootstrap the bootstrap
 * @author Erik Pförtner
 * @since 0.1.0
 */
record DeclaredPayload(@NotNull PayloadType type,
                               @NotNull DataVersion current,
                               @NotNull DataFixerBootstrap bootstrap) {
}
