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
 * The tools the Translation module offers agents: reading strings ({@code FindStringsTool}), adding strings
 * ({@code AddStringsTool}), adding, changing and reviewing texts ({@code AddTranslationsTool},
 * {@code ChangeTranslationsTool}, {@code ReviewTranslationsTool}).
 *
 * <p>The writing tools never write: they return edits that the host applies all or nothing, each against what the
 * tool read. A text is one edit of its whole place, with the text as read (holding the text the item names) as its
 * base, so a text someone changed, approved or sent back after the read refuses the call and the refusal names who
 * changed it. {@code EntryEdits} collects the texts one call writes into one string and adds the earlier source texts
 * an outdated translation names; {@code TextWrites} is what adding and changing texts share; {@code Tables} finds
 * tables and strings and writes values as the table stores them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.translation.agent.tool;
