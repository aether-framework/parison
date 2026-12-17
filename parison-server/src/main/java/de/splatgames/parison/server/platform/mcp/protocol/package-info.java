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
 * The agents' endpoint {@code /mcp}: the Model Context Protocol over Streamable HTTP, in both of its generations, on
 * one address and without sessions.
 *
 * <p>This is the only package that imports types of the MCP Java SDK. Everything else, modules above all, works with
 * Parison's own tool model of {@link de.splatgames.parison.server.platform.mcp.tool}, so the protocol layer can be
 * replaced by another without touching it.
 *
 * <h2>Shape</h2>
 * <ul>
 *   <li>{@link de.splatgames.parison.server.platform.mcp.protocol.McpEndpoint} checks that the request acts as an
 *       agent, answers what needs no generation ({@code GET}, {@code DELETE}, an oversized body, a cancellation) and
 *       routes the rest by {@link de.splatgames.parison.server.platform.mcp.protocol.Generation}.</li>
 *   <li>The modern generation (2026-07-28) is the SDK's stateless server with
 *       {@link de.splatgames.parison.server.platform.mcp.protocol.ModernTools} as its tool repository; it answers
 *       {@code server/discover}, validates the routing headers against the body and checks arguments against the
 *       published schema.</li>
 *   <li>The legacy generation (2025-03-26 to 2025-11-25) is the SDK's stateless transport with
 *       {@link de.splatgames.parison.server.platform.mcp.protocol.LegacyHandler}.</li>
 * </ul>
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>Only a request the security chain of {@code /mcp} authenticated as an agent connection reaches an adapter;
 *       anything else is answered {@code 401} here as well.</li>
 *   <li>A request from a foreign browser origin is answered {@code 403}; every request that does work takes one call
 *       of the connection's per-minute budget and is in its call log
 *       ({@link de.splatgames.parison.server.platform.mcp.protocol.McpGuards}).</li>
 *   <li>Tool lists and calls are filtered by the connection's grant at the moment of the request, in both
 *       generations alike.</li>
 *   <li>Malformed arguments are refused by the published schema before a tool runs; an unknown tool is a protocol
 *       error; every other failure is a tool result with {@code isError} and a plain sentence.</li>
 *   <li>A cancellation, by notification or by a closed stream, that comes before a call writes leaves no write.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.platform.mcp.protocol;
