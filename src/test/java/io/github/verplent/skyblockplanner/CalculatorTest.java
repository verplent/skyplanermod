package io.github.verplent.skyblockplanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class CalculatorTest {
	@Test
	void calculatesLikeTheDesktop() {
		assertEquals(96_000, Calculator.calculate("64 * 1.5k"));
		assertEquals(96_000, Calculator.calculate("64 x 1.5k"));
		assertEquals(7, Calculator.calculate("1 + 2 * 3"));
		assertEquals(9, Calculator.calculate("(1 + 2) * 3"));
		assertEquals(220, Calculator.calculate("200 + 10%"));
		assertEquals(180, Calculator.calculate("200 - 10%"));
		assertEquals(0.5, Calculator.calculate("50%*1"));
		assertEquals(1024, Calculator.calculate("2^10"));
		assertEquals(1024, Calculator.calculate("2**10"));
		assertEquals(-4, Calculator.calculate("-2*2"));
		assertEquals(3, Calculator.calculate("1+2*"));
		assertEquals(2_000_000, Calculator.calculate("1,000,000 * 2"));
		assertEquals(3, Calculator.calculate("1,5 * 2"));
		assertEquals(500_000, Calculator.calculate("1m ÷ 2"));
		assertEquals(Double.POSITIVE_INFINITY, Calculator.calculate("1/0"));
	}

	@Test
	void leavesSearchesAlone() {
		assertNull(Calculator.calculate("hyperion"));
		assertNull(Calculator.calculate("64"));
		assertNull(Calculator.calculate("(64)"));
		assertNull(Calculator.calculate("64 hyperion"));
		assertNull(Calculator.calculate("1 + 2)"));
		assertEquals(64, Calculator.calculate("=64"));
		assertEquals(1_500_000, Calculator.amount("1.5m"));
	}

	@Test
	void formatsLikeTheDesktop() {
		assertEquals("96,000", Calculator.format(96_000, true));
		assertEquals("96000", Calculator.format(96_000, false));
		assertEquals("0.333333", Calculator.format(1 / 3.0, true));
		assertEquals("3.3333", Calculator.format(10 / 3.0, true));
		assertEquals("-1,234.5", Calculator.format(-1234.5, true));
		assertEquals("96K", Calculator.compact(96_000));
		assertEquals("1.5M", Calculator.compact(1_500_000));
	}
}
