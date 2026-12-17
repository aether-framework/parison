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

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import org.jetbrains.annotations.NotNull;

/**
 * One recorded dependency, before its range is parsed.
 *
 * @param module   the other module
 * @param range    the range text as declared
 * @param optional whether it was declared with {@link ModuleSpec#optionalDependency(ModuleId, String)}
 * @author Erik Pförtner
 * @since 0.1.0
 */
record DeclaredDependency(@NotNull ModuleId module, @NotNull String range, boolean optional) {
}
