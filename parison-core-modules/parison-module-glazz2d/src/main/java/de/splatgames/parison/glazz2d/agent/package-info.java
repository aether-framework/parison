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
 * What the Glazz2D module offers agents: tools that read and check the Map module's maps for the engine, and the
 * engine's world of a map as resources.
 *
 * <p>{@link de.splatgames.parison.glazz2d.agent.Glazz2dAgent} declares them and names them for code and tests; the
 * records of their inputs and outputs live in {@link de.splatgames.parison.glazz2d.agent.RoleReading},
 * {@link de.splatgames.parison.glazz2d.agent.ContractReading} and
 * {@link de.splatgames.parison.glazz2d.agent.WorldReading}. Every tool only reads: a map belongs to the Map module,
 * and only its tools change one.
 *
 * <p>All types in the package are stateless or immutable and thread-safe, unless their comment says otherwise.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.glazz2d.agent;
