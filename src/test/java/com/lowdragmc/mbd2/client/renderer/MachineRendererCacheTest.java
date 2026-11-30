package com.lowdragmc.mbd2.client.renderer;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MachineRendererCacheTest {
    @Test
    void blockAndFrontModelsAreCachedIndependently() {
        var cache = new MachineRendererCache();
        var block = cache.block("mbd2:block/machine");
        var front = cache.front("mbd2:block/overlay");
        assertNotNull(block);
        assertNotNull(front);
        assertSame(block, cache.block("mbd2:block/machine"));
        assertNull(cache.block("INVALID MODEL"));
        assertSame(front, cache.front("mbd2:block/overlay"));
        assertNull(cache.front(""));
        assertNotSame(block, cache.block("mbd2:block/machine"));
    }
}
