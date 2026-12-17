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

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import org.jetbrains.annotations.NotNull;

/**
 * Numbers as Tiled writes them into its files, and read back from them.
 *
 * <p>Tiled writes coordinates, sizes and factors with Qt's {@code QString::number(double)}, which formats like C's
 * {@code %g} with six significant digits: trailing zeros dropped, an exponent below {@code 1e-4} and from
 * {@code 1e6} on ({@code 1e+06}), {@code 94} for 94.0 and {@code 0.3} for 0.30. Six digits lose what a value holds
 * beyond them, such as the 8-digit positions of generated maps ({@code 5286.7984}), so Parison writes a number with
 * six digits only where they read back as exactly the same value, and with as many more as it takes otherwise
 * ({@code 5286.7984}, not {@code 5286.8}). Every text this class writes therefore stands for exactly one value: an
 * edit is never lost, and a kept text, which is bound to the text written for the value it was read with, is never
 * written for another value. A file that wrote a number another way keeps its text in the element's form.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TiledNumbers {

    /**
     * The significant digits Qt's default number format keeps.
     */
    private static final int PRECISION = 6;

    /**
     * The significant digits that tell every double from every other.
     */
    private static final int MAX_PRECISION = 17;

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private TiledNumbers() {
    }

    /**
     * Formats a number as Tiled writes it, with more digits only where six would change it.
     *
     * @param value the number, finite
     * @return the text, such as {@code 94}, {@code 0.3}, {@code -12.5}, {@code 1.23457e+06} or {@code 5286.7984}
     */
    @NotNull
    public static String format(final double value) {
        if (value == 0.0) {
            return Double.doubleToRawLongBits(value) == 0L ? "0" : "-0";
        }
        for (int precision = PRECISION; precision < MAX_PRECISION; precision++) {
            final String text = format(value, precision);
            if (Double.parseDouble(text) == value) {
                return text;
            }
        }
        return format(value, MAX_PRECISION);
    }

    /**
     * Formats a number like C's {@code %g}: the significant digits given, trailing zeros dropped, an exponent below
     * {@code 1e-4} and from {@code 1e<precision>} on.
     *
     * @param value     the number, finite and not zero
     * @param precision the significant digits
     * @return the text
     */
    @NotNull
    private static String format(final double value, final int precision) {
        final BigDecimal rounded = new BigDecimal(value).round(new MathContext(precision, RoundingMode.HALF_EVEN));
        final int exponent = rounded.precision() - rounded.scale() - 1;
        if (exponent < -4 || exponent >= precision) {
            final BigDecimal mantissa = rounded.movePointLeft(exponent).stripTrailingZeros();
            final String digits = mantissa.toPlainString();
            final int magnitude = Math.abs(exponent);
            return digits + "e" + (exponent < 0 ? '-' : '+') + (magnitude < 10 ? "0" : "") + magnitude;
        }
        return rounded.stripTrailingZeros().toPlainString();
    }

    /**
     * Formats a whole number.
     *
     * @param value the number
     * @return its decimal text
     */
    @NotNull
    public static String format(final long value) {
        return Long.toString(value);
    }

    /**
     * Reads a number Tiled wrote.
     *
     * @param text the text
     * @return the number
     * @throws NumberFormatException if the text is not a finite decimal number
     */
    public static double parseDouble(@NotNull final String text) {
        final String trimmed = text.strip();
        if (trimmed.isEmpty() || !isDecimal(trimmed)) {
            throw new NumberFormatException("\"" + text + "\" is not a number");
        }
        final double value = Double.parseDouble(trimmed);
        if (!Double.isFinite(value)) {
            throw new NumberFormatException("\"" + text + "\" is not a finite number");
        }
        return value;
    }

    /**
     * Reads a whole number Tiled wrote.
     *
     * @param text the text
     * @return the number
     * @throws NumberFormatException if the text is not a whole decimal number that fits an {@code int}
     */
    public static int parseInt(@NotNull final String text) {
        return Integer.parseInt(text.strip());
    }

    /**
     * Tells whether a text is a decimal number as Tiled and its readers accept it, without hexadecimal floats, the
     * suffixes {@code d} and {@code f}, infinity or NaN, which Java's parser alone would take.
     *
     * @param text the trimmed text
     * @return {@code true} if it consists of a sign, digits, a point and an exponent only
     */
    private static boolean isDecimal(@NotNull final String text) {
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (!(character >= '0' && character <= '9') && character != '.' && character != '-' && character != '+'
                    && character != 'e' && character != 'E') {
                return false;
            }
        }
        return true;
    }
}
