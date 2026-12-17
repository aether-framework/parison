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
 * The ids the server creates for what it stores, in the order it creates them.
 *
 * <p>{@link de.splatgames.parison.server.common.ids.OrderedIds} makes version 7 UUIDs whose bits after the version
 * hold the microseconds within the millisecond, so ids taken from the server's clock sort in creation order, also
 * within one millisecond.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.common.ids.OrderedIds
 */
package de.splatgames.parison.server.common.ids;
