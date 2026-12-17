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
 * Prompts and resources agents read: the prompts and resources modules declare, and a resource for every document.
 *
 * <h2>Resource addresses</h2>
 * <ul>
 *   <li>{@code parison://projects/{project}/documents/{document}}: a document as JSON;</li>
 *   <li>{@code parison://projects/{project}/documents/{document}/formats/{format}}: a document in one of the export
 *       formats its type declares, and {@code .../formats/{format}/{file}} one file of a format that writes
 *       several;</li>
 *   <li>{@code parison://projects/{project}/modules/{module}/...}: a resource a module declares, below its own
 *       prefix.</li>
 * </ul>
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>Lists and reads, and resources embedded in prompts, pass the same permission check as tools: they show only
 *       what the actor's effective access allows.</li>
 *   <li>Pending suggestions never appear in a resource.</li>
 *   <li>A cursor is bound to the person and connection that received it.</li>
 * </ul>
 *
 * <h2>Where things are</h2>
 * <ul>
 *   <li>{@code resource}: the resource registry, {@code prompt}: the prompt registry, the project argument
 *       prompts carry and prompts rendered with their resources read;</li>
 *   <li>{@code document}: the resources of documents and their addresses;</li>
 *   <li>{@code cursor}: cursors sealed to the agent;</li>
 *   <li>this package: the contract of both registries and {@link
 *       de.splatgames.parison.server.platform.mcp.content.ContentCalls}, which writes renderings and reads into
 *       the agent's call log.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.platform.mcp.content;
