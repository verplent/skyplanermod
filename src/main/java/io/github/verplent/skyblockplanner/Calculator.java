package io.github.verplent.skyblockplanner;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The desktop planner's calculator in the search: 64 * 1.5k, 2m / 3, 10% of something. Numbers can end in k, m, b or
 * t, and 1,000,000 and 1,5 are read as people write them.
 */
public final class Calculator {
	private static final Map<String, Double> SUFFIXES = Map.of("k", 1e3, "m", 1e6, "b", 1e9, "t", 1e12);
	private static final Map<String, String> SIGNS = Map.of("x", "*", "×", "*", "·", "*", "÷", "/", ":", "/", "−", "-", "–", "-", "**", "^");
	private static final Pattern TOKEN = Pattern.compile("\\s*(?:(\\d[\\d.,]*|\\.\\d+)([kmbt](?![a-z]))?|(\\*\\*|[-+*/^()%x×·÷:−–]))", Pattern.CASE_INSENSITIVE);
	private static final Pattern GROUPED = Pattern.compile("^\\d{1,3}(,\\d{3})+(\\.\\d*)?$");
	private static final Pattern COMMA = Pattern.compile("^\\d+,\\d+$");
	private static final Pattern PLAIN = Pattern.compile("^(\\d+\\.?\\d*|\\.\\d+)$");

	private Calculator() {
	}

	private static double amount(String digits, String suffix) {
		String plain = digits;
		if (GROUPED.matcher(digits).matches()) plain = digits.replace(",", "");
		else if (COMMA.matcher(digits).matches()) plain = digits.replace(',', '.');
		if (!PLAIN.matcher(plain).matches()) return Double.NaN;
		return Double.parseDouble(plain) * (suffix == null ? 1 : SUFFIXES.getOrDefault(suffix.toLowerCase(Locale.ROOT), 1.0));
	}

	/** Numbers as Double, signs as String; null for text that is no calculation. */
	private static List<Object> tokenize(String text) {
		List<Object> tokens = new ArrayList<>();
		Matcher m = TOKEN.matcher(text);
		int at = 0;
		while (at < text.length()) {
			m.region(at, text.length());
			if (!m.lookingAt()) return null;
			at = m.end();
			if (m.group(3) != null) {
				String sign = m.group(3);
				tokens.add(SIGNS.getOrDefault(sign.toLowerCase(Locale.ROOT), sign));
			} else {
				double value = amount(m.group(1), m.group(2));
				if (Double.isNaN(value)) return null;
				tokens.add(value);
			}
		}
		return tokens;
	}

	/** The result, or null if the text is no calculation. Like the desktop, plain numbers need an "=" in front. */
	public static Double calculate(String text) {
		text = text.strip();
		if (text.length() > 200) return null;
		boolean forced = text.startsWith("=");
		List<Object> tokens = tokenize(forced ? text.substring(1) : text);
		if (tokens == null || tokens.stream().noneMatch(Double.class::isInstance)) return null;
		if (!forced && tokens.stream().noneMatch(token -> token instanceof String sign && !"()".contains(sign))) return null;
		while (!tokens.isEmpty() && tokens.getLast() instanceof String sign && "+-*/^(".contains(sign)) tokens.removeLast();
		Parser parser = new Parser(tokens);
		try {
			double value = parser.sum();
			return parser.at == tokens.size() ? value : null;
		} catch (IllegalArgumentException e) {
			return null;
		}
	}

	/** An amount someone typed, like "1.5m": always read as a number. */
	public static Double amount(String text) {
		return calculate("=" + text.strip().replaceFirst("^=", ""));
	}

	private static final class Parser {
		private final List<Object> tokens;
		private int at;

		Parser(List<Object> tokens) {
			this.tokens = tokens;
		}

		private String take(String signs) {
			if (at < tokens.size() && tokens.get(at) instanceof String sign && signs.contains(sign)) {
				at++;
				return sign;
			}
			return null;
		}

		double sum() {
			double value = product();
			for (String sign; (sign = take("+-")) != null;) {
				int start = at;
				double next = product();
				// 200 + 10% is 220.
				if (at == start + 2 && "%".equals(tokens.get(start + 1))) next *= value;
				value += sign.equals("+") ? next : -next;
			}
			return value;
		}

		private double product() {
			double value = signed();
			for (String sign; (sign = take("*/")) != null;) value = sign.equals("*") ? value * signed() : value / signed();
			return value;
		}

		private double signed() {
			String sign = take("+-");
			if (sign != null) return sign.equals("-") ? -signed() : signed();
			double base = single();
			return take("^") != null ? Math.pow(base, signed()) : base;
		}

		private double single() {
			double value;
			if (take("(") != null) {
				value = sum();
				if (take(")") == null && at < tokens.size()) throw new IllegalArgumentException("Missing )");
			} else {
				if (at >= tokens.size() || !(tokens.get(at) instanceof Double number)) throw new IllegalArgumentException("Missing number");
				at++;
				value = number;
			}
			while (take("%") != null) value /= 100;
			return value;
		}
	}

	/** A result as the desktop shows it: grouped, with up to 4 decimals, or 6 significant digits below 1. */
	public static String format(double value, boolean grouping) {
		if (value == 0) value = 0; // No -0.
		BigDecimal number = new BigDecimal(value);
		number = Math.abs(value) < 1 ? number.round(new MathContext(6, RoundingMode.HALF_EVEN)) : number.setScale(4, RoundingMode.HALF_EVEN);
		String text = number.stripTrailingZeros().toPlainString();
		if (!grouping) return text;
		int dot = text.indexOf('.');
		String whole = dot < 0 ? text : text.substring(0, dot);
		String rest = dot < 0 ? "" : text.substring(dot);
		boolean minus = whole.startsWith("-");
		if (minus) whole = whole.substring(1);
		StringBuilder grouped = new StringBuilder();
		for (int i = 0; i < whole.length(); i++) {
			if (i > 0 && (whole.length() - i) % 3 == 0) grouped.append(',');
			grouped.append(whole.charAt(i));
		}
		return (minus ? "-" : "") + grouped + rest;
	}

	/** A short form of a big result, like 1.5M. */
	public static String compact(double value) {
		double[] sizes = {1e12, 1e9, 1e6, 1e3};
		String[] units = {"T", "B", "M", "K"};
		for (int i = 0; i < sizes.length; i++) {
			if (Math.abs(value) >= sizes[i]) {
				return new BigDecimal(value / sizes[i]).setScale(2, RoundingMode.HALF_EVEN).stripTrailingZeros().toPlainString() + units[i];
			}
		}
		return format(value, true);
	}
}
