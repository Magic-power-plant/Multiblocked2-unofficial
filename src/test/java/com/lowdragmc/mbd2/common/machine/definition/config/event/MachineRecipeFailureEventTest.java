package com.lowdragmc.mbd2.common.machine.definition.config.event;

import com.lowdragmc.lowdraglib.gui.graphprocessor.data.parameter.ExposedParameter;
import com.lowdragmc.mbd2.api.recipe.MBDRecipe;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MachineRecipeFailureEventTest {
    private static final MBDRecipe RECIPE = new MBDRecipe(
            null,
            ResourceLocation.fromNamespaceAndPath("mbd2", "failure_event_test"),
            Map.of(),
            Map.of(),
            List.of(),
            new CompoundTag(),
            20,
            false,
            false,
            0);

    @Test
    void modifyFailureRejectsRecipeAndKeepsLiteralReason() {
        var event = new MachineRecipeModifyEvent.Before(null, RECIPE);

        event.fail("Missing test catalyst");

        assertNull(event.getRecipe());
        assertEquals("Missing test catalyst", event.getFailureReason().getString());
    }

    @Test
    void modifyFailureKeepsFormattedComponent() {
        var event = new MachineRecipeModifyEvent.After(null, RECIPE);
        Component reason = Component.translatable("test.mbd2.missing_mechanism");

        event.fail(reason);

        assertNull(event.getRecipe());
        assertSame(reason, event.getFailureReason());
    }

    @Test
    void beforeWorkingFailureCancelsStartupWithReason() {
        var event = new MachineBeforeRecipeWorkingEvent(null, RECIPE);

        event.fail("Machine is not charged");

        assertTrue(event.isCanceled());
        assertEquals("Machine is not charged", event.getFailureReason().getString());
    }

    @Test
    void workingAndFuelFailuresUseTheirNormalCancellationSemantics() {
        var working = new MachineOnRecipeWorkingEvent(null, RECIPE, 5);
        working.fail("Custom working requirement failed");
        assertTrue(working.isCanceled());
        assertEquals("Custom working requirement failed", working.getFailureReason().getString());

        var fuel = new MachineFuelRecipeModifyEvent(null, RECIPE);
        fuel.fail("Invalid fuel catalyst");
        assertTrue(fuel.isCanceled());
        assertNull(fuel.getRecipe());
        assertEquals("Invalid fuel catalyst", fuel.getFailureReason().getString());
    }

    @Test
    void graphReasonIsTextAndItsOutputIsResetBeforeEveryRun() {
        var event = new MachineBeforeRecipeWorkingEvent(null, RECIPE);
        Map<String, ExposedParameter> parameters = new HashMap<>();
        ExposedParameter<String> reason = new ExposedParameter<>("failure_reason", String.class);
        reason.setValue("stale reason");
        parameters.put("failure_reason", reason);

        event.bindParameters(parameters);
        assertEquals("", reason.getValue());

        reason.setValue("Graph requirement failed");
        event.gatherParameters(parameters);
        assertEquals("Graph requirement failed", event.getFailureReason().getString());
    }
}
