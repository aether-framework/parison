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
 * The rules of rows another module owns in a translation table: finding and adding them, writing their source text,
 * and what no write but Translation's action for owned texts may do to them.
 *
 * <p>Everything here is a pure function of tables and rows, so the action, the checks of writes and the tests share
 * one definition of the rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.translation.table.owned;
