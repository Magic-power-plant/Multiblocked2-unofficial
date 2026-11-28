package com.lowdragmc.mbd2.common.trait;

import com.lowdragmc.lowdraglib.gui.editor.annotation.LDLRegister;
import com.lowdragmc.lowdraglib.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib.gui.widget.WidgetGroup;
import com.lowdragmc.mbd2.api.capability.recipe.IO;
import com.lowdragmc.mbd2.common.machine.MBDMachine;
import net.minecraft.nbt.IntTag;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;

class SimpleCapabilityTraitTest {

    @Test
    void capabilityIOIsPersistedRuntimeInstanceState() throws NoSuchFieldException {
        Field capabilityIO = SimpleCapabilityTrait.class.getDeclaredField("capabilityIO");
        assertNotNull(capabilityIO.getAnnotation(com.lowdragmc.lowdraglib.syncdata.annotation.Persisted.class));
        assertNotNull(capabilityIO.getAnnotation(com.lowdragmc.lowdraglib.syncdata.annotation.DescSynced.class));
        assertNotNull(capabilityIO.getAnnotation(com.lowdragmc.lowdraglib.syncdata.annotation.DropSaved.class));
        assertNotNull(new TestTrait(null, new TestDefinition()).getFieldHolder().getSyncedFieldIndex("capabilityIO"));
    }

    @Test
    void runtimeCapabilityIOIsIndependentFromDefinitionAndOtherInstances() {
        var definition = new TestDefinition();
        definition.getCapabilityIO().setFrontIO(IO.IN);
        var first = new TestTrait(null, definition);
        var second = new TestTrait(null, definition);

        definition.getCapabilityIO().setFrontIO(IO.OUT);
        first.getCapabilityIO().setFrontIO(IO.NONE);

        assertNotSame(definition.getCapabilityIO(), first.getCapabilityIO());
        assertNotSame(first.getCapabilityIO(), second.getCapabilityIO());
        assertEquals(IO.NONE, first.getCapabilityIO().getFrontIO());
        assertEquals(IO.IN, second.getCapabilityIO().getFrontIO());
        assertEquals(IO.OUT, definition.getCapabilityIO().getFrontIO());

        first.setCapabilityIOOverride(null);
        assertEquals(IO.OUT, first.getCapabilityIO().getFrontIO());
        assertEquals(IO.IN, second.getCapabilityIO().getFrontIO());
    }

    @Test
    void setCapabilityIOCopiesSourceAndNotifiesOnce() {
        var trait = new TestTrait(null, new TestDefinition());
        var changes = new AtomicInteger();
        trait.getCapabilityIO().setOnContentsChanged(changes::incrementAndGet);
        var source = new CapabilityIO();
        source.setTopIO(IO.OUT);

        trait.setCapabilityIO(source);
        source.setTopIO(IO.IN);

        assertEquals(1, changes.get());
        assertEquals(IO.OUT, trait.getCapabilityIO().getTopIO());
        assertNotSame(source, trait.getCapabilityIO());

        trait.getCapabilityIO().setTopIO(IO.IN);
        trait.getCapabilityIO().setTopIO(IO.IN);
        assertEquals(2, changes.get());
    }

    @Test
    void capabilityIONbtRoundTripPreservesEverySideAndReadsLegacyOrdinals() {
        var source = new CapabilityIO();
        source.setInternal(IO.NONE);
        source.setFrontIO(IO.IN);
        source.setBackIO(IO.OUT);
        source.setLeftIO(IO.BOTH);
        source.setRightIO(IO.NONE);
        source.setTopIO(IO.IN);
        source.setBottomIO(IO.OUT);
        var tag = source.serializeNBT();
        tag.put("frontIO", IntTag.valueOf(IO.NONE.ordinal()));

        var restored = new CapabilityIO();
        restored.deserializeNBT(tag);

        assertEquals(IO.NONE, restored.getInternal());
        assertEquals(IO.NONE, restored.getFrontIO());
        assertEquals(IO.OUT, restored.getBackIO());
        assertEquals(IO.BOTH, restored.getLeftIO());
        assertEquals(IO.NONE, restored.getRightIO());
        assertEquals(IO.IN, restored.getTopIO());
        assertEquals(IO.OUT, restored.getBottomIO());
    }

    @LDLRegister(name = "test_simple_capability", group = "test")
    private static final class TestDefinition extends SimpleCapabilityTraitDefinition {
        @Override
        public SimpleCapabilityTrait createTrait(MBDMachine machine) {
            return new TestTrait(machine, this);
        }

        @Override
        public IGuiTexture getIcon() {
            return IGuiTexture.EMPTY;
        }

        @Override
        public void createTraitUITemplate(WidgetGroup ui) {
        }

        @Override
        public void initTraitUI(ITrait trait, WidgetGroup group) {
        }
    }

    private static final class TestTrait extends SimpleCapabilityTrait {
        private TestTrait(MBDMachine machine, TestDefinition definition) {
            super(machine, definition);
        }
    }
}
