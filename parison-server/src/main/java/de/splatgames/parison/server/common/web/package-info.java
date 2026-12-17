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
 * The HTTP side every feature shares: problem documents for failed requests, entity tags, request body limits and the
 * rules for the names users give projects and documents.
 *
 * <p>Services report a failed request by throwing an {@link de.splatgames.parison.server.common.web.ApiException}; the
 * {@link de.splatgames.parison.server.common.web.ApiProblemHandler} turns it into an RFC 9457 problem document with the
 * HTTP status, a short title and a detail sentence that says what to change.
 * {@link de.splatgames.parison.server.common.web.RequestBodyLimit} refuses request bodies above the configured size
 * before a controller reads them. Filters that treat some endpoints differently name them with
 * {@link de.splatgames.parison.server.common.web.EndpointPaths}, which compares the decoded path as the controllers do.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.common.web.ApiException
 * @see de.splatgames.parison.server.common.web.ApiProblemHandler
 */
package de.splatgames.parison.server.common.web;
