package com.javalens.index;

/**
 * A place that refers to a symbol.
 *
 * @param from   the referencing member or type
 * @param kind   call, field read/write, new, type use, annotation; null for extends/implements
 * @param line   original source line, or 0
 * @param detail target description, e.g. {@code OrderService.placeOrder}
 */
public record Usage(Sym from, RefKind kind, int line, String detail) {
}
