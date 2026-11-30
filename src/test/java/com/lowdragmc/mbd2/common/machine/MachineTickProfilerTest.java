package com.lowdragmc.mbd2.common.machine;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MachineTickProfilerTest {
    @Test
    void replacesDuplicateSamplesAndPublishesCompletedSeconds() {
        var profiler = new MachineTickProfiler();
        profiler.record(0, 100, 1_000);
        profiler.record(0, 100, 8_000);
        profiler.record(1, 101, 4_000);
        assertEquals(8, profiler.publishedSample());
        assertEquals(0, profiler.bucketCount());
        profiler.record(20, 120, -1);
        assertEquals(0, profiler.publishedSample());
        assertEquals(6, profiler.publishedAverage());
    }

    @Test
    void evictsOldestSecondAndStartsFreshAfterReset() {
        var profiler = new MachineTickProfiler();
        profiler.record(0, 0, 101_000);
        for (int second = 1; second <= 11; second++) {
            profiler.record(second * 20, second * 20, 1_000);
        }
        assertEquals(1, profiler.publishedAverage());
        assertEquals(10, profiler.bucketCount());
        profiler.reset();
        assertEquals(0, profiler.publishedSample());
        assertEquals(0, profiler.publishedAverage());
        profiler.record(220, 220, 3_000);
        profiler.record(240, 240, 4_000);
        assertEquals(1, profiler.bucketCount());
        assertEquals(3, profiler.publishedAverage());
    }
}
