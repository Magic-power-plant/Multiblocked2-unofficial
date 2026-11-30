package com.lowdragmc.mbd2.common.machine;

import java.util.Arrays;

final class MachineTickProfiler {
    private static final int TICKS_PER_SECOND = 20;
    private final long[] secondAverages = new long[10];
    private int nextBucket;
    private int bucketCount;
    private long second = Long.MIN_VALUE;
    private long lastTick = Long.MIN_VALUE;
    private long lastSample;
    private long sampleTotal;
    private int sampleCount;
    private long publishedSample;
    private long publishedAverage;

    void record(long offsetTick, long gameTick, long elapsedNanos) {
        long secondKey = Math.floorDiv(offsetTick, TICKS_PER_SECOND);
        if (secondKey != second) {
            finishSecond();
            second = secondKey;
        }
        long sample = Math.max(0L, elapsedNanos / 1_000L);
        if (sampleCount > 0 && lastTick == gameTick) {
            sampleTotal -= lastSample;
        } else {
            sampleCount++;
        }
        sampleTotal += sample;
        lastTick = gameTick;
        lastSample = sample;
        if (offsetTick % TICKS_PER_SECOND == 0) publishedSample = sample;
    }

    void finishSecond() {
        if (sampleCount == 0) return;
        secondAverages[nextBucket] = sampleTotal / sampleCount;
        nextBucket = (nextBucket + 1) % secondAverages.length;
        bucketCount = Math.min(bucketCount + 1, secondAverages.length);
        long total = 0;
        for (int index = 0; index < bucketCount; index++) total += secondAverages[index];
        publishedAverage = total / bucketCount;
        sampleCount = 0;
        sampleTotal = 0;
    }

    long publishedSample() { return publishedSample; }
    long publishedAverage() { return publishedAverage; }
    int bucketCount() { return bucketCount; }

    public long[] getGameDelaySecondAverageBuckets() { return secondAverages; }
    public int getGameDelaySecondAverageBucketIndex() { return nextBucket; }
    public long getCurrentSecondGameDelayMicroseconds() { return sampleTotal; }
    public int getCurrentSecondGameDelaySamples() { return sampleCount; }
    public long getCurrentGameDelaySecondKey() { return second; }
    public long getLastGameDelaySampleTick() { return lastTick; }
    public long getLastGameDelaySampleMicroseconds() { return lastSample; }

    void reset() {
        Arrays.fill(secondAverages, 0);
        second = Long.MIN_VALUE;
        lastTick = Long.MIN_VALUE;
        lastSample = 0;
        nextBucket = 0;
        bucketCount = 0;
        sampleCount = 0;
        sampleTotal = 0;
        publishedSample = 0;
        publishedAverage = 0;
    }
}
