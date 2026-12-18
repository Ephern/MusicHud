package indi.etern.musichud.client.ui.hud.layout.doc;

import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Boolean expression over {@link indi.etern.musichud.client.ui.hud.presentation.HudSignals}
 * names. Supports {@code &&}, {@code ||}, {@code !} and parentheses.
 */
public final class HudCondition {
    public static final Set<String> KNOWN_NAMES = Set.of(
            "title", "artists", "album", "lyrics", "playerhead", "statusicon", "nowplaying");

    private static final HudCondition TRUE = new HudCondition(values -> true, Set.of(), null);

    @FunctionalInterface
    private interface ValueTest {
        boolean test(Predicate<String> values);
    }

    private final ValueTest predicate;
    private final Set<String> unknownNames;
    private final @Nullable String error;

    private HudCondition(ValueTest predicate, Set<String> unknownNames, @Nullable String error) {
        this.predicate = predicate;
        this.unknownNames = unknownNames;
        this.error = error;
    }

    public static HudCondition parse(@Nullable String expression) {
        if (expression == null || expression.isBlank()) {
            return TRUE;
        }
        Parser parser = new Parser(expression);
        ValueTest predicate = parser.parse();
        return new HudCondition(predicate, parser.unknownNames, parser.error);
    }

    public boolean test(Predicate<String> values) {
        return predicate.test(values);
    }

    public Set<String> unknownNames() {
        return Collections.unmodifiableSet(unknownNames);
    }

    public @Nullable String error() {
        return error;
    }

    public boolean isValid() {
        return error == null && unknownNames.isEmpty();
    }

    private static final class Parser {
        private final String input;
        private final Set<String> unknownNames = new LinkedHashSet<>();
        private int pos;
        private @Nullable String error;

        Parser(String input) {
            this.input = input;
        }

        ValueTest parse() {
            ValueTest result = parseOr();
            skipWhitespace();
            if (error == null && pos < input.length()) {
                error = "unexpected token at " + pos;
            }
            if (error != null) {
                return values -> false;
            }
            return result;
        }

        private ValueTest parseOr() {
            ValueTest left = parseAnd();
            while (error == null) {
                skipWhitespace();
                if (!consume("||")) {
                    break;
                }
                ValueTest right = parseAnd();
                ValueTest previous = left;
                left = values -> previous.test(values) || right.test(values);
            }
            return left;
        }

        private ValueTest parseAnd() {
            ValueTest left = parseUnary();
            while (error == null) {
                skipWhitespace();
                if (!consume("&&")) {
                    break;
                }
                ValueTest right = parseUnary();
                ValueTest previous = left;
                left = values -> previous.test(values) && right.test(values);
            }
            return left;
        }

        private ValueTest parseUnary() {
            skipWhitespace();
            if (consume("!")) {
                ValueTest inner = parseUnary();
                return values -> !inner.test(values);
            }
            if (consume("(")) {
                ValueTest inner = parseOr();
                skipWhitespace();
                if (!consume(")")) {
                    fail("missing ')'");
                }
                return inner;
            }
            return parseIdentifier();
        }

        private ValueTest parseIdentifier() {
            skipWhitespace();
            int start = pos;
            while (pos < input.length()) {
                char c = input.charAt(pos);
                if (Character.isLetterOrDigit(c) || c == '_') {
                    pos++;
                } else {
                    break;
                }
            }
            if (start == pos) {
                fail("expected signal at " + pos);
                return values -> false;
            }
            String token = input.substring(start, pos);
            String name = token.toLowerCase(Locale.ROOT);
            if ("true".equals(name)) {
                return values -> true;
            }
            if ("false".equals(name)) {
                return values -> false;
            }
            if (!KNOWN_NAMES.contains(name)) {
                unknownNames.add(token);
                return values -> false;
            }
            return values -> values.test(name);
        }

        private boolean consume(String token) {
            skipWhitespace();
            if (input.startsWith(token, pos)) {
                pos += token.length();
                return true;
            }
            return false;
        }

        private void skipWhitespace() {
            while (pos < input.length() && Character.isWhitespace(input.charAt(pos))) {
                pos++;
            }
        }

        private void fail(String message) {
            if (error == null) {
                error = message;
            }
        }
    }
}
