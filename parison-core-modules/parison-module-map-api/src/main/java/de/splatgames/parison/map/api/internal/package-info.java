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
 * Helpers that the records of the map API share across their packages; internal, not for modules.
 *
 * <p>The types here are public only because the records of several packages use them, and they are annotated
 * {@link org.jetbrains.annotations.ApiStatus.Internal}. They are not part of the API a module compiles against: no
 * public signature of the map API names them, they may change or go without notice, and only the Map module itself and
 * the server import them.
 *
 * <p>{@link Fields} reads and writes the fields of the hand-written codecs of
 * {@link de.splatgames.parison.map.api.property.Property} and {@link de.splatgames.parison.map.api.object.MapObject},
 * which leave out every field that holds its default.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Fields
 */
package de.splatgames.parison.map.api.internal;
