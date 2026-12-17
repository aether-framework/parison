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
 * The recovery commands run on the server's host, outside the interface: {@code java -jar parison-server.jar admin
 * ...}.
 *
 * <p>{@link de.splatgames.parison.server.platform.host.HostCli} starts them without a web server;
 * {@code host.service.HostCommands} is what they do.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.platform.host.HostCli
 */
package de.splatgames.parison.server.platform.host;
