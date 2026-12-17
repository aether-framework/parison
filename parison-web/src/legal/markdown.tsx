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

/**
 * A safe Markdown renderer for legal texts: the operator's documents and the templates.
 *
 * @remarks
 * The text is split into tokens by `marked` and every token becomes a React element of Parison's own. Nothing is ever
 * handed to the browser as HTML: raw HTML in the text is shown as the literal characters the operator typed, images
 * become plain links, and a link survives only with an `http`, `https` or `mailto` address; any other address keeps its
 * words and loses the link. Headings move down one level so a document's `#` never competes with the page's title.
 *
 * @packageDocumentation
 */

import { Component, Fragment, type ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { Lexer, type Token, type Tokens } from "marked";
import { cn } from "@parison/ui";

import { tooComplex } from "@/legal/complexity";

/** The schemes a link may use; everything else, `javascript:` and `data:` among them, renders as plain words. */
const SAFE_SCHEMES = new Set(["http:", "https:", "mailto:"]);

/**
 * The address of a link if it may be followed, otherwise `null`.
 *
 * @param href - the address as written
 * @returns the address, or `null` when it is not an absolute `http`, `https` or `mailto` address
 */
export function safeHref(href: string | null | undefined): string | null {
  if (!href) return null;
  // Browsers ignore control characters and spaces inside a scheme ("java\tscript:"), so they are refused outright.
  const trimmed = href.trim();
  if ([...trimmed].some((character) => character.charCodeAt(0) <= 0x20 || character.charCodeAt(0) === 0x7f) || /\s/.test(trimmed)) return null;
  let url: URL;
  try {
    url = new URL(trimmed);
  } catch {
    return null;
  }
  return SAFE_SCHEMES.has(url.protocol) ? trimmed : null;
}

/** The named character references a legal text plausibly holds; `marked` leaves them in the token text. */
const ENTITIES: Readonly<Record<string, string>> = {
  amp: "&", lt: "<", gt: ">", quot: "\"", apos: "'", nbsp: " ", copy: "©", reg: "®",
  trade: "™", sect: "§", para: "¶", ndash: "–", mdash: "—", hellip: "…",
  laquo: "«", raquo: "»", bdquo: "„", ldquo: "“", rdquo: "”", lsquo: "‘",
  rsquo: "’", euro: "€", auml: "ä", ouml: "ö", uuml: "ü", Auml: "Ä",
  Ouml: "Ö", Uuml: "Ü", szlig: "ß",
};

/**
 * Resolves character references to the characters they stand for. React escapes the result again on output, so a
 * reference that spells markup (`&lt;script&gt;`) shows as text and never as an element.
 *
 * @param text - the text with references
 * @returns the text with characters
 */
export function decodeEntities(text: string): string {
  return text.replace(/&(#x[0-9a-f]{1,6}|#[0-9]{1,7}|[a-z]{2,8});/gi, (whole: string, name: string) => {
    if (name.startsWith("#")) {
      const code = name[1] === "x" || name[1] === "X" ? Number.parseInt(name.slice(2), 16) : Number.parseInt(name.slice(1), 10);
      return code > 0 && code <= 0x10ffff && !(code >= 0xd800 && code <= 0xdfff) ? String.fromCodePoint(code) : "�";
    }
    return ENTITIES[name] ?? whole;
  });
}

/** The link style of the reader. */
const LINK = "rounded-[3px] font-medium text-accent-text underline underline-offset-4 outline-none hover:decoration-2 focus-visible:ring-2 focus-visible:ring-ring";

/**
 * A link that opens outside Parison, or the plain words when the address may not be followed.
 *
 * @param props - the address and the words
 * @returns the link
 */
function SafeLink({ href, title, children }: { href: string | null | undefined; title?: string | null; children: ReactNode }): ReactNode {
  const safe = safeHref(href);
  if (safe === null) return <span>{children}</span>;
  return (
    <a href={safe} title={title ? decodeEntities(title) : undefined} target="_blank" rel="noopener noreferrer" className={LINK}>
      {children}
    </a>
  );
}

/**
 * Renders inline tokens.
 *
 * @param tokens - the tokens
 * @returns the elements
 */
function inline(tokens: readonly Token[] | undefined): ReactNode {
  if (!tokens) return null;
  return tokens.map((token, index) => <Fragment key={index}>{inlineToken(token)}</Fragment>);
}

/**
 * Renders one inline token.
 *
 * @param token - the token
 * @returns the element
 */
function inlineToken(token: Token): ReactNode {
  switch (token.type) {
    case "text": {
      const text = token as Tokens.Text;
      return text.tokens && text.tokens.length > 0 ? inline(text.tokens) : decodeEntities(text.text);
    }
    case "escape":
      return (token as Tokens.Escape).text;
    case "strong":
      return <strong className="font-semibold">{inline((token as Tokens.Strong).tokens)}</strong>;
    case "em":
      return <em>{inline((token as Tokens.Em).tokens)}</em>;
    case "del":
      return <del>{inline((token as Tokens.Del).tokens)}</del>;
    case "codespan":
      return <code className="rounded-[3px] bg-muted px-1 font-mono text-[0.9em]">{decodeEntities((token as Tokens.Codespan).text)}</code>;
    case "br":
      return <br />;
    case "link": {
      const link = token as Tokens.Link;
      return <SafeLink href={link.href} title={link.title}>{link.autolink ? link.text : inline(link.tokens)}</SafeLink>;
    }
    case "image": {
      // An image never loads: a legal text has no business tracking its readers. Its description stays, as a link.
      const image = token as Tokens.Image;
      const words = decodeEntities(image.text || image.href);
      return <SafeLink href={image.href} title={image.title}>{words}</SafeLink>;
    }
    case "html":
      // Raw HTML is shown as typed, never interpreted.
      return (token as Tokens.HTML).text;
    case "checkbox":
      return <span aria-hidden="true">{(token as Tokens.Checkbox).checked ? "☑ " : "☐ "}</span>;
    default:
      return "text" in token && typeof token.text === "string" ? decodeEntities(token.text) : null;
  }
}

/**
 * Renders block tokens.
 *
 * @param tokens - the tokens
 * @param nested - whether the text sits under a heading of its own, so its headings move down one more level
 * @returns the elements
 */
function blocks(tokens: readonly Token[], nested: boolean): ReactNode {
  return tokens.map((token, index) => <Fragment key={index}>{block(token, nested)}</Fragment>);
}

/** The heading element for a Markdown depth, one level down from the text's own. */
const HEADINGS = ["h2", "h3", "h4", "h5", "h6", "h6"] as const;

/** The heading element for a Markdown depth in a text under a heading of its own, two levels down. */
const NESTED_HEADINGS = ["h3", "h4", "h5", "h6", "h6", "h6"] as const;

/**
 * Renders one block token.
 *
 * @param token - the token
 * @param nested - whether the text sits under a heading of its own, so its headings move down one more level
 * @returns the element
 */
function block(token: Token, nested: boolean): ReactNode {
  switch (token.type) {
    case "space":
    case "def":
      return null;
    case "heading": {
      const heading = token as Tokens.Heading;
      const depth = Math.min(Math.max(heading.depth, 1), 6) - 1;
      const Tag = (nested ? NESTED_HEADINGS : HEADINGS)[depth] ?? "h6";
      // Under a heading of its own the text's headings stay smaller than that heading, so documents shown one after
      // another remain apart.
      const size = nested ? (depth === 0 ? "mt-4 text-reading font-semibold" : "mt-3 text-ui font-semibold") : depth === 0 ? "mt-6 text-title" : "mt-5 text-heading";
      return (
        <Tag className={cn("text-pretty text-foreground", size)}>
          {inline(heading.tokens)}
        </Tag>
      );
    }
    case "paragraph":
      return <p className="text-pretty">{inline((token as Tokens.Paragraph).tokens)}</p>;
    case "text": {
      const text = token as Tokens.Text;
      return <p className="text-pretty">{text.tokens ? inline(text.tokens) : decodeEntities(text.text)}</p>;
    }
    case "blockquote":
      return <blockquote className="flex flex-col gap-3 border-l-2 border-border pl-4 text-text-secondary">{blocks((token as Tokens.Blockquote).tokens, nested)}</blockquote>;
    case "code":
      return (
        <pre className="overflow-x-auto rounded-[6px] bg-muted px-3 py-2 font-mono text-ui">
          <code>{(token as Tokens.Code).text}</code>
        </pre>
      );
    case "hr":
      return <hr className="border-border" />;
    case "list": {
      const list = token as Tokens.List;
      const items = list.items.map((item, index) => (
        <li key={index} className="pl-1">
          {item.loose ? <div className="flex flex-col gap-2">{blocks(item.tokens, nested)}</div> : tight(item.tokens, nested)}
        </li>
      ));
      return list.ordered
        ? <ol start={typeof list.start === "number" && list.start !== 1 ? list.start : undefined} className="flex list-decimal flex-col gap-1 pl-6">{items}</ol>
        : <ul className="flex list-disc flex-col gap-1 pl-6">{items}</ul>;
    }
    case "table": {
      const table = token as Tokens.Table;
      const align = (value: Tokens.TableCell["align"]): string => (value === "center" ? "text-center" : value === "right" ? "text-right" : "text-left");
      return (
        <div className="overflow-x-auto">
          <table className="w-full border-collapse text-ui">
            <thead>
              <tr>
                {table.header.map((cell, index) => (
                  <th key={index} scope="col" className={cn("border-b border-border px-2 py-1.5 font-semibold", align(cell.align))}>{inline(cell.tokens)}</th>
                ))}
              </tr>
            </thead>
            <tbody>
              {table.rows.map((row, rowIndex) => (
                <tr key={rowIndex}>
                  {row.map((cell, index) => (
                    <td key={index} className={cn("border-b border-border/60 px-2 py-1.5 align-top", align(cell.align))}>{inline(cell.tokens)}</td>
                  ))}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      );
    }
    case "html":
      // A block of raw HTML is shown as the characters typed, never interpreted.
      return <p className="whitespace-pre-wrap text-pretty">{(token as Tokens.HTML).text}</p>;
    default:
      return "tokens" in token && Array.isArray(token.tokens) ? inline(token.tokens) : null;
  }
}

/**
 * Renders the tokens of a tight list item: its text inline, nested lists as blocks.
 *
 * @param tokens - the item's tokens
 * @param nested - whether the text sits under a heading of its own
 * @returns the elements
 */
function tight(tokens: readonly Token[], nested: boolean): ReactNode {
  return tokens.map((token, index) => (
    <Fragment key={index}>{token.type === "text" ? inlineToken(token) : block(token, nested)}</Fragment>
  ));
}

/** The properties of {@link LegalMarkdown}. */
export interface LegalMarkdownProps {
  /** The text, in Markdown. */
  source: string;
  /** The language of the text, so screen readers pronounce it right. */
  lang?: string;
  /** Extra classes for the wrapper. */
  className?: string;
  /** Whether the text sits under a heading of its own, so its headings move one more level down; off by default. */
  nested?: boolean;
  /** Why the text is shown as it was written, where that happens; by default a sentence for its readers. */
  unshown?: ReactNode;
}

/**
 * Lays out a Markdown text.
 *
 * @param props - the text
 * @returns the elements
 */
function Layout({ source, nested }: { source: string; nested: boolean }): ReactNode {
  return blocks(Lexer.lex(source, { gfm: true, breaks: false }), nested);
}

/** The properties of {@link AsWrittenBoundary}. */
interface AsWrittenBoundaryProps {
  /** The text below, whose change is a new attempt. */
  source: string;
  /** What to show instead when the text cannot be laid out. */
  fallback: ReactNode;
  /** The laid out text. */
  children: ReactNode;
}

/** The state of {@link AsWrittenBoundary}. */
interface AsWrittenBoundaryState {
  /** The text the state belongs to. */
  source: string;
  /** Whether it could not be laid out. */
  failed: boolean;
}

/**
 * Keeps a text that cannot be laid out from taking down the page around it: whatever throws while the text is parsed
 * or rendered, the text is shown as it was written instead.
 */
class AsWrittenBoundary extends Component<AsWrittenBoundaryProps, AsWrittenBoundaryState> {
  /** Starts with an attempt to lay the text out. */
  override state: AsWrittenBoundaryState = { source: this.props.source, failed: false };

  /**
   * Remembers that the text cannot be laid out.
   *
   * @returns the changed state
   */
  static getDerivedStateFromError(): Partial<AsWrittenBoundaryState> {
    return { failed: true };
  }

  /**
   * Starts over with another text.
   *
   * @param props - the new properties
   * @param state - the state so far
   * @returns the state for the new text, or `null` for the same one
   */
  static getDerivedStateFromProps(props: AsWrittenBoundaryProps, state: AsWrittenBoundaryState): AsWrittenBoundaryState | null {
    return props.source === state.source ? null : { source: props.source, failed: false };
  }

  /**
   * Renders the laid out text, or the text as written.
   *
   * @returns the elements
   */
  override render(): ReactNode {
    return this.state.failed ? this.props.fallback : this.props.children;
  }
}

/**
 * Shows a legal text written in Markdown, with nothing in it able to run or load.
 *
 * @remarks
 * A text that cannot be laid out, such as one nested thousands of levels deep, is shown as it was written, with a
 * note that says so, by the same measure that refuses to publish it; it never takes down the page or the agreement step around it.
 *
 * @param props - the text
 * @returns the rendered text, at a reading measure
 */
export function LegalMarkdown({ source, lang, className, nested = false, unshown }: LegalMarkdownProps): ReactNode {
  const { t } = useTranslation();
  const asWritten = (
    <div className={cn("flex max-w-[70ch] flex-col gap-3 text-foreground", className)}>
      {unshown ?? <p className="text-ui text-pretty text-text-secondary">{t("legal.asWritten")}</p>}
      <p data-plain lang={lang} className="text-reading wrap-anywhere whitespace-pre-wrap">{source}</p>
    </div>
  );
  if (tooComplex(source)) return asWritten;
  return (
    <AsWrittenBoundary source={source} fallback={asWritten}>
      <div lang={lang} className={cn("flex max-w-[70ch] flex-col gap-3 text-reading text-foreground", className)}>
        <Layout source={source} nested={nested} />
      </div>
    </AsWrittenBoundary>
  );
}
