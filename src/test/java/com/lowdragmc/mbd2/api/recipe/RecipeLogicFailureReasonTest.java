package com.lowdragmc.mbd2.api.recipe;

import com.google.common.collect.ImmutableTable;
import com.google.common.collect.Table;
import com.lowdragmc.mbd2.api.capability.recipe.IO;
import com.lowdragmc.mbd2.api.capability.recipe.IRecipeCapabilityHolder;
import com.lowdragmc.mbd2.api.capability.recipe.IRecipeHandler;
import com.lowdragmc.mbd2.api.capability.recipe.RecipeCapability;
import com.lowdragmc.mbd2.api.machine.IMachine;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.junit.jupiter.api.Test;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecipeLogicFailureReasonTest {

    @Test
    void noReasonFailureIsNotReportedAsSuccess() {
        assertFalse(MBDRecipe.ActionResult.FAIL_NO_REASON.isSuccess());
        assertNull(MBDRecipe.ActionResult.FAIL_NO_REASON.reason());
    }

    @Test
    void rejectedModificationReasonIsRetainedWhileIdle() {
        ProbeMachine machine = new ProbeMachine();
        ProbeLogic logic = new ProbeLogic(machine);
        machine.recipeLogic = logic;
        machine.modification = new IMachine.RecipeModificationResult(
                null, Component.literal("Missing custom machine mechanism"));

        assertFalse(logic.check(RECIPE));
        assertTrue(logic.isIdle());
        assertTrue(logic.getLastFailureReason().getString().contains("Missing custom machine mechanism"));
    }

    @Test
    void resultApiStillDispatchesThroughLegacyModifyOverride() {
        LegacyProbeMachine machine = new LegacyProbeMachine();
        ProbeLogic logic = new ProbeLogic(machine);
        machine.recipeLogic = logic;

        assertFalse(logic.check(RECIPE));
        assertTrue(machine.legacyModifyCalled);
    }

    @Test
    void conditionFailureReasonIsNotDiscardedDuringCandidateValidation() {
        ProbeMachine machine = new ProbeMachine();
        ProbeLogic logic = new ProbeLogic(machine);
        machine.recipeLogic = logic;
        MBDRecipe recipe = recipe(List.of(new FailingCondition()));

        assertFalse(logic.check(recipe));
        assertTrue(logic.isIdle());
        assertTrue(logic.getLastFailureReason().getString().contains("Missing test condition"));
    }

    @Test
    void earlierExplainedCandidateFailureIsNotReplacedByLaterSetupFailure() {
        ProbeMachine machine = new ProbeMachine();
        ProbeLogic logic = new ProbeLogic(machine);
        machine.recipeLogic = logic;
        logic.setupFailure = Component.literal("Later setup failure");
        logic.setLastFailureReason(Component.literal("First candidate failure"));

        assertFalse(logic.check(alwaysMatchingRecipe()));
        assertEquals("First candidate failure", logic.getLastFailureReason().getString());
    }

    @Test
    void freshSearchClearsThePreviousFailure() {
        ProbeMachine machine = new ProbeMachine();
        ProbeLogic logic = new ProbeLogic(machine);
        machine.recipeLogic = logic;
        logic.setLastFailureReason(Component.literal("stale"));

        logic.findAndHandleRecipe();

        assertNull(logic.getLastFailureReason());
    }

    private static final MBDRecipe RECIPE = recipe(List.of());

    private static MBDRecipe recipe(List<RecipeCondition> conditions) {
        return new MBDRecipe(
                null,
                ResourceLocation.fromNamespaceAndPath("mbd2", "failure_reason_test"),
                Map.of(),
                Map.of(),
                conditions,
                new CompoundTag(),
                20,
                false,
                false,
                0);
    }

    private static MBDRecipe alwaysMatchingRecipe() {
        return new MBDRecipe(
                null,
                ResourceLocation.fromNamespaceAndPath("mbd2", "always_matching_failure_test"),
                Map.of(),
                Map.of(),
                List.of(),
                new CompoundTag(),
                20,
                false,
                false,
                0) {
            @Override
            public ActionResult matchRecipe(IRecipeCapabilityHolder holder) {
                return ActionResult.SUCCESS;
            }

            @Override
            public ActionResult matchTickRecipe(IRecipeCapabilityHolder holder) {
                return ActionResult.SUCCESS;
            }
        };
    }

    private static final class FailingCondition extends RecipeCondition {
        @Override
        public String getType() {
            return "failure_reason_test";
        }

        @Override
        public boolean isOr() {
            return false;
        }

        @Override
        public Component getTooltips() {
            return Component.literal("Missing test condition");
        }

        @Override
        public boolean test(@Nonnull MBDRecipe recipe, @Nonnull RecipeLogic recipeLogic) {
            return false;
        }
    }

    private static final class ProbeLogic extends RecipeLogic {
        private Component setupFailure;

        private ProbeLogic(IMachine machine) {
            super(machine);
        }

        @Override
        public void setupRecipe(MBDRecipe recipe) {
            if (setupFailure != null) {
                setLastFailureReason(setupFailure);
                return;
            }
            super.setupRecipe(recipe);
        }

        private boolean check(MBDRecipe recipe) {
            return checkMatchedRecipeAvailable(recipe);
        }
    }

    private static final class LegacyProbeMachine extends ProbeMachine {
        private boolean legacyModifyCalled;

        @Nullable
        @Override
        public MBDRecipe doModifyRecipe(@Nonnull MBDRecipe recipe) {
            legacyModifyCalled = true;
            return null;
        }
    }

    private static class ProbeMachine implements IMachine {
        RecipeLogic recipeLogic;
        private RecipeModificationResult modification;

        @Override
        public RecipeModificationResult doModifyRecipeWithResult(@Nonnull MBDRecipe recipe) {
            if (modification != null) return modification;
            return IMachine.super.doModifyRecipeWithResult(recipe);
        }

        @Override
        public BlockEntity getHolder() {
            return null;
        }

        @Override
        public long getOffset() {
            return 0;
        }

        @Override
        public Optional<Direction> getFrontFacing() {
            return Optional.empty();
        }

        @Override
        public boolean isFacingValid(Direction facing) {
            return false;
        }

        @Override
        public void setFrontFacing(Direction facing) {
        }

        @Override
        public MBDRecipeType getRecipeType() {
            return null;
        }

        @Override
        public List<MBDRecipeType> getRecipeTypes() {
            return List.of();
        }

        @Override
        public RecipeLogic getRecipeLogic() {
            return recipeLogic;
        }

        @Override
        public Table<IO, RecipeCapability<?>, List<IRecipeHandler<?>>> getRecipeCapabilitiesProxy() {
            return ImmutableTable.of();
        }
    }
}
