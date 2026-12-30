package com.javalens.index.query;

import com.javalens.index.Sym;

/**
 * One search result.
 *
 * @param sym        the matched symbol (for reference searches: the referencing member)
 * @param score      rank; higher is better
 * @param match      how the name matched
 * @param highlights matched character positions in the symbol name (for bold rendering)
 * @param line       source line to jump to, or 0
 * @param detail     extra text, e.g. {@code calls OrderService.placeOrder}
 */
public record SearchHit(Sym sym, int score, MatchKind match, int[] highlights, int line, String detail) {

    public enum MatchKind { EXACT, PREFIX, CAMEL_CASE, SUBSTRING, PATTERN, REFERENCE, ANNOTATED }
}
