package com.javalens.ui.common.text;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;

/** What can be collapsed in texts that aren't Java: elements in XML and HTML, brackets elsewhere, methods in bytecode. */
final class TextFolds {
    private TextFolds() {
    }

    static List<Fold> find(Language language, String text, LineIndex lines, Tokens tokens) {
        return switch (language) {
            case JAVA -> JavaFolds.find(text, lines, tokens);
            case XML, HTML, JSP -> ordered(elements(language, text, lines, tokens));
            case JSON, CSS, JAVASCRIPT, GROOVY, KOTLIN, SCALA, PROTO, POWERSHELL -> ordered(brackets(text, lines, tokens));
            case BYTECODE -> methods(text, lines);
            default -> List.of();
        };
    }

    /** At most one fold per line, the outermost, ordered by line. */
    private static List<Fold> ordered(List<Fold> found) {
        found.sort(Comparator.comparingInt(Fold::first).thenComparing(Comparator.comparingInt(Fold::last).reversed()));
        List<Fold> out = new ArrayList<>(found.size());
        int previous = -1;
        for (Fold f : found) {
            if (f.first() != previous) {
                out.add(f);
                previous = f.first();
            }
        }
        return out;
    }

    private static List<Fold> brackets(String text, LineIndex lines, Tokens tokens) {
        List<Fold> out = new ArrayList<>();
        Deque<Integer> open = new ArrayDeque<>();
        int piece = 0;
        int i = 0;
        while (i < text.length()) {
            int next = piece < tokens.size() ? tokens.start(piece) : text.length();
            for (; i < next; i++) {
                char c = text.charAt(i);
                if (c == '{' || c == '[') {
                    open.push(i);
                } else if ((c == '}' || c == ']') && !open.isEmpty()) {
                    add(out, lines.lineOf(open.pop()), lines.lineOf(i), Fold.Kind.BLOCK, open.size());
                }
            }
            if (piece < tokens.size()) {
                comment(out, lines, tokens, piece, open.size());
                i = tokens.end(piece++);
            }
        }
        return out;
    }

    private static void comment(List<Fold> out, LineIndex lines, Tokens tokens, int piece, int depth) {
        if (tokens.kind(piece) == TokenKind.COMMENT) {
            add(out, lines.lineOf(tokens.start(piece)), lines.lineOf(tokens.end(piece) - 1), Fold.Kind.COMMENT, depth);
        }
    }

    private static void add(List<Fold> out, int first, int last, Fold.Kind kind, int depth) {
        if (last > first) {
            out.add(new Fold(first, last, kind, depth));
        }
    }

    private record Open(String name, int line) {
    }

    private static List<Fold> elements(Language language, String text, LineIndex lines, Tokens tokens) {
        List<Fold> out = new ArrayList<>();
        Deque<Open> open = new ArrayDeque<>();
        for (int p = 0; p < tokens.size(); p++) {
            comment(out, lines, tokens, p, open.size());
            int at = tokens.start(p);
            if (tokens.kind(p) != TokenKind.KEYWORD || text.charAt(at) != '<') {
                continue; // the '>' of a tag, or a word in a script
            }
            if (at + 1 < text.length() && text.charAt(at + 1) == '/') {
                String name = text.substring(at + 2, tokens.end(p));
                if (open.stream().noneMatch(o -> o.name.equals(name))) {
                    continue;
                }
                while (!open.peek().name.equals(name)) {
                    open.pop(); // <br> and <p> in HTML need no end
                }
                add(out, open.pop().line, lines.lineOf(at), Fold.Kind.BLOCK, open.size());
            } else if (text.charAt(at + 1) != '!') {
                int q = p + 1;
                while (q < tokens.size() && tokens.kind(q) != TokenKind.KEYWORD) {
                    q++;
                }
                boolean single = q < tokens.size() && text.charAt(tokens.start(q)) == '/';
                if (!single) {
                    open.push(new Open(text.substring(at + 1, tokens.end(p)), lines.lineOf(at)));
                }
            }
        }
        return out;
    }

    /** A method in bytecode goes from its header, indented by two, to the last line before the next member. */
    private static List<Fold> methods(String text, LineIndex lines) {
        List<Fold> out = new ArrayList<>();
        int header = -1;
        int last = -1;
        for (int l = 0; l < lines.lines(); l++) {
            int s = lines.start(l);
            int n = lines.length(l);
            boolean member = n > 2 && text.charAt(s) == ' ' && text.charAt(s + 1) == ' ' && text.charAt(s + 2) != ' ';
            boolean outside = n > 0 && text.charAt(s) != ' ';
            if (member || outside) {
                if (header >= 0) {
                    add(out, header, last, Fold.Kind.BLOCK, 1);
                }
                boolean note = member && (text.startsWith("//", s + 2) || text.charAt(s + 2) == '@');
                header = member && !note ? l : -1;
            }
            if (n > 0) {
                last = l;
            }
        }
        if (header >= 0) {
            add(out, header, last, Fold.Kind.BLOCK, 1);
        }
        return out;
    }
}
