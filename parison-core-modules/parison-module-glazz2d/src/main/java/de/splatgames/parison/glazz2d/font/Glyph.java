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

package de.splatgames.parison.glazz2d.font;

/**
 * One glyph of a bitmap font, as a {@code char} line of a BMFont text file describes it: its size in the font's
 * image, where it is drawn relative to the pen, and how far the pen moves on.
 *
 * <p>Only {@link #advance()} decides how wide a text is; the other values are kept for a preview that draws the
 * glyphs. All values are in the font's pixels.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param codePoint the character the glyph draws
 * @param width     the width of the glyph's image
 * @param height    the height of the glyph's image
 * @param xOffset   how far right of the pen the image is drawn
 * @param yOffset   how far below the line's top the image is drawn
 * @param advance   how far the pen moves after the glyph, spacing included
 * @author Erik Pförtner
 * @since 0.2.0
 */
public record Glyph(int codePoint, int width, int height, int xOffset, int yOffset, int advance) {
}
