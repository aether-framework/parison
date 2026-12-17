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
 * An example module whose browser code changes its documents through an action: typed server code that the signed-in
 * person runs, with the person's rights and all or nothing.
 *
 * <p>It shows the shapes a module author writes for an action: an input and an output record, the reference the
 * browser code shares, a provider that reads, edits and refuses with a sentence for the person, and the module test
 * kit running it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.examples.action;
