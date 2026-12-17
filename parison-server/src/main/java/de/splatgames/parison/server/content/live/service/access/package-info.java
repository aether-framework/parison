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
 * Who may do what on the live channel: the questions the channel asks about people and access, and their answers from
 * the current state of the server.
 *
 * <p>{@link de.splatgames.parison.server.content.live.service.access.LiveAccess} is the channel's view of accounts,
 * project roles, folder rules and sessions, which keeps the channel free of persistence;
 * {@link de.splatgames.parison.server.content.live.service.access.LiveAccessService} answers it. A person may
 * {@linkplain de.splatgames.parison.server.content.live.service.access.LiveDocumentAccess see nothing of, read or
 * change} a document, and is shown to others as a
 * {@link de.splatgames.parison.server.content.live.service.access.LivePerson}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.content.live.service.access.LiveAccess
 */
package de.splatgames.parison.server.content.live.service.access;
