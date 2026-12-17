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
 * Kinds of steps: how a module adds its own.
 *
 * <p>A kind of step has two parts. The {@link de.splatgames.parison.cutscene.api.step.StepType} says how it is stored,
 * the {@link de.splatgames.parison.cutscene.api.step.StepKind} what Parison shows and knows about it. Start with
 * {@link de.splatgames.parison.cutscene.api.step.StepKind#of}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.cutscene.api.step;
