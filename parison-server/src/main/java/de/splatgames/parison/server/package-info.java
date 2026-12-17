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
 * Starts and configures the Parison server.
 *
 * <p>The server is one Spring Boot application. It serves the browser shell from the static resources of the
 * {@code parison-web} artifact at {@code /}, the REST API below {@code /api}, its OpenAPI description at
 * {@code /v3/api-docs} and the Swagger UI at {@code /swagger-ui/index.html}. Spring is confined to the server: modules
 * are written against {@code parison-module-api} and never see it.
 *
 * <p>The code is cut by area first, then by feature, then by layer. The four areas are {@code identity} (who people
 * are and how they sign in), {@code workspace} (organizations, projects and the people in them), {@code content} (what
 * a project holds) and {@code platform} (modules, settings and the server around the content). Every feature package
 * in an area, such as {@code identity.account}, {@code workspace.project} or {@code content.document}, holds up to four
 * layers: {@code web.v1} with the REST controllers of API version 1, {@code dto}
 * with the request and response records, {@code service} with the use cases and rules, and {@code persistence} with the
 * entities and repositories. A feature adds a layer of its own only where it has one, as {@code modules} does for
 * loading jars. What every feature shares lives in {@code common}. Component, entity and repository scanning start at
 * this package and find every layer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.ParisonServerApplication
 */
package de.splatgames.parison.server;
