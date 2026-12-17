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
package de.splatgames.parison.glazz2d.collision;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.parison.glazz2d.world.XmlTree;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the collision bitfields: rasterizing a chunk's rectangles and the 1-bit PNG.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BitfieldsTest {

    @Test
    @DisplayName("the rectangles of the named layers make the pixels they touch solid, clipped to the chunk; tile "
            + "objects, polygons and ellipses do not")
    void rasterizesRectangles() {
        final XmlTree.Element chunk = XmlTree.parse("""
                <map width="2" height="2" tilewidth="8" tileheight="8">
                 <objectgroup name="Collision">
                  <object id="1" x="-2" y="0.5" width="3.5" height="1"/>
                  <object id="2" x="14" y="14" width="10" height="10"/>
                  <object id="3" gid="5" x="4" y="4" width="4" height="4"/>
                  <object id="4" x="8" y="8" width="2" height="2"><ellipse/></object>
                 </objectgroup>
                 <objectgroup name="POI">
                  <object id="5" x="0" y="8" width="1" height="1"/>
                 </objectgroup>
                </map>
                """.getBytes(StandardCharsets.UTF_8));

        final Bitfields field = Bitfields.of(chunk, Set.of("Collision"));

        assertThat(field.width()).isEqualTo(16);
        assertThat(field.height()).isEqualTo(16);
        assertThat(field.count()).isEqualTo(4 + 4);
        assertThat(field.solid(0, 0)).isTrue();
        assertThat(field.solid(1, 1)).isTrue();
        assertThat(field.solid(2, 0)).isFalse();
        assertThat(field.solid(15, 15)).isTrue();
        assertThat(field.solid(0, 8)).isFalse();
    }

    @Test
    @DisplayName("the PNG is 1-bit grayscale with filter 0, black for solid pixels, deflated at level 9")
    void writesThePng() {
        final Bitfields field = new Bitfields(8, 2);
        field.set(0, 0);
        field.set(7, 1);

        final byte[] png = field.png();

        assertThat(HexFormat.of().formatHex(png, 0, 33)).isEqualTo(
                "89504e470d0a1a0a0000000d49484452000000080000000201000000004defa040");
        assertThat(Bitfields.read(png).differences(field)).isZero();
        assertThat(field.differences(new Bitfields(8, 3))).isEqualTo(-1);
    }

    @Test
    @DisplayName("a row wider than 64 pixels and with padding bits reads back as written")
    void roundTripsWideFields() {
        final Bitfields field = new Bitfields(70, 3);
        field.fill(60, 0, 70, 1);
        field.fill(0, 2, 3, 3);

        final Bitfields read = Bitfields.read(field.png());

        assertThat(read.count()).isEqualTo(13);
        assertThat(read.differences(field)).isZero();
        final Bitfields sum = new Bitfields(70, 3);
        sum.addAll(read);
        assertThat(sum.differences(field)).isZero();
    }

    @Test
    @DisplayName("an image that is no 1-bit PNG, or a bitfield of no pixels, is refused")
    void refusesBadInput() {
        assertThatThrownBy(() -> Bitfields.read(new byte[] {1, 2, 3})).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Bitfields(0, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Bitfields(1 << 15, (1 << 13) + 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Bitfields(2, 2).addAll(new Bitfields(2, 3)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @FuzzTest(maxDuration = "20s")
    void readingFailsOnlyWithAMessage(@NotNull final byte[] data) {
        try {
            final Bitfields field = Bitfields.read(data);
            assertThat(Bitfields.read(field.png()).differences(field)).isZero();
        } catch (final IllegalArgumentException expected) {
            assertThat(expected.getMessage()).isNotBlank();
        }
    }
}
