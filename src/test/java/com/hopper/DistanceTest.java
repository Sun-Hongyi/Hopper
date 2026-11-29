package com.hopper;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DistanceTest {

    @Test
    void handCheckedExample() {
        // (4-1)^2 + (6-2)^2 = 9 + 16 = 25
        assertEquals(25f, Distance.l2Squared(new float[]{1, 2}, new float[]{4, 6}));
    }

    @Test
    void threeDimensionsAddUpEachSquaredDifference() {
        // (1-0)^2 + (1-0)^2 + (1-0)^2 = 3
        assertEquals(3f, Distance.l2Squared(new float[]{0, 0, 0}, new float[]{1, 1, 1}));
    }

    @Test
    void distanceToItselfIsZero() {
        float[] v = {3, -1, 7};
        assertEquals(0f, Distance.l2Squared(v, v));
    }

    @Test
    void rejectsDifferentLengths() {
        assertThrows(IllegalArgumentException.class,
                () -> Distance.l2Squared(new float[]{1}, new float[]{1, 2}));
    }
}
