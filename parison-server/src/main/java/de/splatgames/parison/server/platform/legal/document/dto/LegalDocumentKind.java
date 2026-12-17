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
package de.splatgames.parison.server.platform.legal.document.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * What kind of text a legal document is. The kind chooses the icon, the matching template and the wording around the
 * document; it does not change what the server does with it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(description = "What kind of text a legal document is.")
public enum LegalDocumentKind {

    /**
     * A privacy policy: what the server stores about people and why.
     */
    PRIVACY,

    /**
     * Terms of use: the rules of using the server.
     */
    TERMS,

    /**
     * An imprint: who runs the server and how to reach them.
     */
    IMPRINT,

    /**
     * A note on how agents connected to the server process data.
     */
    AGENTS,

    /**
     * Any other document.
     */
    OTHER
}
