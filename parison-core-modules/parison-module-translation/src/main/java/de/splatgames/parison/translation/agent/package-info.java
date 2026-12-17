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
 * What the Translation module offers agents, as the module declares it: {@code TranslationAgent} declares the language
 * scope, the tools, the prompts and the tables as CSV; {@code LanguageScope} decides which language a change of a
 * table touches and which languages a project offers to narrow someone to; {@code TranslationPrompts} renders the
 * prompts and {@code TableCsv} lists and writes the resources. The tools are in the sub-package {@code tool}.
 *
 * <p>The names, the records the tools take and return and the rules an agent relies on are the module's API, in
 * {@link de.splatgames.parison.translation.api.agent}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.translation.agent;
