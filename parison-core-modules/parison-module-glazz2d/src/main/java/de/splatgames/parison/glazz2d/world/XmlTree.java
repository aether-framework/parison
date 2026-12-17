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
package de.splatgames.parison.glazz2d.world;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.xml.XMLConstants;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A small XML tree with the semantics of an element tree as the world's chunk files are written: elements with their
 * attributes in file order and the text before their first child, nothing else.
 *
 * <p>The chunk files of a Glazz2D world have always been written from such a tree: a parser that keeps attribute order
 * and drops comments, processing instructions and the text after an element, and a writer that indents by one space
 * per level and escapes the same four characters in attributes and in text. Writing the chunks the same way is what
 * keeps them byte for byte what the engine's pipeline expects. A text that is only white space counts as no text; the
 * white space is that of Python's {@code str.strip}, which includes the no-break and the ideographic space.
 *
 * <p>Elements are mutable and confined to the thread that builds them; {@link #parse(byte[])} and
 * {@link #write(Element)} are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XmlTree {

    /**
     * The deepest nesting {@link #parse(byte[])} accepts, whatever the parser's own limit.
     */
    static final int MAX_DEPTH = 64;

    /**
     * The declaration every written file starts with.
     */
    @NotNull
    private static final String DECLARATION = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>";

    /**
     * Not instantiated.
     */
    private XmlTree() {
    }

    /**
     * Reads a file into a tree.
     *
     * <p>Document type declarations and external entities are refused. Character references and the five predefined
     * entities are decoded; attribute values are normalized as XML prescribes, so a line break written literally in
     * an attribute becomes a space.
     *
     * @param bytes the file, UTF-8
     * @return the root element
     * @throws NullPointerException if {@code bytes} is {@code null}
     * @throws IllegalArgumentException if the file is not well-formed, declares a document type or nests deeper than
     *                                  {@value #MAX_DEPTH} levels
     */
    @NotNull
    public static Element parse(@NotNull final byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        final XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, false);
        factory.setProperty(XMLInputFactory.IS_COALESCING, true);
        try {
            factory.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        } catch (final IllegalArgumentException ignored) {
            // A parser without the property reads no external document type anyway: SUPPORT_DTD is off.
        }
        final Deque<Element> open = new ArrayDeque<>();
        final Deque<StringBuilder> texts = new ArrayDeque<>();
        Element root = null;
        try {
            final XMLStreamReader reader = factory.createXMLStreamReader(new ByteArrayInputStream(bytes), "UTF-8");
            try {
                while (reader.hasNext()) {
                    final int event = reader.next();
                    switch (event) {
                        case XMLStreamConstants.DTD -> throw new IllegalArgumentException(
                                "The file declares a document type, which a map file never does");
                        case XMLStreamConstants.START_ELEMENT -> {
                            if (open.size() >= MAX_DEPTH) {
                                throw new IllegalArgumentException("The file nests deeper than " + MAX_DEPTH
                                        + " levels");
                            }
                            final Element element = new Element(reader.getLocalName());
                            for (int index = 0; index < reader.getAttributeCount(); index++) {
                                element.attributes.put(reader.getAttributeLocalName(index),
                                        reader.getAttributeValue(index));
                            }
                            final Element parent = open.peek();
                            if (parent == null) {
                                root = element;
                            } else {
                                closeText(parent, texts.peek());
                                parent.children.add(element);
                            }
                            open.push(element);
                            texts.push(new StringBuilder());
                        }
                        case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA, XMLStreamConstants.SPACE -> {
                            final StringBuilder text = texts.peek();
                            if (text != null) {
                                text.append(reader.getText());
                            }
                        }
                        case XMLStreamConstants.END_ELEMENT -> {
                            closeText(Objects.requireNonNull(open.pop(), "element"), texts.pop());
                        }
                        default -> {
                            // Comments, processing instructions and the document's end carry nothing kept.
                        }
                    }
                }
            } finally {
                reader.close();
            }
        } catch (final XMLStreamException | RuntimeException exception) {
            if (exception instanceof IllegalArgumentException argument) {
                throw argument;
            }
            throw new IllegalArgumentException("The file is not well-formed XML: " + exception.getMessage(),
                    exception);
        }
        if (root == null) {
            throw new IllegalArgumentException("The file has no root element");
        }
        return root;
    }

    /**
     * Writes a tree as the chunk files are written: the XML declaration, one element per line indented by one space
     * per level, attributes in their order, and a final line break.
     *
     * <p>An element without children and without text closes itself; one with text but no children writes the text
     * between its tags, line breaks included; one with children writes its children and drops its text, as the tree
     * the files were written from did.
     *
     * @param root the root element
     * @return the file, UTF-8
     * @throws NullPointerException if {@code root} is {@code null}
     */
    @NotNull
    static byte[] write(@NotNull final Element root) {
        Objects.requireNonNull(root, "root");
        final StringBuilder out = new StringBuilder(1 << 16);
        out.append(DECLARATION);
        write(root, 0, out);
        out.append('\n');
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Escapes the four characters the writer escapes, in attributes and in text alike.
     *
     * @param value the text
     * @return the escaped text
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    static String escape(@NotNull final String value) {
        final StringBuilder out = new StringBuilder(value.length() + 8);
        for (int index = 0; index < value.length(); index++) {
            final char character = value.charAt(index);
            switch (character) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                default -> out.append(character);
            }
        }
        return out.toString();
    }

    /**
     * Tells whether a text holds anything but white space, as Python's {@code str.strip} sees white space.
     *
     * @param text the text
     * @return {@code true} if a character is not white space
     */
    @Contract(pure = true)
    public static boolean hasContent(@Nullable final String text) {
        if (text == null) {
            return false;
        }
        for (int index = 0; index < text.length(); index++) {
            if (!isSpace(text.charAt(index))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tells whether a character is white space for Python's {@code str.isspace}.
     *
     * @param character the character
     * @return {@code true} for the white space Python strips
     */
    @Contract(pure = true)
    private static boolean isSpace(final char character) {
        return switch (character) {
            case '\t', '\n', 0x0b, '\f', '\r', 0x1c, 0x1d, 0x1e, 0x1f, ' ', 0x85, 0xa0, 0x1680, 0x2028, 0x2029, 0x202f,
                 0x205f, 0x3000 -> true;
            default -> character >= 0x2000 && character <= 0x200a;
        };
    }

    /**
     * Ends the text of an element at its first child or its end tag.
     *
     * @param element the element
     * @param text    the characters read since its start tag, or {@code null}
     */
    private static void closeText(@NotNull final Element element, @Nullable final StringBuilder text) {
        if (element.children.isEmpty() && element.text == null && text != null && !text.isEmpty()) {
            element.text = text.toString();
        }
        if (text != null) {
            text.setLength(0);
        }
    }

    /**
     * Writes one element and its children.
     *
     * @param element the element
     * @param depth   its depth, the root at 0
     * @param out     the text written so far
     */
    private static void write(@NotNull final Element element, final int depth, @NotNull final StringBuilder out) {
        out.append('\n');
        out.repeat(' ', depth);
        out.append('<').append(element.tag);
        for (final Map.Entry<String, String> attribute : element.attributes.entrySet()) {
            out.append(' ').append(attribute.getKey()).append("=\"").append(escape(attribute.getValue())).append('"');
        }
        final boolean text = hasContent(element.text);
        if (element.children.isEmpty() && !text) {
            out.append("/>");
        } else if (element.children.isEmpty()) {
            out.append('>').append(escape(Objects.requireNonNull(element.text, "text"))).append("</")
                    .append(element.tag).append('>');
        } else {
            out.append('>');
            for (final Element child : element.children) {
                write(child, depth + 1, out);
            }
            out.append('\n');
            out.repeat(' ', depth);
            out.append("</").append(element.tag).append('>');
        }
    }

    /**
     * One element: its tag, its attributes in file order, its children and the text before its first child.
     *
     * <p>Instances are mutable and not thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Element {

        /**
         * The tag.
         */
        @NotNull
        final String tag;

        /**
         * The attributes in file order; setting an existing one keeps its place, a new one goes last.
         */
        @NotNull
        final LinkedHashMap<String, String> attributes = new LinkedHashMap<>();

        /**
         * The child elements in file order.
         */
        @NotNull
        final List<Element> children = new ArrayList<>();

        /**
         * The text before the first child, or {@code null}.
         */
        @Nullable
        String text;

        /**
         * Creates an element without attributes, children or text.
         *
         * @param tag the tag
         * @throws NullPointerException if {@code tag} is {@code null}
         */
        Element(@NotNull final String tag) {
            this.tag = Objects.requireNonNull(tag, "tag");
        }

        /**
         * Creates an element with a copy of another element's attributes, and no children or text.
         *
         * @param tag        the tag
         * @param attributes the attributes to copy, in their order
         * @return the element
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        static Element withAttributes(@NotNull final String tag, @NotNull final Map<String, String> attributes) {
            final Element element = new Element(tag);
            element.attributes.putAll(Objects.requireNonNull(attributes, "attributes"));
            return element;
        }

        /**
         * Copies the element with its attributes and text; the children are shared, not copied.
         *
         * @return the copy
         */
        @NotNull
        Element copy() {
            final Element copy = withAttributes(this.tag, this.attributes);
            copy.children.addAll(this.children);
            copy.text = this.text;
            return copy;
        }

        /**
         * Returns an attribute.
         *
         * @param name the attribute's name
         * @return the value, or {@code null} if the element has no such attribute
         */
        @Nullable
        public String attribute(@NotNull final String name) {
            return this.attributes.get(name);
        }

        /**
         * Returns the first child with a tag.
         *
         * @param childTag the tag
         * @return the child, or {@code null}
         */
        @Nullable
        public Element child(@NotNull final String childTag) {
            for (final Element child : this.children) {
                if (child.tag.equals(childTag)) {
                    return child;
                }
            }
            return null;
        }

        /**
         * Returns the children with a tag, in order.
         *
         * @param childTag the tag
         * @return the children
         */
        @NotNull
        public List<Element> children(@NotNull final String childTag) {
            final List<Element> found = new ArrayList<>();
            for (final Element child : this.children) {
                if (child.tag.equals(childTag)) {
                    found.add(child);
                }
            }
            return found;
        }

        /**
         * Returns the {@code name} and {@code value} of the element's {@code <properties>}, in order; a later
         * property of the same name wins.
         *
         * @return the properties, or none
         */
        @NotNull
        Map<String, String> properties() {
            final Map<String, String> properties = new LinkedHashMap<>();
            final Element list = this.child("properties");
            if (list != null) {
                for (final Element property : list.children("property")) {
                    properties.put(property.attribute("name"), property.attribute("value"));
                }
            }
            return properties;
        }

        /**
         * Names the element.
         *
         * @return for example {@code <objectgroup> with 3 attributes and 12 children}
         */
        @NotNull
        @Override
        public String toString() {
            return "<" + this.tag + "> with " + this.attributes.size() + " attributes and " + this.children.size()
                    + " children";
        }
    }
}
