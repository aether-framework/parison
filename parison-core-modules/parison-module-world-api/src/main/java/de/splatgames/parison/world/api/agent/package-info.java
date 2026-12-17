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
 * What the World module offers agents: the names of its tools in
 * {@link de.splatgames.parison.world.api.agent.WorldAgents}, and the records they take and return.
 *
 * <p>Declarations travel as JSON text in the stored form of the world, so an agent reads them and writes them back in
 * the same shape; every change names the declarations it replaces.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.world.api.agent;
