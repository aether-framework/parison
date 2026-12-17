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

package de.splatgames.parison.examples.format;

import de.splatgames.parison.examples.tiles.Tileset;
import de.splatgames.parison.examples.tiles.TilesetModule;
import de.splatgames.parison.module.api.format.AssetInfo;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatFixture;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.testing.ModuleTester;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * Examples of how a module tests a format that writes and reads paths between files, with fake files at fake paths.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FormatFixtureExamples {

    /**
     * Prevents instantiation; the class only holds examples.
     */
    private FormatFixtureExamples() {
    }

    /**
     * Writes a tileset whose image lies in another folder and reads the written file back.
     *
     * @param tester  the tester of the example tile editor
     * @param tileset the tileset to write
     * @return the tileset read back
     * @throws AssertionError if the module's declaration has problems, or writing or reading fails
     */
    @NotNull
    public static Tileset roundTrip(@NotNull final ModuleTester tester, @NotNull final Tileset tileset) {
        // @start region="formatFixture"
        final AssetRef image = AssetRef.of(UUID.fromString("019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e9f"));
        final FormatFixture fixture = FormatFixture.in("Tilesets")
                .file(image, "Images/forest.png", AssetInfo.image("forest.png", "image/png", 1024, 256, 128))
                .build();
        final FileSet files = tester.export(TilesetModule.TILESET, "tsx", tileset, fixture.context());
        final Tileset read = tester.importFile(TilesetModule.TILESET, "Tilesets/forest.tsx",
                Objects.requireNonNull(files.bytes("tileset.tsx")), fixture.context());
        // @end
        return read;
    }
}
