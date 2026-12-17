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


package de.splatgames.parison.module.api.action;

/**
 * Where a project holds data an action or a tool did not find among the documents its caller may read, as
 * {@link de.splatgames.parison.module.api.tool.ToolCall#elsewhere} answers it.
 *
 * <p>The answer tells the action or tool what to do, not what the document holds. {@link #HIDDEN} must reach the
 * person only as words that name no document and do not say that one exists.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum HeldElsewhere {

    /**
     * No document of the project holds it, so the action or tool may make it.
     */
    NOWHERE,

    /**
     * A document the caller may read holds it, usually because it was stored after the action or tool read the
     * documents; the same call finds it when it is made again.
     */
    SEEN,

    /**
     * A document in the trash holds it that can still be restored and that the caller could read before it was
     * deleted.
     */
    TRASHED,

    /**
     * A document the caller may not read holds it, in the project or in the trash.
     */
    HIDDEN
}
