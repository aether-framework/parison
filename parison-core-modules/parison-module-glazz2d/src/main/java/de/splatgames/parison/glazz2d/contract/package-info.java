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
 * The engine's map contract and the checks that hold a map to it.
 *
 * <p>{@link de.splatgames.parison.glazz2d.contract.MapContract} is the contract: every map property the game reads, the
 * properties of its special layers and the object kinds it places, read from the data file {@code contract.json} that
 * lies beside it in this package. {@link de.splatgames.parison.glazz2d.contract.ContractChecks} checks a map against it
 * and reports each problem at the map, the layer or the object; it applies only to maps that follow the contract.
 *
 * <p>Both types are stateless or immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.glazz2d.contract;
