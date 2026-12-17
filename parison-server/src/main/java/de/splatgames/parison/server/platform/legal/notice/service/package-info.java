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
 * Reads the legal notices the build writes into the server jar and answers questions about them.
 *
 * <p>{@link de.splatgames.parison.server.platform.legal.notice.service.LegalNotices} loads the bundle once at start-up:
 * the notices of every third-party component Parison ships, grouped by distinct license text, and Parison's own fixed
 * notices in English, German and Japanese. The bundle is written by the build from the server's runtime class path,
 * the browser bundle's npm packages and the fonts; a build that cannot account for a component fails, so a running
 * server always has complete notices.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.platform.legal.notice.service.LegalNotices
 */
package de.splatgames.parison.server.platform.legal.notice.service;
