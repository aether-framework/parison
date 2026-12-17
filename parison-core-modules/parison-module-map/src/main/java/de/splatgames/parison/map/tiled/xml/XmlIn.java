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

package de.splatgames.parison.map.tiled.xml;

import de.splatgames.parison.map.api.form.FileForm;
import de.splatgames.parison.map.api.form.KeptAttribute;
import de.splatgames.parison.map.api.form.KeptElement;
import de.splatgames.parison.map.api.form.KeptSpace;
import de.splatgames.parison.map.api.form.KeptText;
import de.splatgames.parison.map.api.form.SourceForm;
import de.splatgames.parison.map.tiled.TiledException;
import de.splatgames.parison.map.tiled.TiledNumbers;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Reads a Tiled XML file element by element, and records everything about how it is written that a typed record
 * cannot say: the order and text of attributes, attributes and elements the reader does not know, and white space.
 *
 * <p>The reader is a pull parser over the JDK's StAX, with document type declarations and external entities turned
 * off. A caller walks the tree with {@link Element#next()} and {@link Element#child()}, reads the attributes it knows,
 * and lets every child it does not know be kept with {@link Element#keep()}; {@link Element#form(List)} then compares
 * what the file wrote with what Tiled writes for the record read and keeps the difference.
 *
 * <p>A reader belongs to one file and one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XmlIn {

    /**
     * What Tiled writes before the root element.
     */
    @NotNull
    static final String DECLARATION = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n";

    /**
     * The deepest nesting of elements a file may have: Tiled's own files nest fewer than ten levels, and the readers
     * recurse into groups and class properties.
     */
    static final int MAX_DEPTH = 64;

    /**
     * Finds the encoding an XML declaration names.
     */
    @NotNull
    private static final Pattern ENCODING = Pattern.compile("encoding\\s*=\\s*([\"'])([^\"']*)\\1");

    /**
     * The StAX reader.
     */
    @NotNull
    private final XMLStreamReader reader;

    /**
     * The file's text, with its line breaks unified to {@code \n}.
     */
    @NotNull
    private final String text;

    /**
     * The file's line break.
     */
    @NotNull
    private final String newline;

    /**
     * The text before the root element, if it is not Tiled's declaration.
     */
    @NotNull
    private final Optional<String> declaration;

    /**
     * Whether the file starts with a byte order mark.
     */
    private final boolean byteOrderMark;

    /**
     * What follows the root element, in the order read: white space, comments and processing instructions.
     */
    @NotNull
    private final List<Tail> tail = new ArrayList<>();

    /**
     * The layout of the whole file, once {@link #finish()} has read its end.
     */
    @Nullable
    private FileForm file;

    /**
     * Opens a file's text.
     *
     * @param text the file as text, decoded from UTF-8
     * @throws TiledException if the file is not well-formed XML at its start, declares a document type, or declares
     *                        an encoding other than UTF-8
     */
    XmlIn(@NotNull final String text) {
        final boolean bom = text.startsWith("\uFEFF");
        final String body = bom ? text.substring(1) : text;
        final String newline = body.contains("\r\n") ? "\r\n" : "\n";
        final String unified = "\r\n".equals(newline) ? body.replace("\r\n", "\n") : body;
        final int root = rootStart(unified);
        if (unified.startsWith("<!DOCTYPE", root)) {
            throw new TiledException("The file declares a document type, which Tiled never writes; Parison reads no "
                    + "file that declares one");
        }
        final String prolog = unified.substring(0, root);
        final Matcher encoding = ENCODING.matcher(prolog);
        if (encoding.find() && !"UTF-8".equalsIgnoreCase(encoding.group(2))
                && !"UTF8".equalsIgnoreCase(encoding.group(2))) {
            throw new TiledException("The file declares the encoding " + encoding.group(2) + "; Tiled writes UTF-8, "
                    + "and Parison reads only UTF-8");
        }
        this.text = unified;
        this.newline = newline;
        this.declaration = DECLARATION.equals(prolog) ? Optional.empty() : Optional.of(prolog);
        this.byteOrderMark = bom;
        final XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLInputFactory.IS_COALESCING, true);
        factory.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, false);
        try {
            this.reader = factory.createXMLStreamReader(new StringReader(unified));
        } catch (final XMLStreamException | RuntimeException exception) {
            throw new TiledException("The file is not XML: " + exception.getMessage());
        }
    }

    /**
     * Returns the layout of the whole file, which is known once {@link #finish()} has read the file's end.
     *
     * @return the line ending, the text before and after the root, the byte order mark and the final line break
     * @throws IllegalStateException if the file's end was not read yet
     */
    @NotNull
    FileForm file() {
        if (this.file == null) {
            throw new IllegalStateException("The file's end has not been read");
        }
        return this.file;
    }

    /**
     * Moves to the root element.
     *
     * @param expected the root element's name
     * @return the root element
     * @throws TiledException if the file is not XML or its root has another name
     */
    @NotNull
    Element root(@NotNull final String expected) {
        try {
            while (this.reader.hasNext()) {
                if (this.reader.next() == XMLStreamConstants.START_ELEMENT) {
                    final String name = qualified(this.reader.getPrefix(), this.reader.getLocalName());
                    if (!expected.equals(name)) {
                        throw new TiledException("The root element is <" + name + ">, not <" + expected + ">");
                    }
                    return new Element(0);
                }
            }
        } catch (final XMLStreamException exception) {
            throw broken(exception);
        } catch (final TiledException exception) {
            throw exception;
        } catch (final RuntimeException exception) {
            throw brokenParser(exception);
        }
        throw new TiledException("The file has no <" + expected + "> element");
    }

    /**
     * Decodes a file's bytes as UTF-8, refusing bytes that are not.
     *
     * @param bytes the file
     * @return the text
     * @throws TiledException if the bytes are not UTF-8, or start with the byte order mark of UTF-16 or UTF-32
     */
    @NotNull
    public static String utf8(@NotNull final byte[] bytes) {
        if (bytes.length >= 2 && ((bytes[0] == (byte) 0xFE && bytes[1] == (byte) 0xFF)
                || (bytes[0] == (byte) 0xFF && bytes[1] == (byte) 0xFE))) {
            throw new TiledException("The file is UTF-16 or UTF-32; Tiled writes UTF-8, and Parison reads only UTF-8");
        }
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        } catch (final CharacterCodingException exception) {
            throw new TiledException("The file is not UTF-8: " + exception.getMessage());
        }
    }

    /**
     * Reads the rest of the file after the root element, so that anything but white space, comments and processing
     * instructions there is refused, and keeps that rest as the file's epilog.
     *
     * <p>The epilog is found from the end of the file, matching the comments and instructions the parser reported
     * one by one: the text alone cannot say where it starts, since an instruction may hold {@code <?} and
     * {@code >}.
     *
     * @throws TiledException if the rest is not well-formed
     */
    void finish() {
        try {
            while (this.reader.hasNext()) {
                switch (this.reader.next()) {
                    case XMLStreamConstants.COMMENT -> this.tail.add(new Tail(false, this.reader.getText(), ""));
                    case XMLStreamConstants.PROCESSING_INSTRUCTION -> this.tail.add(new Tail(true,
                            this.reader.getPITarget(), nonNull(this.reader.getPIData())));
                    case XMLStreamConstants.START_ELEMENT, XMLStreamConstants.END_ELEMENT -> this.tail.clear();
                    default -> {
                        // White space is matched by the text itself, and the document's end ends the loop.
                    }
                }
            }
        } catch (final XMLStreamException exception) {
            throw broken(exception);
        } catch (final RuntimeException exception) {
            throw brokenParser(exception);
        }
        final String epilog = this.text.substring(this.epilogStart());
        this.file = new FileForm(this.newline, this.declaration, this.byteOrderMark, "\n".equals(epilog), 1,
                epilog.isEmpty() || "\n".equals(epilog) ? Optional.empty() : Optional.of(epilog));
    }

    /**
     * Finds where the text after the root element starts, matching the comments and instructions read after it from
     * the file's end. The parser reports a carriage return as a line feed, so the text is compared with its carriage
     * returns read as line feeds, which keeps every index.
     *
     * @return the index after the root element's last {@code >}
     * @throws TiledException if the text does not end with what the parser read, which a well-formed file always does
     */
    private int epilogStart() {
        final String plain = this.text.replace('\r', '\n');
        int end = skipSpace(plain, plain.length());
        for (int index = this.tail.size() - 1; index >= 0; index--) {
            final Tail part = this.tail.get(index);
            if (part.instruction()) {
                final String close = part.data() + "?>";
                if (!plain.startsWith(close, end - close.length())) {
                    throw lostTail();
                }
                end = skipSpace(plain, end - close.length());
                final String open = "<?" + part.text();
                if (!plain.startsWith(open, end - open.length())) {
                    throw lostTail();
                }
                end -= open.length();
            } else {
                final String comment = "<!--" + part.text() + "-->";
                if (!plain.startsWith(comment, end - comment.length())) {
                    throw lostTail();
                }
                end -= comment.length();
            }
            end = skipSpace(plain, end);
        }
        return end;
    }

    /**
     * Moves back over white space.
     *
     * @param text the text
     * @param end  the index to move back from
     * @return the index after the last character before {@code end} that is not white space
     */
    private static int skipSpace(@NotNull final String text, final int end) {
        int at = end;
        while (at > 0 && (text.charAt(at - 1) == ' ' || text.charAt(at - 1) == '\n'
                || text.charAt(at - 1) == '\t')) {
            at--;
        }
        return at;
    }

    /**
     * Returns the failure of a file whose end does not match what the parser read after the root element.
     *
     * @return the exception to throw
     */
    @NotNull
    private static TiledException lostTail() {
        return new TiledException("The text after the root element could not be kept as it was written");
    }

    /**
     * Returns a text, or an empty one for {@code null}.
     *
     * @param text the text
     * @return the text, never {@code null}
     */
    @NotNull
    private static String nonNull(@Nullable final String text) {
        return text == null ? "" : text;
    }

    /**
     * Finds where the root element starts, past the declaration, comments and white space.
     *
     * @param text the file
     * @return the index of the root's {@code <}
     */
    private static int rootStart(@NotNull final String text) {
        int index = 0;
        while (index < text.length()) {
            final int open = text.indexOf('<', index);
            if (open < 0) {
                return text.length();
            }
            if (text.startsWith("<?", open)) {
                final int close = text.indexOf("?>", open);
                index = close < 0 ? text.length() : close + 2;
            } else if (text.startsWith("<!--", open)) {
                final int close = text.indexOf("-->", open + 4);
                index = close < 0 ? text.length() : close + 3;
            } else {
                return open;
            }
        }
        return text.length();
    }

    /**
     * Turns a parser failure into the reader's exception.
     *
     * @param exception the failure
     * @return the exception to throw
     */
    @NotNull
    private static TiledException broken(@NotNull final XMLStreamException exception) {
        return new TiledException("The file is not well-formed XML: " + exception.getMessage());
    }

    /**
     * Turns a failure the JDK's parser throws unchecked, as it does for some malformed declarations, into the reader's
     * exception.
     *
     * @param exception the failure
     * @return the exception to throw
     */
    @NotNull
    private static TiledException brokenParser(@NotNull final RuntimeException exception) {
        return new TiledException("The file is not well-formed XML (" + exception.getClass().getSimpleName() + ")");
    }

    /**
     * Escapes a text for an attribute value, as Tiled's writer does.
     *
     * @param text the text
     * @return the escaped text
     */
    @NotNull
    static String escapeAttribute(@NotNull final String text) {
        final StringBuilder escaped = new StringBuilder(text.length() + 8);
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            switch (character) {
                case '&' -> escaped.append("&amp;");
                case '<' -> escaped.append("&lt;");
                case '>' -> escaped.append("&gt;");
                case '"' -> escaped.append("&quot;");
                case '\n' -> escaped.append("&#10;");
                case '\r' -> escaped.append("&#13;");
                case '\t' -> escaped.append("&#9;");
                default -> escaped.append(character);
            }
        }
        return escaped.toString();
    }

    /**
     * Escapes a text for character data, as Tiled's writer does.
     *
     * @param text the text
     * @return the escaped text
     */
    @NotNull
    static String escapeText(@NotNull final String text) {
        final StringBuilder escaped = new StringBuilder(text.length() + 8);
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            switch (character) {
                case '&' -> escaped.append("&amp;");
                case '<' -> escaped.append("&lt;");
                case '>' -> escaped.append("&gt;");
                case '\r' -> escaped.append("&#13;");
                default -> escaped.append(character);
            }
        }
        return escaped.toString();
    }

    /**
     * One element being read: its attributes, and its children as the caller walks them.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class Element {

        /**
         * The element's name.
         */
        @NotNull
        private final String name;

        /**
         * The element's depth, 0 for the root.
         */
        private final int depth;

        /**
         * The attribute names, in the order written.
         */
        @NotNull
        private final List<String> names = new ArrayList<>();

        /**
         * The attribute values, unescaped, in the order written.
         */
        @NotNull
        private final List<String> values = new ArrayList<>();

        /**
         * The names of the attributes the caller read.
         */
        @NotNull
        private final Set<String> used = new HashSet<>();

        /**
         * The text before each child and, last, before the end tag.
         */
        @NotNull
        private final List<String> segments = new ArrayList<>();

        /**
         * The text since the last child.
         */
        @NotNull
        private final StringBuilder current = new StringBuilder();

        /**
         * The children kept as text.
         */
        @NotNull
        private final List<KeptElement> kept = new ArrayList<>();

        /**
         * The children seen, known and kept.
         */
        private int children;

        /**
         * Whether the end tag was read.
         */
        private boolean closed;

        /**
         * Whether the reader stands on a child's start tag that was neither opened nor kept.
         */
        private boolean pending;

        /**
         * The index of the {@code <properties>} child, or -1 if there is none.
         */
        private int propertiesAt = -1;

        /**
         * The index at which Tiled writes the {@code <properties>} child.
         */
        private int expectedProperties;

        /**
         * The child opened last, if it may not be closed yet.
         */
        @Nullable
        private Element open;

        /**
         * Reads the start tag the reader stands on.
         *
         * @param depth the element's depth
         */
        private Element(final int depth) {
            if (depth > MAX_DEPTH) {
                throw new TiledException("The file nests elements deeper than " + MAX_DEPTH + " levels");
            }
            this.name = qualified(XmlIn.this.reader.getPrefix(), XmlIn.this.reader.getLocalName());
            this.depth = depth;
            for (int index = 0; index < XmlIn.this.reader.getAttributeCount(); index++) {
                this.names.add(qualified(XmlIn.this.reader.getAttributePrefix(index),
                        XmlIn.this.reader.getAttributeLocalName(index)));
                this.values.add(XmlIn.this.reader.getAttributeValue(index));
            }
        }

        /**
         * Returns the element's name.
         *
         * @return the name
         */
        @NotNull
        String name() {
            return this.name;
        }

        /**
         * Returns an attribute's text and marks it read.
         *
         * @param attribute the attribute's name
         * @return the text, or {@code null} if the element has no such attribute
         */
        @Nullable
        String raw(@NotNull final String attribute) {
            final int index = this.names.indexOf(attribute);
            if (index < 0) {
                return null;
            }
            this.used.add(attribute);
            return this.values.get(index);
        }

        /**
         * Reads a text attribute.
         *
         * @param attribute the attribute's name
         * @param fallback  the value of a missing attribute
         * @return the text
         */
        @NotNull
        String string(@NotNull final String attribute, @NotNull final String fallback) {
            final String raw = this.raw(attribute);
            return raw == null ? fallback : raw;
        }

        /**
         * Reads an optional text attribute.
         *
         * @param attribute the attribute's name
         * @return the text, or empty if the element has no such attribute
         */
        @NotNull
        Optional<String> optional(@NotNull final String attribute) {
            return Optional.ofNullable(this.raw(attribute));
        }

        /**
         * Reads a whole number attribute.
         *
         * @param attribute the attribute's name
         * @param fallback  the value of a missing attribute
         * @return the number
         * @throws TiledException if the text is not a whole number
         */
        int integer(@NotNull final String attribute, final int fallback) {
            final String raw = this.raw(attribute);
            if (raw == null) {
                return fallback;
            }
            try {
                return TiledNumbers.parseInt(raw);
            } catch (final NumberFormatException exception) {
                throw this.problem(attribute, "\"" + raw + "\" is not a whole number");
            }
        }

        /**
         * Reads an unsigned 32-bit number attribute, such as a gid.
         *
         * @param attribute the attribute's name
         * @param fallback  the value of a missing attribute
         * @return the number
         * @throws TiledException if the text is not a whole number from 0 to 4294967295
         */
        long unsigned(@NotNull final String attribute, final long fallback) {
            final String raw = this.raw(attribute);
            if (raw == null) {
                return fallback;
            }
            try {
                final long value = Long.parseLong(raw.strip());
                if (value < 0 || value > 0xFFFF_FFFFL) {
                    throw new NumberFormatException(raw);
                }
                return value;
            } catch (final NumberFormatException exception) {
                throw this.problem(attribute, "\"" + raw + "\" is not an unsigned 32-bit number");
            }
        }

        /**
         * Reads a number attribute.
         *
         * @param attribute the attribute's name
         * @param fallback  the value of a missing attribute
         * @return the number
         * @throws TiledException if the text is not a finite number
         */
        double number(@NotNull final String attribute, final double fallback) {
            final String raw = this.raw(attribute);
            if (raw == null) {
                return fallback;
            }
            try {
                return TiledNumbers.parseDouble(raw);
            } catch (final NumberFormatException exception) {
                throw this.problem(attribute, "\"" + raw + "\" is not a number");
            }
        }

        /**
         * Reads a flag attribute, which Tiled writes as {@code 1} or {@code 0}.
         *
         * @param attribute the attribute's name
         * @param fallback  the value of a missing attribute
         * @return the flag
         * @throws TiledException if the text is no flag
         */
        boolean flag(@NotNull final String attribute, final boolean fallback) {
            final String raw = this.raw(attribute);
            if (raw == null) {
                return fallback;
            }
            return switch (raw.strip()) {
                case "1", "true" -> true;
                case "0", "false" -> false;
                default -> throw this.problem(attribute, "\"" + raw + "\" is neither 1 nor 0");
            };
        }

        /**
         * Returns the failure of one attribute.
         *
         * @param attribute the attribute's name
         * @param problem   what is wrong
         * @return the exception to throw
         */
        @NotNull
        TiledException problem(@NotNull final String attribute, @NotNull final String problem) {
            return new TiledException("<" + this.name + "> " + attribute + ": " + problem);
        }

        /**
         * Moves to the next child element, or to the end tag.
         *
         * <p>A child opened with {@link #child()} and not read to its end is read to its end first, and a child that
         * was neither opened nor kept is kept.
         *
         * @return {@code true} if the reader stands on a child's start tag; {@code false} at the end tag
         * @throws TiledException if the file is not well-formed
         */
        boolean next() {
            if (this.closed) {
                return false;
            }
            if (this.open != null) {
                this.open.close();
                if ("properties".equals(this.open.name) && this.open.children == 0) {
                    this.forgetChild();
                }
                this.open = null;
            }
            if (this.pending) {
                this.keep();
            }
            try {
                while (true) {
                    final int event = XmlIn.this.reader.next();
                    switch (event) {
                        case XMLStreamConstants.CHARACTERS, XMLStreamConstants.SPACE, XMLStreamConstants.CDATA ->
                                this.current.append(XmlIn.this.reader.getText());
                        case XMLStreamConstants.COMMENT -> this.keepText("<!--" + XmlIn.this.reader.getText() + "-->");
                        case XMLStreamConstants.PROCESSING_INSTRUCTION -> this.keepText("<?"
                                + XmlIn.this.reader.getPITarget() + piData(XmlIn.this.reader.getPIData()) + "?>");
                        case XMLStreamConstants.START_ELEMENT -> {
                            this.segments.add(this.current.toString());
                            this.current.setLength(0);
                            this.pending = true;
                            return true;
                        }
                        case XMLStreamConstants.END_ELEMENT -> {
                            this.segments.add(this.current.toString());
                            this.current.setLength(0);
                            this.closed = true;
                            return false;
                        }
                        default -> {
                            // Entity references and the document's end do not occur inside an element.
                        }
                    }
                }
            } catch (final XMLStreamException exception) {
                throw broken(exception);
            } catch (final TiledException exception) {
                throw exception;
            } catch (final RuntimeException exception) {
                throw brokenParser(exception);
            }
        }

        /**
         * Forgets the child read last, an empty {@code <properties>}: the record has no properties, so nothing is
         * written in its place, and the form must describe the children that are. The white space before it goes with
         * it; text that is not white space stays, to be refused with the element's other text.
         */
        private void forgetChild() {
            this.children--;
            if (this.propertiesAt == this.children) {
                this.propertiesAt = -1;
            }
            final String before = this.segments.removeLast();
            if (!before.isBlank()) {
                this.current.insert(0, before);
            }
        }

        /**
         * Returns the name of the child the reader stands on.
         *
         * @return the name
         */
        @NotNull
        String childName() {
            return qualified(XmlIn.this.reader.getPrefix(), XmlIn.this.reader.getLocalName());
        }

        /**
         * Opens the child the reader stands on.
         *
         * @return the child, which the caller reads to its end or leaves to {@link #next()}
         */
        @NotNull
        Element child() {
            this.pending = false;
            if (this.propertiesAt < 0 && "properties".equals(this.childName())) {
                this.propertiesAt = this.children;
            }
            this.children++;
            final Element child = new Element(this.depth + 1);
            this.open = child;
            return child;
        }

        /**
         * Keeps the child the reader stands on as XML text, at its place among the children.
         *
         * @throws TiledException if the file is not well-formed
         */
        void keep() {
            this.pending = false;
            final StringBuilder xml = new StringBuilder();
            try {
                copyElement(xml);
            } catch (final XMLStreamException exception) {
                throw broken(exception);
            } catch (final TiledException exception) {
                throw exception;
            } catch (final RuntimeException exception) {
                throw brokenParser(exception);
            }
            this.kept.add(new KeptElement(this.children, xml.toString()));
            this.children++;
        }

        /**
         * Says how many children Tiled writes before the element's {@code <properties>}, 0 unless set.
         *
         * @param index the index Tiled writes the properties at
         */
        void expectProperties(final int index) {
            this.expectedProperties = index;
        }

        /**
         * Reads the element to its end and refuses it if it held anything kept: an element the reader did not take,
         * a comment or a processing instruction. It serves an element whose record has no form to keep them in.
         *
         * @throws TiledException if the element held something it would lose
         */
        void refuseKept() {
            this.close();
            if (!this.kept.isEmpty()) {
                throw new TiledException("<" + this.name + "> holds " + abbreviate(this.kept.getFirst().xml())
                        + ", which Parison has no place to keep there");
            }
        }

        /**
         * Reads the element to its end, keeping every child not read.
         */
        void close() {
            while (this.next()) {
                this.keep();
            }
        }

        /**
         * Reads the element to its end and returns its text, for an element that holds text rather than children.
         *
         * @return the text between the tags, unescaped
         * @throws TiledException if the element has child elements
         */
        @NotNull
        String text() {
            this.close();
            if (this.children > 0) {
                throw new TiledException("<" + this.name + "> holds elements where text is expected");
            }
            return String.join("", this.segments);
        }

        /**
         * Returns the form of the element, closing it first: how the file wrote it, where that differs from Tiled's
         * way of writing the record read from it.
         *
         * @param canonical the attributes Tiled writes for the record read, in Tiled's order
         * @return the form, or empty if the file wrote the element as Tiled does
         * @throws TiledException if the element holds text where Tiled writes only white space
         */
        @NotNull
        Optional<SourceForm> form(@NotNull final List<Attr> canonical) {
            this.close();
            return this.formOf(canonical, true);
        }

        /**
         * Returns the form of an element that holds text, which is read with {@link #text()}.
         *
         * @param canonical the attributes Tiled writes for the record read, in Tiled's order
         * @return the form of the attributes, or empty if the file wrote them as Tiled does
         */
        @NotNull
        Optional<SourceForm> textForm(@NotNull final List<Attr> canonical) {
            this.close();
            return this.formOf(canonical, false);
        }

        /**
         * Returns the form of an element whose children the record does not write back, such as the empty members of
         * a class property: the white space between them is checked to be white space and then left to Tiled's form,
         * since it would stand around children that are no longer there.
         *
         * @param canonical the attributes Tiled writes for the record read, in Tiled's order
         * @return the form of the attributes, or empty if the file wrote them as Tiled does
         * @throws TiledException if text other than white space stands between the children
         */
        @NotNull
        Optional<SourceForm> bareForm(@NotNull final List<Attr> canonical) {
            this.close();
            this.spaces();
            return this.formOf(canonical, false);
        }

        /**
         * Builds the form.
         *
         * @param canonical the attributes Tiled writes
         * @param spaces    whether the text between children is white space to compare with Tiled's
         * @return the form, or empty
         */
        @NotNull
        private Optional<SourceForm> formOf(@NotNull final List<Attr> canonical, final boolean spaces) {
            final Set<String> known = new HashSet<>();
            final List<String> written = new ArrayList<>();
            for (final Attr attr : canonical) {
                known.add(attr.name());
                if (!attr.omit()) {
                    written.add(attr.name());
                }
            }
            final List<KeptAttribute> unknown = new ArrayList<>();
            final List<String> fileKnown = new ArrayList<>();
            for (int index = 0; index < this.names.size(); index++) {
                final String attribute = this.names.get(index);
                if (this.used.contains(attribute) && known.contains(attribute)) {
                    fileKnown.add(attribute);
                } else {
                    unknown.add(new KeptAttribute(attribute, this.values.get(index)));
                }
            }
            final List<String> order = unknown.isEmpty() && fileKnown.equals(written) ? List.of()
                    : List.copyOf(this.names);
            final List<KeptText> texts = new ArrayList<>();
            for (final Attr attr : canonical) {
                final int index = this.names.indexOf(attr.name());
                if (index >= 0 && fileKnown.contains(attr.name())
                        && (!this.values.get(index).equals(attr.text()) || attr.omit())) {
                    texts.add(new KeptText(attr.name(), this.values.get(index), attr.text()));
                } else if (!order.isEmpty() && !attr.omit() && !fileKnown.contains(attr.name())) {
                    texts.add(new KeptText(attr.name(), "", attr.text()));
                }
            }
            return SourceForm.of(order, texts, unknown, this.kept, spaces ? this.spaces() : List.of(),
                    this.propertiesAt >= 0 && this.propertiesAt != this.expectedProperties
                            ? Optional.of(this.propertiesAt) : Optional.empty());
        }

        /**
         * Compares the white space between children with Tiled's.
         *
         * @return the white space that differs
         * @throws TiledException if text other than white space stands between children
         */
        @NotNull
        private List<KeptSpace> spaces() {
            final List<KeptSpace> spaces = new ArrayList<>();
            final String inner = "\n" + " ".repeat(this.depth + 1);
            for (int index = 0; index < this.segments.size(); index++) {
                final String segment = this.segments.get(index);
                final boolean end = index == this.segments.size() - 1;
                final String expected = end ? (this.children > 0 ? "\n" + " ".repeat(this.depth) : "") : inner;
                if (!segment.isBlank()) {
                    throw new TiledException("<" + this.name + "> holds the text \"" + abbreviate(segment)
                            + "\" where only elements are expected");
                }
                if (!segment.equals(expected)) {
                    spaces.add(new KeptSpace(index, segment));
                }
            }
            return spaces;
        }

        /**
         * Keeps a comment or processing instruction at its place among the children.
         *
         * @param xml the node as XML text
         */
        private void keepText(@NotNull final String xml) {
            this.segments.add(this.current.toString());
            this.current.setLength(0);
            this.kept.add(new KeptElement(this.children, xml));
            this.children++;
        }

        /**
         * Copies the element the reader stands on, with everything inside, as XML text.
         *
         * @param xml the text to append to
         * @throws XMLStreamException if the file is not well-formed
         */
        private void copyElement(@NotNull final StringBuilder xml) throws XMLStreamException {
            final XMLStreamReader stream = XmlIn.this.reader;
            int level = 0;
            boolean startOpen = false;
            while (true) {
                final int event = level == 0 && !startOpen ? XMLStreamConstants.START_ELEMENT : stream.next();
                switch (event) {
                    case XMLStreamConstants.START_ELEMENT -> {
                        if (startOpen) {
                            xml.append('>');
                        }
                        xml.append('<').append(qualified(stream.getPrefix(), stream.getLocalName()));
                        for (int index = 0; index < stream.getAttributeCount(); index++) {
                            xml.append(' ').append(qualified(stream.getAttributePrefix(index),
                                    stream.getAttributeLocalName(index))).append("=\"")
                                    .append(escapeAttribute(stream.getAttributeValue(index))).append('"');
                        }
                        startOpen = true;
                        level++;
                        if (this.depth + level > MAX_DEPTH) {
                            throw new TiledException("The file nests elements deeper than " + MAX_DEPTH + " levels");
                        }
                    }
                    case XMLStreamConstants.CHARACTERS, XMLStreamConstants.SPACE, XMLStreamConstants.CDATA -> {
                        if (startOpen) {
                            xml.append('>');
                            startOpen = false;
                        }
                        xml.append(escapeText(stream.getText()));
                    }
                    case XMLStreamConstants.COMMENT -> {
                        if (startOpen) {
                            xml.append('>');
                            startOpen = false;
                        }
                        xml.append("<!--").append(stream.getText()).append("-->");
                    }
                    case XMLStreamConstants.PROCESSING_INSTRUCTION -> {
                        if (startOpen) {
                            xml.append('>');
                            startOpen = false;
                        }
                        xml.append("<?").append(stream.getPITarget()).append(piData(stream.getPIData())).append("?>");
                    }
                    case XMLStreamConstants.END_ELEMENT -> {
                        if (startOpen) {
                            xml.append("/>");
                            startOpen = false;
                        } else {
                            xml.append("</").append(qualified(stream.getPrefix(), stream.getLocalName())).append('>');
                        }
                        level--;
                        if (level == 0) {
                            return;
                        }
                    }
                    default -> {
                        // Nothing else occurs inside an element.
                    }
                }
            }
        }
    }

    /**
     * Returns a name with its prefix.
     *
     * @param prefix the prefix, possibly empty or {@code null}
     * @param local  the local name
     * @return {@code prefix:local}, or the local name alone
     */
    @NotNull
    private static String qualified(@Nullable final String prefix, @NotNull final String local) {
        return prefix == null || prefix.isEmpty() ? local : prefix + ":" + local;
    }

    /**
     * Returns the data of a processing instruction with the space before it.
     *
     * @param data the data, possibly {@code null}
     * @return the data after a space, or nothing
     */
    @NotNull
    private static String piData(@Nullable final String data) {
        return data == null || data.isEmpty() ? "" : " " + data;
    }

    /**
     * One comment or processing instruction after the root element.
     *
     * @param instruction whether it is a processing instruction rather than a comment
     * @param text        a comment's text, or an instruction's target
     * @param data        an instruction's data, empty for a comment
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Tail(boolean instruction, @NotNull String text, @NotNull String data) {
    }

    /**
     * Shortens a text for a message.
     *
     * @param text the text
     * @return at most 40 characters of it
     */
    @NotNull
    private static String abbreviate(@NotNull final String text) {
        final String trimmed = text.strip();
        return trimmed.length() <= 40 ? trimmed : trimmed.substring(0, 40) + "...";
    }
}
