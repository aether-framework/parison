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
package de.splatgames.parison.module.api.tool.internal;

import de.splatgames.parison.module.api.resource.ResourceDefinition;
import de.splatgames.parison.module.api.resource.ResourceRef;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Matches and builds the paths of a module's resources from their templates, the same way for the server and the
 * module test kit.
 *
 * <p>A template such as {@code glossaries/{glossary}.csv} is a path of segments of literal characters and variables.
 * A path matches when it has the same segments, every literal character is there as written, and every variable
 * stands for at least one character other than {@code /}. Paths are written in URI form: a variable's value is
 * percent-encoded as UTF-8 except for the unreserved characters {@code A-Z a-z 0-9 - . _ ~}, and decoded when matched,
 * so a value may hold any character, {@code /} included. Where a segment has several variables, the earlier ones take
 * as few characters as they can.
 *
 * <p>The class is internal to Parison and not for modules. It is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ResourceTemplates {

    /**
     * A variable of a template.
     */
    @NotNull
    private static final Pattern VARIABLE = Pattern.compile("\\{([a-z][a-z0-9_]{0,31})}");

    /**
     * The hexadecimal digits, upper case.
     */
    @NotNull
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private ResourceTemplates() {
    }

    /**
     * Matches a path against a template.
     *
     * @param ref  the resources, with the template
     * @param path the path below the module's address, in URI form, without a leading {@code /}
     * @return the decoded values of the template's variables by name, or empty if the path does not match or holds an
     *         invalid percent-encoding
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Optional<Map<String, String>> match(@NotNull final ResourceRef ref, @NotNull final String path) {
        Objects.requireNonNull(ref, "ref");
        Objects.requireNonNull(path, "path");
        final List<String> names = new ArrayList<>();
        final StringBuilder regex = new StringBuilder();
        final Matcher variable = VARIABLE.matcher(ref.uriTemplate());
        int at = 0;
        while (variable.find()) {
            regex.append(Pattern.quote(ref.uriTemplate().substring(at, variable.start()))).append("([^/]+?)");
            names.add(variable.group(1));
            at = variable.end();
        }
        regex.append(Pattern.quote(ref.uriTemplate().substring(at)));
        final Matcher matcher = Pattern.compile(regex.toString()).matcher(path);
        if (!matcher.matches()) {
            return Optional.empty();
        }
        final Map<String, String> values = new LinkedHashMap<>();
        for (int index = 0; index < names.size(); index++) {
            final String decoded = decode(matcher.group(index + 1));
            if (decoded == null) {
                return Optional.empty();
            }
            final String earlier = values.putIfAbsent(names.get(index), decoded);
            if (earlier != null && !earlier.equals(decoded)) {
                return Optional.empty();
            }
        }
        return Optional.of(Map.copyOf(values));
    }

    /**
     * Builds the path of one resource from its template.
     *
     * @param ref       the resources, with the template
     * @param variables the values of the template's variables by name, each at least one character
     * @return the path below the module's address, in URI form
     * @throws NullPointerException     if an argument or a value is {@code null}
     * @throws IllegalArgumentException if a variable of the template has no value or an empty one, or a value is
     *                                  given for a name the template does not have
     */
    @NotNull
    public static String expand(@NotNull final ResourceRef ref, @NotNull final Map<String, String> variables) {
        Objects.requireNonNull(ref, "ref");
        Objects.requireNonNull(variables, "variables");
        final List<String> names = ref.variables();
        for (final String name : variables.keySet()) {
            if (!names.contains(Objects.requireNonNull(name, "name"))) {
                throw new IllegalArgumentException("The template " + ref.uriTemplate() + " has no variable " + name
                        + "; it has " + names);
            }
        }
        final StringBuilder path = new StringBuilder();
        final Matcher variable = VARIABLE.matcher(ref.uriTemplate());
        int at = 0;
        while (variable.find()) {
            path.append(ref.uriTemplate(), at, variable.start());
            final String value = variables.get(variable.group(1));
            if (value == null || value.isEmpty()) {
                throw new IllegalArgumentException("The variable " + variable.group(1) + " of the template "
                        + ref.uriTemplate() + " needs a value of at least one character");
            }
            path.append(encode(value));
            at = variable.end();
        }
        return path.append(ref.uriTemplate().substring(at)).toString();
    }

    /**
     * Reports pairs of a module's resources whose templates can match the same path, since a read could not tell
     * which of them is meant.
     *
     * @param resources the module's checked resources
     * @param problems  receives one problem per pair
     * @throws NullPointerException if an argument is {@code null}
     */
    public static void checkDistinct(@NotNull final List<ResourceDefinition> resources,
                                     @NotNull final List<String> problems) {
        Objects.requireNonNull(resources, "resources");
        Objects.requireNonNull(problems, "problems");
        for (int first = 0; first < resources.size(); first++) {
            for (int second = first + 1; second < resources.size(); second++) {
                final ResourceRef one = resources.get(first).ref();
                final ResourceRef other = resources.get(second).ref();
                if (overlap(one.uriTemplate(), other.uriTemplate())) {
                    problems.add("The templates " + one.uriTemplate() + " of resource " + one.id() + " and "
                            + other.uriTemplate() + " of resource " + other.id() + " can match the same address; "
                            + "give each its own literal part, for example tables/{table}.csv and "
                            + "tables/{table}.json");
                }
            }
        }
    }

    /**
     * Tells whether two templates can match the same path.
     *
     * @param one   a template
     * @param other another template
     * @return {@code true} if some path matches both
     * @throws NullPointerException if an argument is {@code null}
     */
    public static boolean overlap(@NotNull final String one, @NotNull final String other) {
        final String[] left = Objects.requireNonNull(one, "one").split("/", -1);
        final String[] right = Objects.requireNonNull(other, "other").split("/", -1);
        if (left.length != right.length) {
            return false;
        }
        for (int index = 0; index < left.length; index++) {
            final List<Token> a = tokens(left[index]);
            final List<Token> b = tokens(right[index]);
            if (!intersect(a, b, 0, 0, new Boolean[a.size() + 1][b.size() + 1])) {
                return false;
            }
        }
        return true;
    }

    /**
     * Splits one segment of a template into tokens: literal characters, and for each variable one character of any
     * kind followed by any number more.
     *
     * @param segment the segment
     * @return the tokens
     */
    @NotNull
    private static List<Token> tokens(@NotNull final String segment) {
        final List<Token> tokens = new ArrayList<>();
        final Matcher variable = VARIABLE.matcher(segment);
        int at = 0;
        while (variable.find()) {
            for (final char character : segment.substring(at, variable.start()).toCharArray()) {
                tokens.add(new Token(character, false, false));
            }
            tokens.add(new Token('\0', true, false));
            tokens.add(new Token('\0', false, true));
            at = variable.end();
        }
        for (final char character : segment.substring(at).toCharArray()) {
            tokens.add(new Token(character, false, false));
        }
        return tokens;
    }

    /**
     * Tells whether two token lists, from given positions on, can match the same text.
     *
     * @param a     the first tokens
     * @param b     the second tokens
     * @param i     the position in {@code a}
     * @param j     the position in {@code b}
     * @param known the answers found so far
     * @return {@code true} if some text matches both rests
     */
    private static boolean intersect(@NotNull final List<Token> a,
                                     @NotNull final List<Token> b,
                                     final int i,
                                     final int j,
                                     @NotNull final Boolean[][] known) {
        if (known[i][j] != null) {
            return known[i][j];
        }
        final boolean result;
        if (i < a.size() && a.get(i).star()) {
            result = intersect(a, b, i + 1, j, known) || (j < b.size() && intersect(a, b, i, j + 1, known));
        } else if (j < b.size() && b.get(j).star()) {
            result = intersect(a, b, i, j + 1, known) || (i < a.size() && intersect(a, b, i + 1, j, known));
        } else if (i == a.size() || j == b.size()) {
            result = i == a.size() && j == b.size();
        } else {
            final Token left = a.get(i);
            final Token right = b.get(j);
            result = (left.any() || right.any() || left.character() == right.character())
                    && intersect(a, b, i + 1, j + 1, known);
        }
        known[i][j] = result;
        return result;
    }

    /**
     * Percent-encodes a value as UTF-8, keeping the unreserved characters.
     *
     * @param value the value
     * @return the encoded value
     */
    @NotNull
    private static String encode(@NotNull final String value) {
        final StringBuilder encoded = new StringBuilder();
        for (final byte octet : value.getBytes(StandardCharsets.UTF_8)) {
            final char character = (char) (octet & 0xFF);
            if ((character >= 'A' && character <= 'Z') || (character >= 'a' && character <= 'z')
                    || (character >= '0' && character <= '9') || character == '-' || character == '.'
                    || character == '_' || character == '~') {
                encoded.append(character);
            } else {
                encoded.append('%').append(HEX[(octet >> 4) & 0x0F]).append(HEX[octet & 0x0F]);
            }
        }
        return encoded.toString();
    }

    /**
     * Decodes a percent-encoded value.
     *
     * @param value the value in URI form
     * @return the decoded value, or {@code null} if an escape is incomplete or the bytes are not UTF-8
     */
    @Nullable
    private static String decode(@NotNull final String value) {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (int index = 0; index < value.length(); index++) {
            final char character = value.charAt(index);
            if (character == '%') {
                if (index + 2 >= value.length()) {
                    return null;
                }
                final int high = Character.digit(value.charAt(index + 1), 16);
                final int low = Character.digit(value.charAt(index + 2), 16);
                if (high < 0 || low < 0) {
                    return null;
                }
                bytes.write(high * 16 + low);
                index += 2;
            } else if (character > 0x7F) {
                return null;
            } else {
                bytes.write(character);
            }
        }
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes.toByteArray()))
                    .toString();
        } catch (final CharacterCodingException exception) {
            return null;
        }
    }

    /**
     * One token of a template segment.
     *
     * @param character the literal character, for a literal token
     * @param any       whether the token stands for exactly one character of any kind
     * @param star      whether the token stands for any number of characters of any kind
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Token(char character, boolean any, boolean star) {
    }
}
