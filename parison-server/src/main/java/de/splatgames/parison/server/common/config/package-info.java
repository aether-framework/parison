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
 * Application-wide configuration: the clock every component reads and the OpenAPI description of the API.
 *
 * <p>{@link de.splatgames.parison.server.common.config.TimeConfiguration} provides the clock every timestamp comes
 * from, so tests can fix the time; {@link de.splatgames.parison.server.common.config.OpenApiConfiguration} contributes
 * the title, the description, the version and the license at the top of the description served at {@code /v3/api-docs}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.common.config.OpenApiConfiguration
 * @see de.splatgames.parison.server.common.config.TimeConfiguration
 */
package de.splatgames.parison.server.common.config;
