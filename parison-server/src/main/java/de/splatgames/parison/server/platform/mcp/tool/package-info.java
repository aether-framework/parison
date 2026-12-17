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
 * The tools agents call: core tools and the tools modules declare, the registry that lists what a connection may
 * use, and the dispatcher that runs one call.
 *
 * <p>The agents' endpoint {@code /mcp} serves these tools, with the prompts and resources of
 * {@link de.splatgames.parison.server.platform.mcp.content} and the call log of
 * {@link de.splatgames.parison.server.platform.mcp.audit}. Its protocol adapters live in
 * {@code platform.mcp.protocol}, the only package that imports types of the MCP SDK; everything else, modules above
 * all, sees Parison's own types, so the protocol layer can be replaced without touching them.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>A tool is listed only when the connection's grant allows it; a call outside the grant is refused as a tool
 *       error naming where to widen the grant.</li>
 *   <li>The dispatcher classifies every edit a tool returns and routes it to stored, suggested or refused; a tool
 *       cannot store what must wait.</li>
 *   <li>One tool call is one unit: its edits apply all or nothing; a cancellation, a refusal, a failure of module
 *       code or an exceeded budget leaves no partial write.</li>
 *   <li>A module tool's edits touch only its own module's documents, within its declared intent; a failing tool is
 *       contained and its failure attributed to the module.</li>
 *   <li>Values are returned as stored, never altered; text with invisible format characters is flagged instead.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.platform.mcp.tool;
