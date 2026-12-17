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

package de.splatgames.parison.examples.parts;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.examples.quest.QuestModule;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.parts.PartKind;
import org.jetbrains.annotations.NotNull;

/**
 * The constants of the example board: its document type, its part kind and its data version.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class BoardParts {

    /**
     * The board's document type.
     */
    @NotNull
    public static final DocumentType<Board> BOARD = DocumentType.of(QuestModule.ID, "board", Board.class);

    /**
     * The kind of the board's tile chunks; its keys are {@code tiles/<x>,<y>}.
     */
    @NotNull
    public static final PartKind<Tiles> TILES = PartKind.of("tiles", Tiles.class);

    /**
     * The current data version of the board, its head and its parts.
     */
    @NotNull
    public static final DataVersion CURRENT = new DataVersion(1);

    /**
     * Prevents instantiation; the class only holds constants.
     */
    private BoardParts() {
    }
}
