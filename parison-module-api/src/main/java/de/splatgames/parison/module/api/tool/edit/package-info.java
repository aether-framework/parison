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
 * The edits a tool returns: changes to values at a path, to objects, to grid cells and to whole documents, each naming
 * what the tool read, which the host applies, keeps as suggestions or refuses.
 *
 * <p>{@link de.splatgames.parison.module.api.tool.edit.ToolEdits} collects the edits of one call;
 * {@link de.splatgames.parison.module.api.tool.edit.Edit} is one of them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.module.api.tool.edit;
