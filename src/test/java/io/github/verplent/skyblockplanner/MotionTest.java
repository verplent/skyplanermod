package io.github.verplent.skyblockplanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class MotionTest {
	private final Motion motion = new Motion();
	private long time = 1_000_000_000;

	private void frame(int millis) {
		time += millis * 1_000_000L;
		motion.frame(time);
	}

	@AfterEach
	void on() {
		Motion.on(true);
	}

	@Test
	void movesOncePerFrameAndStopsAtTheTarget() {
		frame(0);
		assertEquals(0, motion.appear("box", 100));
		frame(20);
		assertEquals(0.2, motion.appear("box", 100), 1e-9);
		assertEquals(0.2, motion.appear("box", 100), 1e-9);
		for (int i = 0; i < 9; i++) {
			frame(20);
			motion.appear("box", 100);
		}
		assertEquals(1, motion.appear("box", 100));
	}

	@Test
	void aHitchDoesNotSkipIt() {
		frame(0);
		motion.appear("box", 100);
		frame(3000);
		assertEquals(0.5, motion.appear("box", 100), 1e-9);
	}

	@Test
	void startsAgainAfterItWasGone() {
		frame(0);
		motion.appear("box", 100);
		frame(50);
		motion.appear("box", 100);
		frame(10);
		frame(10);
		assertEquals(0, motion.appear("box", 100));
	}

	@Test
	void turnsAroundInTheMiddle() {
		frame(0);
		motion.toward("switch", 0, 100, 0);
		frame(40);
		assertEquals(0.4, motion.toward("switch", 1, 100, 1), 1e-9, "It starts where it was");
		frame(40);
		assertEquals(0.8, motion.toward("switch", 1, 100, 0), 1e-9);
		frame(20);
		assertEquals(0.6, motion.toward("switch", 0, 100, 0), 1e-9);
	}

	@Test
	void followsAndArrives() {
		frame(0);
		assertEquals(100, motion.follow("y", 100, 50));
		frame(16);
		double first = motion.follow("y", 200, 50);
		assertTrue(first > 100 && first < 200, "It is at " + first);
		for (int i = 0; i < 40; i++) {
			frame(16);
			first = motion.follow("y", 200, 50);
		}
		assertEquals(200, first);
	}

	@Test
	void everythingIsAtItsEndWithoutAnimations() {
		Motion.on(false);
		frame(0);
		assertEquals(1, motion.appear("box", 100));
		assertEquals(5, motion.follow("y", 5, 50));
		assertEquals(0, motion.toward("switch", 0, 100, 1));
		assertEquals(1, Motion.approach(0, 1, 0.1));
	}

	@Test
	void curvesAndColors() {
		for (double end : new double[] {0, 1}) {
			assertEquals(end, Motion.out(end), 1e-9);
			assertEquals(end, Motion.back(end), 1e-9);
			assertEquals(end, Motion.both(end), 1e-9);
		}
		assertTrue(Motion.back(0.8) > 1, "It goes too far before it comes back");
		assertEquals(0xFF804000, Motion.mix(0xFF000000, 0xFFFF8000, 0.5));
		assertEquals(0x80123456, Motion.fade(0xFF123456, 0.5));
		assertEquals(0x00123456, Motion.fade(0xFF123456, 0));
	}
}
