package com.lowdragmc.mbd2.client.renderer;

import com.lowdragmc.lowdraglib.client.renderer.IRenderer;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;
import java.util.Objects;

public final class MachineRendererCache {
    private final Entry block = new Entry();
    private final Entry front = new Entry();

    @Nullable
    public String lastBlockModel() {
        return block.modelPath;
    }

    @Nullable
    public String lastFrontModel() {
        return front.modelPath;
    }

    @Nullable
    public IRenderer block(String path) {
        return block.resolve(path);
    }

    @Nullable
    public IRenderer front(String path) {
        return front.resolve(path);
    }

    private static final class Entry {
        private String modelPath;
        private IRenderer renderer;

        @Nullable
        IRenderer resolve(String path) {
            if (!Objects.equals(modelPath, path)) {
                var location = path == null || path.isBlank() ? null : ResourceLocation.tryParse(path);
                renderer = location == null ? null : MBDClientRenderers.createFusionModelRenderer(location);
                modelPath = path;
            }
            return renderer;
        }
    }
}
