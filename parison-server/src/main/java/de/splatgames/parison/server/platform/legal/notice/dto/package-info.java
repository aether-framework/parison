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
 * The response records of the legal notices: the notices of the third-party software Parison ships, Parison's own
 * notices and its security contact.
 *
 * <p>{@link de.splatgames.parison.server.platform.legal.notice.dto.NoticesOverview} lists every component with its
 * licenses and the keys of its texts; the texts themselves come one at a time as
 * {@link de.splatgames.parison.server.platform.legal.notice.dto.LicenseText} and
 * {@link de.splatgames.parison.server.platform.legal.notice.dto.NoticeText}, so a page shows the list at once and
 * loads a text when it is opened. {@link de.splatgames.parison.server.platform.legal.notice.dto.ParisonNotices} and
 * {@link de.splatgames.parison.server.platform.legal.notice.dto.SecurityInformation} carry Parison's fixed notices in
 * one language.
 *
 * <p>The component, license and notice records are also the shape of the bundle the build writes into the server
 * jar, so they name nothing from a web or persistence package.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.platform.legal.notice.dto.NoticesOverview
 */
package de.splatgames.parison.server.platform.legal.notice.dto;
