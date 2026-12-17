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
 * What the recovery commands on the host do: print a one-time link, let everyone sign in with a password again,
 * make somebody an administrator.
 *
 * <p>Each command writes to the security log with the way {@code HOST}. Second factors are removed through the
 * {@link de.splatgames.parison.server.platform.host.service.SecondFactorReset} beans the server provides.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.platform.host.service.HostCommands
 */
package de.splatgames.parison.server.platform.host.service;
