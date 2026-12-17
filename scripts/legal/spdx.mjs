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
 * SPDX license expressions, reduced to the choices they offer.
 *
 * @remarks
 * An expression such as `(EPL-2.0 OR LGPL-2.1-only)` or `MIT AND (Apache-2.0 OR BSD-3-Clause)` is expanded into its
 * alternatives: each alternative is the set of license ids that apply together when that alternative is chosen. A
 * `WITH` exception stays attached to its license id (`GPL-2.0-only WITH Classpath-exception-2.0` is one id here),
 * because the exception changes what the license allows.
 *
 * @packageDocumentation
 */

/**
 * Expands an SPDX expression into its alternatives.
 *
 * @param {string} expression the expression, for example `MIT` or `(EPL-2.0 OR LGPL-2.1-only)`
 * @returns {string[][]} the alternatives, each a sorted list of distinct ids that apply together; equal alternatives
 *     appear once, in the order they first occur
 * @throws {Error} if the expression is empty or malformed
 */
export function alternatives(expression) {
    const tokens = tokenize(expression);
    if (tokens.length === 0) {
        throw new Error(`empty license expression`);
    }
    const state = { tokens, position: 0, expression };
    const result = parseOr(state);
    if (state.position !== tokens.length) {
        throw new Error(`malformed license expression "${expression}" near "${tokens[state.position]}"`);
    }
    const seen = new Set();
    const unique = [];
    for (const alternative of result) {
        const sorted = [...new Set(alternative)].sort();
        const key = sorted.join(" AND ");
        if (!seen.has(key)) {
            seen.add(key);
            unique.push(sorted);
        }
    }
    return unique;
}

/**
 * Writes one alternative back as an expression.
 *
 * @param {string[]} alternative the ids of one alternative
 * @returns {string} the ids joined with ` AND `
 */
export function alternativeText(alternative) {
    return alternative.join(" AND ");
}

/**
 * Splits an expression into ids, operators and parentheses.
 *
 * @param {string} expression the expression
 * @returns {string[]} the tokens
 */
function tokenize(expression) {
    return expression.replace(/\(/g, " ( ").replace(/\)/g, " ) ").split(/\s+/).filter((token) => token !== "");
}

/**
 * Parses an `OR` list.
 *
 * @param {{tokens: string[], position: number, expression: string}} state the parser state
 * @returns {string[][]} the alternatives
 */
function parseOr(state) {
    let result = parseAnd(state);
    while (upper(state.tokens[state.position]) === "OR") {
        state.position++;
        result = result.concat(parseAnd(state));
    }
    return result;
}

/**
 * Parses an `AND` list: the alternatives of the operands are combined as a cross product.
 *
 * @param {{tokens: string[], position: number, expression: string}} state the parser state
 * @returns {string[][]} the alternatives
 */
function parseAnd(state) {
    let result = parseWith(state);
    while (upper(state.tokens[state.position]) === "AND") {
        state.position++;
        const right = parseWith(state);
        result = result.flatMap((left) => right.map((other) => left.concat(other)));
    }
    return result;
}

/**
 * Parses a license id with an optional `WITH` exception, or a parenthesized expression.
 *
 * @param {{tokens: string[], position: number, expression: string}} state the parser state
 * @returns {string[][]} the alternatives
 * @throws {Error} if a token is missing or misplaced
 */
function parseWith(state) {
    const token = state.tokens[state.position];
    if (token === undefined || token === ")" || ["OR", "AND", "WITH"].includes(upper(token))) {
        throw new Error(`malformed license expression "${state.expression}"`);
    }
    state.position++;
    if (token === "(") {
        const inner = parseOr(state);
        if (state.tokens[state.position] !== ")") {
            throw new Error(`malformed license expression "${state.expression}": missing ")"`);
        }
        state.position++;
        return inner;
    }
    if (upper(state.tokens[state.position]) === "WITH") {
        const exception = state.tokens[state.position + 1];
        if (exception === undefined || exception === "(" || exception === ")") {
            throw new Error(`malformed license expression "${state.expression}": WITH without exception`);
        }
        state.position += 2;
        return [[`${token} WITH ${exception}`]];
    }
    return [[token]];
}

/**
 * Upper-cases a token for operator comparison.
 *
 * @param {string | undefined} token the token
 * @returns {string | undefined} the upper-cased token
 */
function upper(token) {
    return token?.toUpperCase();
}
