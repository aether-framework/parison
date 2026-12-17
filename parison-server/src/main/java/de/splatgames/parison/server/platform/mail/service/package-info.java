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
 * Email: sending through the email server set up in the server settings, and the texts of the emails.
 *
 * <p>Email is optional. Without an email server every link is shown to copy and pass on, and nothing here sends
 * anything; {@link de.splatgames.parison.server.platform.mail.service.Mailer#available()} tells which is the case.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.platform.mail.service.Mailer
 */
package de.splatgames.parison.server.platform.mail.service;
