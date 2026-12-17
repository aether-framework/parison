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
 * Making maps from another module: the request {@link de.splatgames.parison.map.api.create.CreateMap} and its answer
 * {@link de.splatgames.parison.map.api.create.CreatedMap}.
 *
 * <p>A module runs {@link de.splatgames.parison.map.api.create.CreateMap#ACTION} inside its own call to bring a map it
 * ships, so the map is stored together with that module's documents or not at all.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.map.api.create.CreateMap
 */
package de.splatgames.parison.map.api.create;
