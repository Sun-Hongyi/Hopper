package com.hopper;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;

class FlatVectorsTest {

    @Test
    void addThenGetReturnsSameValues() {
        FlatVectors v = new FlatVectors(3, 10);
        v.add(new float[]{1, 2, 3});
        v.add(new float[]{4, 5, 6});
        assertArrayEquals(new float[]{1, 2, 3}, v.get(0));
        assertArrayEquals(new float[]{4, 5, 6}, v.get(1));
    }

    @Test
    void idsAreAssignedInOrder() {
        FlatVectors v = new FlatVectors(2, 10);
        assertEquals(0, v.add(new float[]{1, 1}));
        assertEquals(1, v.add(new float[]{2, 2}));
        assertEquals(2, v.add(new float[]{3, 3}));
        assertEquals(3, v.getSize());
    }

    @Test
    void growsBeyondInitialCapacity() {
        FlatVectors v = new FlatVectors(2, 2);   // room for only 2 vectors at first
        for (int i = 0; i < 5; i++) {
            v.add(new float[]{i, i * 10});
        }
        assertEquals(5, v.getSize());
        for (int i = 0; i < 5; i++) {
            assertArrayEquals(new float[]{i, i * 10}, v.get(i));
        }
    }

    @Test
    void rejectsWrongDimension() {
        FlatVectors v = new FlatVectors(3, 10);
        assertThrows(IllegalArgumentException.class, () -> v.add(new float[]{1, 2}));
    }

    @Test
    void rejectsInvalidIds() {
        FlatVectors v = new FlatVectors(2, 10);
        v.add(new float[]{1, 2});
        assertThrows(IndexOutOfBoundsException.class, () -> v.get(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> v.get(1));   // only id 0 exists
    }

    @Test
    void storesACopyNotTheOriginalArray() {
        FlatVectors v = new FlatVectors(2, 10);
        float[] original = {1, 2};
        v.add(original);
        original[0] = 99;                                   // change the caller's array afterwards
        assertArrayEquals(new float[]{1, 2}, v.get(0));     // stored value unchanged
    }

    @Test
    void getReturnsACopyNotInternalData() {
        FlatVectors v = new FlatVectors(2, 10);
        v.add(new float[]{1, 2});
        float[] fetched = v.get(0);
        fetched[0] = 99;                                    // change the returned array
        assertArrayEquals(new float[]{1, 2}, v.get(0));     // stored value unchanged
    }

    @Test
    void rejectsInvalidConstructorArguments() {
        assertThrows(IllegalArgumentException.class, () -> new FlatVectors(0, 10));
        assertThrows(IllegalArgumentException.class, () -> new FlatVectors(3, 0));
        assertThrows(IllegalArgumentException.class, () -> new FlatVectors(-1, 10));
    }
}
