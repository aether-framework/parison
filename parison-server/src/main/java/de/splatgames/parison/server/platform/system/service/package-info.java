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
 * The version the server reports, derived from its build information.
 *
 * <p>{@link de.splatgames.parison.server.platform.system.service.SystemVersion} is read by the server description and
 * by the OpenAPI description, so both report the same version.
 * {@link de.splatgames.parison.server.platform.system.service.ModulesHash} fingerprints the active modules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.platform.system.service.SystemVersion
 */
package de.splatgames.parison.server.platform.system.service;
