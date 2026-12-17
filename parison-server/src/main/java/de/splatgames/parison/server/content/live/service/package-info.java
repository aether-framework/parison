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
 * The live channel: one WebSocket per browser tab over which documents are subscribed, operations are sequenced per
 * document and acknowledged, missed operations are caught up, and presence is shared, all in memory.
 *
 * <p>{@link de.splatgames.parison.server.content.live.service.LiveHub} holds the connections and the streams of the
 * documents and knows nothing of WebSockets: it talks to a
 * {@link de.splatgames.parison.server.content.live.service.LiveTransport} per connection, asks
 * {@link de.splatgames.parison.server.content.live.service.access.LiveAccess} who may do what, and takes its time from
 * a {@link de.splatgames.parison.server.content.live.service.LiveScheduler}. Operations of a kind are validated and
 * applied by a {@link de.splatgames.parison.server.content.live.service.LiveOpHandler}. The protocol's names and close
 * codes are in {@link de.splatgames.parison.server.content.live.service.LiveProtocol}, its bounds in
 * {@link de.splatgames.parison.server.content.live.service.LiveLimits}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.content.live.service.LiveHub
 */
package de.splatgames.parison.server.content.live.service;
