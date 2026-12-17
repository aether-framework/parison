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

package de.splatgames.parison.map.tiled;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.tileset.Tileset;
import de.splatgames.parison.map.api.world.World;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests of what the readers keep beyond the model, and of how the writers use it once values change.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FormsTest {

    /**
     * A tileset written with an attribute order, a number text, an unknown attribute, an unknown element, a comment
     * and white space Tiled would not write.
     */
    @NotNull
    private static final String ODD = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tileset tilewidth="16" name="odd" version="1.10" tileheight="16" tilecount="1" columns="1" \
            spacing="0" tool="x">
               <properties>
              <property name="speed" type="float" value="0.30"/>
             </properties>
             <!-- note -->
             <editor zoom="2"><view/></editor>
            </tileset>""";

    @Test
    @DisplayName("order, number texts, defaults written, unknown attributes and elements and white space come back")
    void keepsWhatTheModelCannotSay() {
        assertThat(RoundTrip.check(new TsxFormat(Target.CURRENT), Tileset.empty(), bytes(ODD),
                FormatContext.empty())).isNull();
    }

    @Test
    @DisplayName("a value that changes is written in Tiled's form, and everything else stays as it was")
    void changedValuesTakeTiledsForm() {
        final Tileset read = read(ODD);
        final Property speed = read.properties().get(0).withValue("0.5");
        final Tileset changed = new Tileset(read.version(), read.tiledVersion(), "renamed", read.className(),
                read.tileWidth(), read.tileHeight(), 0, read.margin(), read.tileCount(), read.columns(),
                read.objectAlignment(), read.tileRenderSize(), read.fillMode(), read.backgroundColor(), read.image(),
                read.tileOffset(), read.grid(), List.of(speed), read.wangSets(), read.transformations(),
                read.tiles(), read.form(), read.file());

        assertThat(write(changed)).isEqualTo(ODD.replace("\"odd\"", "\"renamed\"").replace("0.30", "0.5"));
    }

    @Test
    @DisplayName("line endings, a byte order mark and a missing final line break come back")
    void keepsTheFileLayout() {
        final String text = "\uFEFF" + """
                <?xml version="1.0" encoding="UTF-8"?>
                <tileset version="1.10" name="a" tilewidth="8" tileheight="8" tilecount="0" columns="0">
                 <properties>
                  <property name="note">two
                lines</property>
                 </properties>
                </tileset>""".replace("\n", "\r\n");

        assertThat(RoundTrip.check(new TsxFormat(Target.CURRENT), Tileset.empty(), bytes(text),
                FormatContext.empty())).isNull();
    }

    @Test
    @DisplayName("a file with a document type declaration is refused, so its entities are never followed")
    void refusesEntities() {
        final DataResult<Tileset> read = new TsxFormat(Target.CURRENT).readNew(files("""
                <?xml version="1.0"?>
                <!DOCTYPE tileset [<!ENTITY secret SYSTEM "file:///etc/hostname">]>
                <tileset name="&secret;"/>
                """), Tileset.empty());

        assertThat(read.error()).hasValueSatisfying(error -> assertThat(error).startsWith("tileset.tsx: ")
                .contains("declares a document type"));
    }

    @Test
    @DisplayName("a file that is not the format's is refused with its file name")
    void refusesOtherFiles() {
        assertThat(new TsxFormat(Target.CURRENT).readNew(files("<map/>"), Tileset.empty()).error())
                .hasValueSatisfying(error -> assertThat(error).contains("<map>, not <tileset>"));
        assertThat(new TsxFormat(Target.CURRENT).readNew(files("<tileset tilewidth=\"x\"/>"), Tileset.empty())
                .error()).hasValueSatisfying(error -> assertThat(error).contains("tilewidth"));
        assertThat(new TsxFormat(Target.CURRENT).readNew(FileSet.empty(), Tileset.empty()).error())
                .hasValueSatisfying(error -> assertThat(error).contains("missing"));
        assertThat(new WorldFormat().readNew(FileSet.builder().add(WorldFormat.FILE, bytes("{\"maps\": 1}")).build(),
                World.empty()).error()).hasValueSatisfying(error -> assertThat(error).contains("not an array"));
    }

    @Test
    @DisplayName("a new tileset is written as Tiled writes one")
    void writesNewContentInTiledsForm() {
        assertThat(write(Tileset.empty())).isEqualTo("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<tileset version=\"1.10\" name=\"\" tilewidth=\"16\" tileheight=\"16\" tilecount=\"0\" "
                + "columns=\"0\"/>\n");
    }

    /**
     * Reads a tileset.
     *
     * @param text the file
     * @return the tileset
     */
    @NotNull
    private static Tileset read(@NotNull final String text) {
        return new TsxFormat(Target.CURRENT).readNew(files(text), Tileset.empty()).result().orElseThrow();
    }

    /**
     * Writes a tileset.
     *
     * @param tileset the tileset
     * @return the file as text
     */
    @NotNull
    private static String write(@NotNull final Tileset tileset) {
        return new String(Objects.requireNonNull(new TsxFormat(Target.CURRENT).write(tileset)
                .bytes(TsxFormat.FILE)), StandardCharsets.UTF_8);
    }

    /**
     * Returns the files of a TSX text.
     *
     * @param text the file
     * @return the file set
     */
    @NotNull
    private static FileSet files(@NotNull final String text) {
        return FileSet.builder().add(TsxFormat.FILE, bytes(text)).build();
    }

    /**
     * Returns the UTF-8 bytes of a text.
     *
     * @param text the text
     * @return the bytes
     */
    @NotNull
    private static byte[] bytes(@NotNull final String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
