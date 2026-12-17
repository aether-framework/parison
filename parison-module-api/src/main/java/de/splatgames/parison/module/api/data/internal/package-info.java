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

/**
 * The one walk over a record type that both {@link de.splatgames.parison.module.api.data.RecordCodecs} and
 * {@link de.splatgames.parison.module.api.data.RecordSchemas} build on: it turns a record class into a tree of
 * {@link de.splatgames.parison.module.api.data.internal.Shape}s, once, and the codec and the JSON Schema are both read
 * off that tree, so the schema an agent sees and the codec that decodes its input cannot disagree.
 *
 * <p>The package is internal to Parison and not for modules. Its types may change or disappear in any release, and no
 * public type of the module API names one of them in its signature.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
package de.splatgames.parison.module.api.data.internal;

import org.jetbrains.annotations.ApiStatus;
