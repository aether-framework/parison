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
 * An example glossary module that offers agents a tool to read terms, a tool to set translations, a language scope, a
 * review prompt and its glossaries as CSV resources.
 *
 * <p>It shows the shapes a module author writes for agents: typed tool inputs whose fields are described, tools that
 * return edits naming what they read, a scope resolver, and the module test kit running all of them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.examples.agent;
