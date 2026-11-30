package com.lowdragmc.mbd2.common.item;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.lowdragmc.lowdraglib.gui.factory.HeldItemUIFactory;
import com.lowdragmc.lowdraglib.gui.editor.ColorPattern;
import com.lowdragmc.lowdraglib.gui.modular.ModularUI;
import com.lowdragmc.lowdraglib.gui.texture.GuiTextureGroup;
import com.lowdragmc.lowdraglib.gui.texture.ResourceBorderTexture;
import com.lowdragmc.lowdraglib.gui.texture.TextTexture;
import com.lowdragmc.lowdraglib.gui.widget.ButtonWidget;
import com.lowdragmc.lowdraglib.gui.widget.ImageWidget;
import com.lowdragmc.lowdraglib.gui.widget.SearchComponentWidget;
import com.lowdragmc.lowdraglib.gui.widget.SwitchWidget;
import com.lowdragmc.lowdraglib.gui.widget.TextTextureWidget;
import com.lowdragmc.lowdraglib.gui.widget.WidgetGroup;
import com.lowdragmc.mbd2.MBD2;
import com.lowdragmc.mbd2.api.pattern.TemplateMultiblockXEIData;
import com.lowdragmc.mbd2.api.pattern.TemplateMultiblockXEIData.StructureBlock;
import com.lowdragmc.mbd2.api.pattern.predicates.PredicateBlocks;
import com.lowdragmc.mbd2.api.pattern.predicates.PredicateFluids;
import com.lowdragmc.mbd2.api.pattern.predicates.PredicateStates;
import com.lowdragmc.mbd2.api.pattern.predicates.SimplePredicate;
import com.lowdragmc.mbd2.common.gui.editor.MultiblockMachineProject;
import com.lowdragmc.mbd2.common.gui.editor.PatternLimits;
import com.lowdragmc.mbd2.common.gui.editor.PredicateResource;
import com.lowdragmc.mbd2.common.gui.editor.multiblock.BlockPlaceholder;
import com.mojang.datafixers.util.Either;
import net.minecraft.ChatFormatting;
import net.minecraft.MethodsReturnNonnullByDefault;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import javax.annotation.ParametersAreNonnullByDefault;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Held tool that exports an in-world block selection into a multiblock project pattern.
 *
 * <p>The item stores two corner positions, the selected dimension, target project path, and controller facing in stack
 * NBT. Right-clicking blocks selects corners; the held-item UI chooses the output file and facing, then writes or
 * updates an {@code .mb} project under the MBD multiblock workspace. File writes happen on the logical server thread in
 * response to UI actions.</p>
 */
@ParametersAreNonnullByDefault
@MethodsReturnNonnullByDefault
public class MultiblockSelectionExportToolItem extends Item implements HeldItemUIFactory.IHeldItemUIHolder {
    private static final String TAG_ROOT = "selection_export_tool";
    private static final String TAG_FIRST = "first";
    private static final String TAG_SECOND = "second";
    private static final String TAG_DIMENSION = "dimension";
    private static final String TAG_TARGET = "target";
    private static final String TAG_XEI_TARGET = "xei_target";
    private static final String TAG_DATA_PACK_MODE = "data_pack_mode";
    private static final String TAG_FACING = "facing";
    private static final String DEFAULT_TARGET = "new_multiblock.mb";
    private static final String DEFAULT_XEI_TARGET = "mbd2_export/data/mbd2/mbd2_xei/selection_export.json";
    private static final int DATA_PACK_FORMAT = 15;
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Direction[] GUI_DIRECTIONS = {
            Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.UP, Direction.DOWN
    };

    /**
     * Creates the non-stackable fire-resistant selection export tool.
     */
    public MultiblockSelectionExportToolItem() {
        super(new Item.Properties().fireResistant().stacksTo(1));
    }

    /**
     * Opens the export UI or clears the saved selection.
     *
     * <p>Crouching clears both selected corners and the stored dimension on the server. Standing opens the held-item UI
     * on the server. The return value uses sided success so the client receives normal hand feedback.</p>
     *
     * @param level  level containing the player
     * @param player player using the tool
     * @param hand   hand containing the tool stack
     * @return sided success after opening or clearing
     */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.isCrouching()) {
            if (player instanceof ServerPlayer serverPlayer) {
                clearSelection(stack);
                serverPlayer.sendSystemMessage(Component.translatable("item.mbd2.mbd_selection_export_tool.selection.clear"));
                player.getInventory().setChanged();
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        if (player instanceof ServerPlayer serverPlayer) {
            HeldItemUIFactory.INSTANCE.openUI(serverPlayer, hand);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    /**
     * Records the first or second selection corner from a clicked block.
     *
     * <p>Selections are dimension-bound. Clicking in a different dimension, clicking after a complete selection, or
     * using an empty selection starts a new first corner. Crouching clears the selection instead. Side effects are
     * server-only stack NBT writes and feedback chat messages.</p>
     *
     * @param stack   tool stack to mutate
     * @param context clicked-block context
     * @return success when the server handled the selection, pass when there is no player
     */
    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        if (context.getLevel().isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResult.PASS;
        }
        if (player.isCrouching()) {
            clearSelection(stack);
            serverPlayer.sendSystemMessage(Component.translatable("item.mbd2.mbd_selection_export_tool.selection.clear"));
            player.getInventory().setChanged();
            return InteractionResult.SUCCESS;
        }

        Selection selection = readSelection(stack);
        ResourceLocation dimension = context.getLevel().dimension().location();
        BlockPos clickedPos = context.getClickedPos().immutable();
        if (!selection.hasFirst() || selection.hasSecond() || !dimension.equals(selection.dimension())) {
            writeFirstCorner(stack, dimension, clickedPos);
            serverPlayer.sendSystemMessage(Component.translatable("item.mbd2.mbd_selection_export_tool.selection.first",
                    clickedPos.getX(), clickedPos.getY(), clickedPos.getZ()));
        } else {
            writeSecondCorner(stack, clickedPos);
            serverPlayer.sendSystemMessage(Component.translatable("item.mbd2.mbd_selection_export_tool.selection.second",
                    clickedPos.getX(), clickedPos.getY(), clickedPos.getZ()));
        }
        player.getInventory().setChanged();
        return InteractionResult.SUCCESS;
    }

    /**
     * Adds current export settings and selection state to the tooltip.
     *
     * @param stack      tool stack being displayed
     * @param level      optional level context
     * @param components mutable tooltip list
     * @param flag       vanilla tooltip flag
     */
    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, java.util.List<Component> components, TooltipFlag flag) {
        super.appendHoverText(stack, level, components, flag);
        components.add(Component.translatable("item.mbd2.mbd_selection_export_tool.tooltip.0").withStyle(ChatFormatting.GRAY));
        components.add(Component.translatable("item.mbd2.mbd_selection_export_tool.tooltip.1").withStyle(ChatFormatting.GRAY));
        components.add(Component.translatable("item.mbd2.mbd_selection_export_tool.tooltip.blocks").withStyle(ChatFormatting.GRAY));
        components.add(Component.translatable("item.mbd2.mbd_selection_export_tool.tooltip.mode", exportModeName(stack)).withStyle(ChatFormatting.GRAY));
        components.add(Component.translatable("item.mbd2.mbd_selection_export_tool.tooltip.2", getTargetPath(stack)).withStyle(ChatFormatting.DARK_GREEN));
        components.add(Component.translatable("item.mbd2.mbd_selection_export_tool.tooltip.3", getFacing(stack).getSerializedName()).withStyle(ChatFormatting.DARK_GREEN));
        Selection selection = readSelection(stack);
        selection.first().ifPresent(pos -> components.add(Component.translatable("item.mbd2.mbd_selection_export_tool.tooltip.first",
                pos.getX(), pos.getY(), pos.getZ()).withStyle(ChatFormatting.DARK_AQUA)));
        selection.second().ifPresent(pos -> components.add(Component.translatable("item.mbd2.mbd_selection_export_tool.tooltip.second",
                pos.getX(), pos.getY(), pos.getZ()).withStyle(ChatFormatting.DARK_AQUA)));
    }

    /**
     * Creates the held-item UI for output path, controller facing, and export execution.
     *
     * <p>The UI mutates the held stack immediately when the path or facing is changed. Pressing export validates the
     * saved selection, builds a pattern from the current world blocks, writes the project file, and reports the result
     * to the server player.</p>
     *
     * @param entityPlayer player viewing the UI
     * @param holder       held-item holder exposing the stack to mutate
     * @return modular UI for export configuration
     */
    @Override
    public ModularUI createUI(Player entityPlayer, HeldItemUIFactory.HeldItemHolder holder) {
        ItemStack stack = holder.getHeld();
        var fileSearch = new SearchComponentWidget<>(66, 40, 158, 12, new SearchComponentWidget.IWidgetSearch<String>() {
            @Override
            public String resultDisplay(String value) {
                return value;
            }

            @Override
            public void selectResult(String value) {
                setTargetPath(stack, value);
            }

            @Override
            public void search(String word, Consumer<String> find) {
                if (isDataPackMode(stack)) {
                    findExistingDataPackFiles(entityPlayer.getServer(), word, find);
                } else {
                    findExistingMultiblockFiles(word, find);
                }
            }

            @Override
            public void serialize(String value, FriendlyByteBuf buf) {
                buf.writeUtf(value);
            }

            @Override
            public String deserialize(FriendlyByteBuf buf) {
                return buf.readUtf();
            }
        }, true);
        fileSearch.setCapacity(5);
        fileSearch.textFieldWidget.setCurrentString(getTargetPath(stack));
        fileSearch.textFieldWidget.setMaxStringLength(256);

        var exportModeText = new TextTextureWidget(66, 22, 132, 10)
                .setText(() -> Component.translatable("item.mbd2.mbd_selection_export_tool.gui.mode.current",
                        exportModeName(stack)));
        var exportModeButton = new SwitchWidget(204, 19, 18, 18, (cd, pressed) -> {
            setDataPackMode(stack, pressed);
            fileSearch.textFieldWidget.setCurrentString(getTargetPath(stack));
        }).setSupplier(() -> isDataPackMode(stack))
                .setTexture(
                        new GuiTextureGroup(ColorPattern.T_GRAY.rectTexture().setRadius(4),
                                new TextTexture("P").setWidth(18)),
                        new GuiTextureGroup(ColorPattern.T_GRAY.rectTexture().setRadius(4),
                                new TextTexture("J").setWidth(18)))
                .setHoverTooltips("item.mbd2.mbd_selection_export_tool.gui.mode.toggle");

        WidgetGroup directionButtons = new WidgetGroup(66, 66, 158, 14);
        int x = 0;
        for (Direction direction : GUI_DIRECTIONS) {
            directionButtons.addWidget(new ButtonWidget(x, 0, 24, 14,
                    buttonTexture(direction.getSerializedName()),
                    cd -> setFacing(stack, direction))
                    .setHoverTexture(ColorPattern.WHITE.borderTexture(1),
                            new TextTexture(direction.getSerializedName())));
            x += 26;
        }

        TextTextureWidget facingText = new TextTextureWidget(66, 82, 158, 10)
                .setText(() -> Component.translatable("item.mbd2.mbd_selection_export_tool.gui.current_facing",
                        getFacing(stack).getSerializedName()));
        TextTextureWidget selectionText = new TextTextureWidget(10, 96, 214, 10)
                .setText(() -> selectionStatus(stack));

        ModularUI ui = new ModularUI(234, 130, holder, entityPlayer)
                .background(ResourceBorderTexture.BORDERED_BACKGROUND)
                .widget(new ImageWidget(10, 8, 214, 10,
                        new TextTexture("item.mbd2.mbd_selection_export_tool.gui.title").setWidth(214)))
                .widget(new ImageWidget(10, 22, 52, 12,
                        new TextTexture("item.mbd2.mbd_selection_export_tool.gui.mode").setWidth(52)))
                .widget(exportModeText)
                .widget(exportModeButton)
                .widget(new ImageWidget(10, 40, 52, 12,
                        new TextTexture("item.mbd2.mbd_selection_export_tool.gui.file").setWidth(52)))
                .widget(fileSearch)
                .widget(new ImageWidget(10, 66, 52, 12,
                        new TextTexture("item.mbd2.mbd_selection_export_tool.gui.facing").setWidth(52)))
                .widget(directionButtons)
                .widget(facingText)
                .widget(selectionText)
                .widget(new ButtonWidget(66, 110, 158, 14,
                        buttonTexture("item.mbd2.mbd_selection_export_tool.gui.export"),
                        cd -> {
                            if (entityPlayer instanceof ServerPlayer serverPlayer) {
                                String target = fileSearch.textFieldWidget.getCurrentString();
                                setTargetPath(stack, target);
                                ExportResult result = exportSelection(serverPlayer, stack, target);
                                serverPlayer.sendSystemMessage(result.message());
                                serverPlayer.getInventory().setChanged();
                            }
                        }).setHoverTexture(ColorPattern.WHITE.borderTexture(1),
                        new TextTexture("item.mbd2.mbd_selection_export_tool.gui.export")));
        ui.registerCloseListener(() -> setTargetPath(stack, fileSearch.textFieldWidget.getCurrentString()));
        return ui;
    }

    /**
     * Builds a one-line status message for the saved selection.
     *
     * @param stack tool stack carrying selection NBT
     * @return translated message describing empty, one-corner, or complete selection state
     */
    private static Component selectionStatus(ItemStack stack) {
        Selection selection = readSelection(stack);
        if (selection.isComplete()) {
            BlockPos first = selection.first().orElseThrow();
            BlockPos second = selection.second().orElseThrow();
            int x = Math.abs(first.getX() - second.getX()) + 1;
            int y = Math.abs(first.getY() - second.getY()) + 1;
            int z = Math.abs(first.getZ() - second.getZ()) + 1;
            return Component.translatable("item.mbd2.mbd_selection_export_tool.gui.selection.complete", x, y, z);
        }
        if (selection.hasFirst()) {
            return Component.translatable("item.mbd2.mbd_selection_export_tool.gui.selection.first_only");
        }
        return Component.translatable("item.mbd2.mbd_selection_export_tool.gui.selection.empty");
    }

    /**
     * Creates the standard compact button texture used by the export UI.
     *
     * @param text translation key or literal text rendered on the button
     * @return combined gray rectangle and text texture
     */
    private static GuiTextureGroup buttonTexture(String text) {
        return new GuiTextureGroup(ColorPattern.T_GRAY.rectTexture().setRadius(4), new TextTexture(text).setWidth(80));
    }

    /**
     * Exports the current selection into a multiblock project file.
     *
     * <p>Side effects: reads an existing project when present, creates a default multiblock project when absent, adds
     * missing predicate resources for selected blocks, appends the generated pattern, creates parent directories, and
     * writes the project file. The raw path is resolved under the MBD multiblock workspace unless absolute.</p>
     *
     * @param player  server player whose current level supplies the selected blocks
     * @param stack   tool stack carrying selection and facing
     * @param rawPath path from the UI; blank or invalid paths fail
     * @return success or failure message for chat feedback
     */
    private static ExportResult exportSelection(ServerPlayer player, ItemStack stack, String rawPath) {
        return isDataPackMode(stack)
                ? exportDataPackSelection(player, stack, rawPath)
                : exportProjectSelection(player, stack, rawPath);
    }

    /**
     * Exports the selected blocks into an MBD project file.
     */
    private static ExportResult exportProjectSelection(ServerPlayer player, ItemStack stack, String rawPath) {
        Selection selection = readSelection(stack);
        if (!selection.isComplete()) {
            return ExportResult.failure(Component.translatable("item.mbd2.mbd_selection_export_tool.export.failure.incomplete"));
        }
        if (!player.level().dimension().location().equals(selection.dimension())) {
            return ExportResult.failure(Component.translatable("item.mbd2.mbd_selection_export_tool.export.failure.dimension",
                    selection.dimension()));
        }

        File target = resolveTargetFile(rawPath);
        if (target == null) {
            return ExportResult.failure(Component.translatable("item.mbd2.mbd_selection_export_tool.export.failure.path"));
        }

        try {
            File projectFile = MultiblockMachineProject.existingProjectFile(target);
            boolean existed = projectFile.isFile();
            CompoundTag projectTag = existed ? NbtIo.read(projectFile) : createDefaultProjectTag(target);
            if (projectTag == null) {
                return ExportResult.failure(Component.translatable("item.mbd2.mbd_selection_export_tool.export.failure.read"));
            }

            CompoundTag resourcesTag = projectTag.getCompound("resources");
            projectTag.put("resources", resourcesTag);
            PredicateResource predicateResource = new PredicateResource();
            predicateResource.deserializeNBT(resourcesTag.getCompound(PredicateResource.RESOURCE_NAME));

            PatternBuildResult pattern = buildPattern(player.level(), selection, getFacing(stack), predicateResource);
            if (!pattern.success()) {
                return ExportResult.failure(pattern.message());
            }
            resourcesTag.put(PredicateResource.RESOURCE_NAME, predicateResource.serializeNBT());

            int patternIndex = MultiblockMachineProject.appendPattern(projectTag, pattern.patternTag(), existed, MultiblockMachineProject.projectManifestFile(target));
            File parent = MultiblockMachineProject.projectManifestFile(target).getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                return ExportResult.failure(Component.translatable("item.mbd2.mbd_selection_export_tool.export.failure.write"));
            }
            MultiblockMachineProject.writeProjectFile(target, projectTag);
            return ExportResult.success(Component.translatable("item.mbd2.mbd_selection_export_tool.export.success",
                    target.getPath(), patternIndex + 1, pattern.createdPredicates()));
        } catch (IOException | RuntimeException e) {
            MBD2.LOGGER.error("Failed to export multiblock selection to {}", target, e);
            return ExportResult.failure(Component.translatable("item.mbd2.mbd_selection_export_tool.export.failure.write"));
        }
    }

    /**
     * Exports the selected blocks into a live world data pack entry for the
     * external XEI template API.
     */
    private static ExportResult exportDataPackSelection(ServerPlayer player, ItemStack stack, String rawPath) {
        Selection selection = readSelection(stack);
        if (!selection.isComplete()) {
            return ExportResult.failure(Component.translatable("item.mbd2.mbd_selection_export_tool.export.failure.incomplete"));
        }
        if (!player.level().dimension().location().equals(selection.dimension())) {
            return ExportResult.failure(Component.translatable("item.mbd2.mbd_selection_export_tool.export.failure.dimension",
                    selection.dimension()));
        }

        MinecraftServer server = player.getServer();
        DataPackTarget target = server == null ? null : resolveDataPackTarget(server, rawPath);
        if (target == null) {
            return ExportResult.failure(Component.translatable(
                    "item.mbd2.mbd_selection_export_tool.export.failure.xei_path"));
        }

        ExternalDataBuildResult data = buildExternalData(player.level(), selection, target.id());
        if (!data.success()) {
            return ExportResult.failure(data.message());
        }

        try {
            writeDataPackEntry(target, data.data());
            return ExportResult.success(Component.translatable(
                    "item.mbd2.mbd_selection_export_tool.export.xei_success",
                    target.displayPath(), target.id().toString()));
        } catch (IOException | RuntimeException e) {
            MBD2.LOGGER.error("Failed to export external XEI data-pack entry to {}", target.file(), e);
            return ExportResult.failure(Component.translatable(
                    "item.mbd2.mbd_selection_export_tool.export.failure.xei_write"));
        }
    }

    private static ExternalDataBuildResult buildExternalData(Level level, Selection selection, ResourceLocation id) {
        BlockPos first = selection.first().orElseThrow();
        BlockPos second = selection.second().orElseThrow();
        int minX = Math.min(first.getX(), second.getX());
        int minY = Math.min(first.getY(), second.getY());
        int minZ = Math.min(first.getZ(), second.getZ());
        int maxX = Math.max(first.getX(), second.getX());
        int maxY = Math.max(first.getY(), second.getY());
        int maxZ = Math.max(first.getZ(), second.getZ());
        List<StructureBlock> structure = new ArrayList<>();
        Map<ResourceLocation, Integer> inputCounts = new HashMap<>();
        int controllerCount = 0;
        BlockPos.MutableBlockPos worldPos = new BlockPos.MutableBlockPos();

        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    worldPos.set(x, y, z);
                    BlockState state = level.getBlockState(worldPos);
                    if (state.isAir()) {
                        continue;
                    }
                    if (state.getBlock() == Blocks.STRUCTURE_BLOCK) {
                        controllerCount++;
                        continue;
                    }
                    structure.add(new StructureBlock(
                            new BlockPos(x - minX, y - minY, z - minZ),
                            state,
                            copyBlockEntityData(level, worldPos)));
                    Item item = state.getBlock().asItem();
                    ResourceLocation itemId = ForgeRegistries.ITEMS.getKey(item);
                    if (item != Items.AIR && itemId != null) {
                        inputCounts.merge(itemId, 1, Integer::sum);
                    }
                }
            }
        }

        if (controllerCount == 0) {
            return ExternalDataBuildResult.failure(Component.translatable(
                    "item.mbd2.mbd_selection_export_tool.export.failure.no_controller"));
        }
        if (controllerCount > 1) {
            return ExternalDataBuildResult.failure(Component.translatable(
                    "item.mbd2.mbd_selection_export_tool.export.failure.multiple_controllers"));
        }

        List<List<ItemStack>> inputs = buildInputGroups(inputCounts);
        return ExternalDataBuildResult.success(new TemplateMultiblockXEIData(
                id, id.toString(), List.of(), ItemStack.EMPTY, inputs, structure));
    }

    /**
     * Converts aggregated block item counts into the input slot format used by the XEI data-pack schema.
     */
    private static List<List<ItemStack>> buildInputGroups(Map<ResourceLocation, Integer> inputCounts) {
        List<Map.Entry<ResourceLocation, Integer>> entries = new ArrayList<>(inputCounts.entrySet());
        entries.sort(Comparator.comparing(entry -> entry.getKey().toString()));

        List<List<ItemStack>> inputs = new ArrayList<>(entries.size());
        for (Map.Entry<ResourceLocation, Integer> entry : entries) {
            Item item = ForgeRegistries.ITEMS.getValue(entry.getKey());
            if (item == null || item == Items.AIR) {
                continue;
            }
            inputs.add(List.of(new ItemStack(item, entry.getValue())));
        }
        return inputs;
    }

    @Nullable
    private static CompoundTag copyBlockEntityData(Level level, BlockPos pos) {
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (blockEntity == null) {
            return null;
        }
        CompoundTag tag = blockEntity.saveWithFullMetadata();
        tag.remove("x");
        tag.remove("y");
        tag.remove("z");
        return tag;
    }

    private static void writeDataPackEntry(DataPackTarget target, TemplateMultiblockXEIData data) throws IOException {
        Path packRoot = target.packRoot().toPath();
        Files.createDirectories(packRoot);
        Path metadata = packRoot.resolve("pack.mcmeta");
        if (Files.notExists(metadata)) {
            com.google.gson.JsonObject pack = new com.google.gson.JsonObject();
            com.google.gson.JsonObject packInfo = new com.google.gson.JsonObject();
            packInfo.addProperty("description", "MBD2 exported XEI data");
            packInfo.addProperty("pack_format", DATA_PACK_FORMAT);
            pack.add("pack", packInfo);
            Files.writeString(metadata, JSON.toJson(pack), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        }
        Path parent = target.file().toPath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        try (var writer = Files.newBufferedWriter(target.file().toPath(), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            JSON.toJson(data.toJson(), writer);
        }
    }

    /**
     * Converts selected world blocks into a serialized multiblock pattern tag.
     *
     * <p>Structure blocks become the controller placeholder with the selected facing; barrier blocks become the
     * built-in {@code any} predicate; air also reuses {@code any}; other blocks create or reuse block/state/fluid
     * predicates. The selection must contain exactly one structure block controller.</p>
     *
     * @param level             level containing the selected volume
     * @param selection         complete two-corner selection
     * @param facing            controller facing to write into the placeholder
     * @param predicateResource mutable predicate resource collection for reuse/creation
     * @return pattern tag and count of newly created predicates, or a failure message
     */
    private static PatternBuildResult buildPattern(Level level, Selection selection, Direction facing, PredicateResource predicateResource) {
        BlockPos first = selection.first().orElseThrow();
        BlockPos second = selection.second().orElseThrow();
        if (!PatternLimits.fitsSelection(first, second)) {
            return PatternBuildResult.failure(Component.translatable("mbd2.multiblock_area.selection_too_large"));
        }
        int minX = Math.min(first.getX(), second.getX());
        int minY = Math.min(first.getY(), second.getY());
        int minZ = Math.min(first.getZ(), second.getZ());
        int maxX = Math.max(first.getX(), second.getX());
        int maxY = Math.max(first.getY(), second.getY());
        int maxZ = Math.max(first.getZ(), second.getZ());
        int sizeX = maxX - minX + 1;
        int sizeY = maxY - minY + 1;
        int sizeZ = maxZ - minZ + 1;

        BlockPlaceholder[][][] placeholders = new BlockPlaceholder[sizeX][sizeY][sizeZ];
        ExportPredicateCache predicateCache = new ExportPredicateCache(predicateResource);
        Map<String, BlockPlaceholder> placeholderCache = new HashMap<>();
        BlockPos.MutableBlockPos worldPos = new BlockPos.MutableBlockPos();
        BlockPos controllerPos = null;

        for (int localX = 0; localX < sizeX; localX++) {
            for (int localY = 0; localY < sizeY; localY++) {
                for (int localZ = 0; localZ < sizeZ; localZ++) {
                    worldPos.set(minX + localX, minY + localY, minZ + localZ);
                    BlockState state = level.getBlockState(worldPos);
                    Block block = state.getBlock();

                    if (block == Blocks.STRUCTURE_BLOCK) {
                        if (controllerPos != null) {
                            return PatternBuildResult.failure(Component.translatable("item.mbd2.mbd_selection_export_tool.export.failure.multiple_controllers"));
                        }
                        controllerPos = worldPos.immutable();
                        placeholders[localX][localY][localZ] = BlockPlaceholder.controller(predicateResource).setFacing(facing);
                    } else {
                        PredicateKey predicateKey = block == Blocks.BARRIER ? PredicateKey.ANY : predicateCache.findOrCreate(state);
                        placeholders[localX][localY][localZ] = placeholderCache.computeIfAbsent(predicateKey.key(),
                                key -> BlockPlaceholder.create(predicateResource, Either.left(key)));
                    }
                }
            }
        }

        if (controllerPos == null) {
            return PatternBuildResult.failure(Component.translatable("item.mbd2.mbd_selection_export_tool.export.failure.no_controller"));
        }

        CompoundTag patternTag = new CompoundTag();
        patternTag.put("placeholders", MultiblockMachineProject.serializeBlockPlaceholders(placeholders));
        patternTag.putString("layer_axis", Direction.Axis.Y.name());
        int[][] repetitions = new int[sizeY][2];
        for (int[] repetition : repetitions) {
            repetition[0] = 1;
            repetition[1] = 1;
        }
        patternTag.putIntArray("aisle_repetitions", Arrays.stream(repetitions).flatMapToInt(Arrays::stream).toArray());
        patternTag.put("shape_infos", new ListTag());
        return PatternBuildResult.success(patternTag, predicateCache.createdPredicates());
    }

    /**
     * Export-local predicate index that avoids repeatedly serializing and scanning resources for every selected block.
     *
     * Existing resources are serialized once; each distinct state is then resolved with constant-time cache lookups.
     * Newly created predicates are added to the same index immediately so equivalent states also reuse them.
     * The cache is intentionally scoped to one export because the mutable resource table may change between exports.
     */
    static final class ExportPredicateCache {
        private final PredicateResource predicateResource;
        private final Map<CompoundTag, String> resourceKeys = new HashMap<>();
        private final Map<BlockState, PredicateKey> stateKeys = new HashMap<>();
        private int createdPredicates;

        ExportPredicateCache(PredicateResource predicateResource) {
            this.predicateResource = predicateResource;
            for (Map.Entry<String, SimplePredicate> entry : predicateResource.getBuiltinResources().entrySet()) {
                if (entry.getValue() != null) {
                    // Preserve the old first-match behavior when duplicate resources exist.
                    resourceKeys.putIfAbsent(SimplePredicate.serializeWrapper(entry.getValue()), entry.getKey());
                }
            }
        }

        PredicateKey findOrCreate(BlockState state) {
            if (state.isAir()) {
                return PredicateKey.ANY;
            }
            return stateKeys.computeIfAbsent(state, this::createOrReuse);
        }

        int createdPredicates() {
            return createdPredicates;
        }

        private PredicateKey createOrReuse(BlockState state) {
            SimplePredicate predicate;
            String preferredKey;
            Block block = state.getBlock();
            if (block instanceof LiquidBlock liquidBlock) {
                Fluid fluid = liquidBlock.getFluid().getSource();
                predicate = new PredicateFluids(fluid);
                preferredKey = Optional.ofNullable(ForgeRegistries.FLUIDS.getKey(fluid)).map(ResourceLocation::toString).orElse("fluid");
            } else if (state.equals(block.defaultBlockState())) {
                predicate = new PredicateBlocks(block);
                preferredKey = Optional.ofNullable(ForgeRegistries.BLOCKS.getKey(block)).map(ResourceLocation::toString).orElse("block");
            } else {
                predicate = new PredicateStates(state);
                preferredKey = toStateKey(state);
            }

            CompoundTag targetTag = SimplePredicate.serializeWrapper(predicate);
            String existingKey = resourceKeys.get(targetTag);
            if (existingKey != null) {
                return new PredicateKey(existingKey, false);
            }

            String key = uniquePredicateKey(predicateResource, preferredKey);
            predicateResource.addBuiltinResource(key, predicate);
            resourceKeys.put(targetTag, key);
            createdPredicates++;
            return new PredicateKey(key, true);
        }
    }

    /**
     * Returns a resource key that does not collide with existing built-in predicates.
     *
     * @param predicateResource predicate resources to test
     * @param preferredKey      desired key; blank values fall back to {@code predicate}
     * @return available key, possibly suffixed with {@code _N}
     */
    private static String uniquePredicateKey(PredicateResource predicateResource, String preferredKey) {
        String key = preferredKey == null || preferredKey.isBlank() ? "predicate" : preferredKey;
        if (!predicateResource.hasBuiltinResource(key)) {
            return key;
        }
        int index = 1;
        while (predicateResource.hasBuiltinResource(key + "_" + index)) {
            index++;
        }
        return key + "_" + index;
    }

    /**
     * Creates the base project NBT used when exporting to a new file.
     *
     * @param target target project path used to derive the default machine id
     * @return serialized project tag without any pattern entries
     */
    private static CompoundTag createDefaultProjectTag(File target) {
        CompoundTag projectTag = new MultiblockMachineProject().newEmptyProject().serializeNBT();
        projectTag.getCompound("definition").putString("id", defaultMachineId(target).toString());
        projectTag.remove("patterns");
        projectTag.remove("placeholders");
        projectTag.remove("layer_axis");
        projectTag.remove("aisle_repetitions");
        projectTag.remove("shape_infos");
        projectTag.putInt("selected_pattern", 0);
        return projectTag;
    }

    /**
     * Derives a valid MBD id for a newly created multiblock project.
     *
     * @param target target project file
     * @return id in the {@code mbd2} namespace with a sanitized lower-case path
     */
    private static ResourceLocation defaultMachineId(File target) {
        File root = new File(MBD2.getLocation(), "multiblock").getAbsoluteFile();
        String path;
        try {
            path = root.toPath().relativize(target.getAbsoluteFile().toPath()).toString();
        } catch (IllegalArgumentException e) {
            path = target.getName();
        }
        path = path.replace(File.separatorChar, '/');
        if (path.endsWith(".mb")) {
            path = path.substring(0, path.length() - 3);
        }
        path = path.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_./-]", "_");
        if (path.isBlank()) {
            path = "selection_export";
        }
        return MBD2.id(path);
    }

    /**
     * Resolves a user-provided project path to an {@code .mb} file.
     *
     * @param rawPath UI path, relative workspace path, or absolute file path
     * @return resolved file with {@code .mb} extension, or {@code null} for blank input
     */
    @Nullable
    private static File resolveTargetFile(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            return null;
        }
        String path = rawPath.trim();
        if (!path.endsWith(".mb")) {
            path += ".mb";
        }
        File file = new File(path);
        if (!file.isAbsolute()) {
            file = new File(new File(MBD2.getLocation(), "multiblock"), path);
        }
        return file;
    }

    /**
     * Resolves a data-pack target relative to the current world's datapacks
     * directory and extracts the XEI resource id from its path.
     *
     * <p>The required layout is
     * {@code <pack>/data/<namespace>/mbd2_xei/<id>.json}. Restricting the
     * target to this layout prevents a UI path from writing outside the
     * world's data-pack root and makes the generated file immediately usable
     * by the reload listener.</p>
     */
    @Nullable
    private static DataPackTarget resolveDataPackTarget(MinecraftServer server, String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            return null;
        }
        String pathText = rawPath.trim().replace('\\', '/');
        if (pathText.isBlank() || pathText.startsWith("/") || pathText.matches("^[A-Za-z]:/.*")) {
            return null;
        }
        if (pathText.toLowerCase(Locale.ROOT).endsWith(".json")) {
            pathText = pathText.substring(0, pathText.length() - ".json".length()) + ".json";
        } else {
            pathText += ".json";
        }

        final Path relative;
        try {
            relative = Path.of(pathText).normalize();
        } catch (InvalidPathException exception) {
            return null;
        }
        if (relative.isAbsolute() || relative.getNameCount() < 5) {
            return null;
        }
        for (Path part : relative) {
            if ("..".equals(part.toString())) {
                return null;
            }
        }
        if (!"data".equals(relative.getName(1).toString())
                || !TemplateMultiblockXEIData.DATA_DIRECTORY.equals(relative.getName(3).toString())) {
            return null;
        }

        String namespace = relative.getName(2).toString();
        String resourcePath = relative.subpath(4, relative.getNameCount()).toString().replace('\\', '/');
        if (!resourcePath.toLowerCase(Locale.ROOT).endsWith(".json")) {
            return null;
        }
        resourcePath = resourcePath.substring(0, resourcePath.length() - ".json".length());
        if (resourcePath.isBlank()) {
            return null;
        }

        ResourceLocation id;
        try {
            id = ResourceLocation.fromNamespaceAndPath(namespace, resourcePath);
        } catch (IllegalArgumentException exception) {
            return null;
        }

        Path datapacksRoot = server.getWorldPath(LevelResource.DATAPACK_DIR).toAbsolutePath().normalize();
        Path file = datapacksRoot.resolve(relative).normalize();
        if (!file.startsWith(datapacksRoot)) {
            return null;
        }
        Path packRoot = datapacksRoot.resolve(relative.getName(0).toString()).normalize();
        if (!file.startsWith(packRoot)) {
            return null;
        }
        return new DataPackTarget(file.toFile(), packRoot.toFile(), id,
                relative.toString().replace(File.separatorChar, '/'));
    }

    /**
     * Searches existing multiblock project files for UI autocompletion.
     *
     * @param word search filter; {@code null} matches all files
     * @param find callback receiving display paths
     */
    private static void findExistingMultiblockFiles(String word, Consumer<String> find) {
        File root = new File(MBD2.getLocation(), "multiblock");
        if (!root.isDirectory()) {
            return;
        }
        String filter = word == null ? "" : word.toLowerCase(Locale.ROOT);
        try (var stream = Files.walk(root.toPath())) {
            stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".mb"))
                    .map(path -> root.toPath().relativize(path).toString().replace(File.separatorChar, '/'))
                    .map(MultiblockSelectionExportToolItem::displayProjectPath)
                    .filter(path -> path.toLowerCase(Locale.ROOT).contains(filter))
                    .forEach(find);
        } catch (IOException ignored) {
        }
    }

    /**
     * Searches installed world data packs for external XEI template files.
     */
    private static void findExistingDataPackFiles(@Nullable MinecraftServer server, String word,
                                                  Consumer<String> find) {
        if (server == null) {
            return;
        }
        Path root = server.getWorldPath(LevelResource.DATAPACK_DIR);
        if (!Files.isDirectory(root)) {
            return;
        }
        String filter = word == null ? "" : word.toLowerCase(Locale.ROOT);
        try (var stream = Files.walk(root)) {
            stream.filter(Files::isRegularFile)
                    .filter(path -> isTemplateDataPackPath(root, path))
                    .map(path -> root.relativize(path).toString().replace(File.separatorChar, '/'))
                    .filter(path -> path.toLowerCase(Locale.ROOT).contains(filter))
                    .forEach(find);
        } catch (IOException ignored) {
        }
    }

    private static boolean isTemplateDataPackPath(Path root, Path file) {
        Path relative = root.relativize(file);
        return relative.getNameCount() >= 5
                && "data".equals(relative.getName(1).toString())
                && TemplateMultiblockXEIData.DATA_DIRECTORY.equals(relative.getName(3).toString())
                && relative.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json");
    }

    /**
     * Converts a project file path into the shorter path accepted by the UI when possible.
     *
     * @param path relative path ending with {@code .mb}
     * @return display path with redundant extension or duplicated terminal directory removed
     */
    private static String displayProjectPath(String path) {
        if (!path.endsWith(".mb")) {
            return path;
        }
        String withoutExtension = path.substring(0, path.length() - 3);
        int slash = withoutExtension.lastIndexOf('/');
        if (slash >= 0 && withoutExtension.substring(slash + 1).equals(withoutExtension.substring(0, slash))) {
            return withoutExtension;
        }
        if (slash >= 0) {
            String parent = withoutExtension.substring(0, slash);
            String name = withoutExtension.substring(slash + 1);
            if (name.equals(parent.substring(parent.lastIndexOf('/') + 1))) {
                return parent;
            }
        }
        return path;
    }

    /**
     * Builds a stable predicate key for a non-default block state.
     *
     * @param state state whose block id and sorted properties should be encoded
     * @return key in {@code state:namespace:path[property=value,...]} format, or {@code any} for unregistered blocks
     */
    private static String toStateKey(BlockState state) {
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        if (id == null) {
            return "any";
        }
        var values = state.getValues();
        if (values.isEmpty()) {
            return id.toString();
        }
        var properties = new ArrayList<Property<?>>(values.keySet());
        properties.sort(Comparator.comparing(Property::getName));
        StringBuilder builder = new StringBuilder(64);
        builder.append(id).append('[');
        for (int i = 0; i < properties.size(); i++) {
            Property<?> property = properties.get(i);
            builder.append(property.getName()).append('=').append(getValueName(state, property));
            if (i + 1 < properties.size()) {
                builder.append(',');
            }
        }
        builder.append(']');
        return "state:" + builder;
    }

    /**
     * Reads a comparable property value name from a state.
     *
     * @param state    state containing the property
     * @param property property to read
     * @param <T>      property value type
     * @return serialized property value name
     */
    private static <T extends Comparable<T>> String getValueName(BlockState state, Property<T> property) {
        return property.getName(state.getValue(property));
    }

    /**
     * Returns the root NBT tag used by this tool, creating it when absent.
     *
     * @param stack tool stack to mutate
     * @return mutable root tool tag
     */
    private static CompoundTag toolTag(ItemStack stack) {
        return stack.getOrCreateTagElement(TAG_ROOT);
    }

    /**
     * Reads the root tool tag without creating it.
     *
     * @param stack tool stack to inspect
     * @return root tag, or {@code null} when absent
     */
    @Nullable
    private static CompoundTag readToolTag(ItemStack stack) {
        CompoundTag stackTag = stack.getTag();
        if (stackTag == null || !stackTag.contains(TAG_ROOT, Tag.TAG_COMPOUND)) {
            return null;
        }
        return stackTag.getCompound(TAG_ROOT);
    }

    /**
     * Reads the two-corner selection from stack NBT.
     *
     * @param stack tool stack to inspect
     * @return immutable selection snapshot; missing or malformed dimension is treated as no first corner
     */
    private static Selection readSelection(ItemStack stack) {
        CompoundTag tag = readToolTag(stack);
        if (tag == null) {
            return new Selection(Optional.empty(), Optional.empty(), null);
        }
        ResourceLocation dimension = tag.contains(TAG_DIMENSION) ? ResourceLocation.tryParse(tag.getString(TAG_DIMENSION)) : null;
        return new Selection(readPos(tag, TAG_FIRST), readPos(tag, TAG_SECOND), dimension);
    }

    /**
     * Reads a block position from a nested NBT compound.
     *
     * @param tag parent tag
     * @param key nested key containing {@code x}, {@code y}, and {@code z}
     * @return position when present
     */
    private static Optional<BlockPos> readPos(CompoundTag tag, String key) {
        if (!tag.contains(key, Tag.TAG_COMPOUND)) {
            return Optional.empty();
        }
        CompoundTag pos = tag.getCompound(key);
        return Optional.of(new BlockPos(pos.getInt("x"), pos.getInt("y"), pos.getInt("z")));
    }

    /**
     * Stores a new first corner and resets any old second corner.
     *
     * @param stack     tool stack to mutate
     * @param dimension dimension id containing the selection
     * @param pos       first corner position
     */
    private static void writeFirstCorner(ItemStack stack, ResourceLocation dimension, BlockPos pos) {
        CompoundTag tag = toolTag(stack);
        tag.put(TAG_FIRST, writePos(pos));
        tag.remove(TAG_SECOND);
        tag.putString(TAG_DIMENSION, dimension.toString());
    }

    /**
     * Stores the second selection corner.
     *
     * @param stack tool stack to mutate
     * @param pos   second corner position
     */
    private static void writeSecondCorner(ItemStack stack, BlockPos pos) {
        toolTag(stack).put(TAG_SECOND, writePos(pos));
    }

    /**
     * Serializes a block position into a compact compound.
     *
     * @param pos position to serialize
     * @return compound with {@code x}, {@code y}, and {@code z}
     */
    private static CompoundTag writePos(BlockPos pos) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("x", pos.getX());
        tag.putInt("y", pos.getY());
        tag.putInt("z", pos.getZ());
        return tag;
    }

    /**
     * Clears both selection corners and the saved dimension from the tool.
     *
     * @param stack tool stack to mutate
     */
    private static void clearSelection(ItemStack stack) {
        CompoundTag tag = toolTag(stack);
        tag.remove(TAG_FIRST);
        tag.remove(TAG_SECOND);
        tag.remove(TAG_DIMENSION);
    }

    /**
     * Reads the target path for the currently selected export mode.
     *
     * @param stack tool stack to inspect
     * @return saved target path or the mode-specific default
     */
    private static String getTargetPath(ItemStack stack) {
        CompoundTag tag = readToolTag(stack);
        if (tag == null) {
            return isDataPackMode(stack) ? DEFAULT_XEI_TARGET : DEFAULT_TARGET;
        }
        String key = isDataPackMode(stack) ? TAG_XEI_TARGET : TAG_TARGET;
        String fallback = isDataPackMode(stack) ? DEFAULT_XEI_TARGET : DEFAULT_TARGET;
        return tag.contains(key) && !tag.getString(key).isBlank() ? tag.getString(key) : fallback;
    }

    /**
     * Stores the target path for the currently selected export mode.
     *
     * @param stack tool stack to mutate
     * @param path  path to store; blank values reset to the mode-specific default
     */
    private static void setTargetPath(ItemStack stack, String path) {
        boolean dataPackMode = isDataPackMode(stack);
        String key = dataPackMode ? TAG_XEI_TARGET : TAG_TARGET;
        String fallback = dataPackMode ? DEFAULT_XEI_TARGET : DEFAULT_TARGET;
        toolTag(stack).putString(key, path == null || path.isBlank() ? fallback : path.trim());
    }

    private static boolean isDataPackMode(ItemStack stack) {
        CompoundTag tag = readToolTag(stack);
        return tag != null && tag.getBoolean(TAG_DATA_PACK_MODE);
    }

    private static void setDataPackMode(ItemStack stack, boolean enabled) {
        toolTag(stack).putBoolean(TAG_DATA_PACK_MODE, enabled);
    }

    private static Component exportModeName(ItemStack stack) {
        return Component.translatable(isDataPackMode(stack)
                ? "item.mbd2.mbd_selection_export_tool.gui.mode.xei"
                : "item.mbd2.mbd_selection_export_tool.gui.mode.pattern");
    }

    /**
     * Reads the controller facing selected in the export UI.
     *
     * @param stack tool stack to inspect
     * @return saved direction, defaulting to north
     */
    private static Direction getFacing(ItemStack stack) {
        CompoundTag tag = readToolTag(stack);
        if (tag == null || !tag.contains(TAG_FACING)) {
            return Direction.NORTH;
        }
        return Direction.from3DDataValue(tag.getInt(TAG_FACING));
    }

    /**
     * Stores the controller facing selected in the export UI.
     *
     * @param stack  tool stack to mutate
     * @param facing direction to store
     */
    private static void setFacing(ItemStack stack, Direction facing) {
        toolTag(stack).putInt(TAG_FACING, facing.get3DDataValue());
    }

    private record DataPackTarget(File file, File packRoot, ResourceLocation id, String displayPath) {
    }

    private record ExternalDataBuildResult(boolean success, @Nullable TemplateMultiblockXEIData data,
                                           Component message) {
        static ExternalDataBuildResult success(TemplateMultiblockXEIData data) {
            return new ExternalDataBuildResult(true, data, Component.empty());
        }

        static ExternalDataBuildResult failure(Component message) {
            return new ExternalDataBuildResult(false, null, message);
        }

        public TemplateMultiblockXEIData data() {
            if (data == null) {
                throw new IllegalStateException("Missing external XEI data");
            }
            return data;
        }
    }

    private record Selection(Optional<BlockPos> first, Optional<BlockPos> second,
                             @Nullable ResourceLocation dimension) {
        boolean hasFirst() {
            return first.isPresent() && dimension != null;
        }

        boolean hasSecond() {
            return second.isPresent();
        }

        boolean isComplete() {
            return hasFirst() && hasSecond();
        }
    }

    record PredicateKey(String key, boolean created) {
        private static final PredicateKey ANY = new PredicateKey("any", false);
    }

    private record PatternBuildResult(boolean success, @Nullable CompoundTag patternTag, int createdPredicates,
                                      Component message) {
        static PatternBuildResult success(CompoundTag patternTag, int createdPredicates) {
            return new PatternBuildResult(true, patternTag, createdPredicates, Component.empty());
        }

        static PatternBuildResult failure(Component message) {
            return new PatternBuildResult(false, null, 0, message);
        }

        /**
         * Returns the generated pattern tag for a successful build.
         *
         * @return non-null pattern NBT
         * @throws IllegalStateException when called on a failed build result
         */
        public CompoundTag patternTag() {
            if (patternTag == null) {
                throw new IllegalStateException("Missing pattern tag");
            }
            return patternTag;
        }
    }

    private record ExportResult(Component message) {
        static ExportResult success(Component message) {
            return new ExportResult(message);
        }

        static ExportResult failure(Component message) {
            return new ExportResult(message);
        }
    }
}
