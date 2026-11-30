package com.lowdragmc.mbd2.common.gui.editor;

import com.lowdragmc.mbd2.common.gui.editor.multiblock.BlockPlaceholder;
import com.mojang.datafixers.util.Either;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.Tag;

import java.io.File;
import java.util.*;

final class PlaceholderCodec {
    private PlaceholderCodec() {
    }

    /**
     * Serializes the placeholder grid using indexed holders and predicate references.
     *
     * <p>Repeated placeholder instances and predicate references are stored once and addressed by integer indices in
     * the pattern grid, keeping large multiblock patterns compact.</p>
     *
     * @param blockPlaceholders non-empty 3D placeholder grid
     * @return placeholder compound containing dimensions, holder table, predicate table, and pattern indices
     */
    public static CompoundTag serializeBlockPlaceholders(BlockPlaceholder[][][] blockPlaceholders) {
        var placeholders = new ArrayList<BlockPlaceholder>();
        var placeHolderMap = new HashMap<BlockPlaceholder, Integer>();
        var placeHolderIndex = new ArrayList<Integer>();
        var predicates = new ArrayList<Either<String, File>>();
        var predicateMap = new HashMap<Either<String, File>, Integer>();
        for (BlockPlaceholder[][] blockPlaceholder : blockPlaceholders) {
            for (BlockPlaceholder[] value : blockPlaceholder) {
                for (BlockPlaceholder holder : value) {
                    if (holder != null) {
                        if (!placeHolderMap.containsKey(holder)) {
                            placeHolderMap.put(holder, placeholders.size());
                            placeholders.add(holder);
                        }
                        placeHolderIndex.add(placeHolderMap.get(holder));
                    } else {
                        placeHolderIndex.add(-1);
                    }
                }
            }
        }
        var placeHoldersTag = new CompoundTag();
        var placeHoldersListTag = new ListTag();
        for (BlockPlaceholder placeholder : placeholders) {
            placeHoldersListTag.add(serializeIndexedHolder(placeholder, predicates, predicateMap));
        }
        placeHoldersTag.put("holders", placeHoldersListTag);
        var predicatesTag = new ListTag();
        for (var predicate : predicates) {
            predicatesTag.add(serializePredicateReference(predicate));
        }
        placeHoldersTag.put("predicates", predicatesTag);
        placeHoldersTag.putInt("x", blockPlaceholders.length);
        placeHoldersTag.putInt("y", blockPlaceholders[0].length);
        placeHoldersTag.putInt("z", blockPlaceholders[0][0].length);
        placeHoldersTag.put("pattern", serializePlaceholderPattern(placeHolderIndex, blockPlaceholders.length, blockPlaceholders[0].length, blockPlaceholders[0][0].length));
        return placeHoldersTag;
    }

    private static CompoundTag serializeIndexedHolder(BlockPlaceholder placeholder,
                                                      List<Either<String, File>> predicates,
                                                      Map<Either<String, File>, Integer> predicateMap) {
        var tag = new CompoundTag();
        tag.putIntArray("predicates", placeholder.getPredicates().stream()
                .mapToInt(predicate -> predicateMap.computeIfAbsent(predicate, key -> {
                    predicates.add(key);
                    return predicates.size() - 1;
                }))
                .toArray());
        tag.putBoolean("isController", placeholder.isController());
        tag.putInt("facing", placeholder.getFacing().get3DDataValue());
        return tag;
    }

    private static CompoundTag serializePredicateReference(Either<String, File> predicate) {
        return predicate.map(l -> {
            var tag = new CompoundTag();
            tag.putString("key", l);
            tag.putString("type", "builtin");
            return tag;
        }, r -> {
            var tag = new CompoundTag();
            tag.putString("key", r.getPath());
            tag.putString("type", "project");
            return tag;
        });
    }

    private static ListTag serializePlaceholderPattern(List<Integer> placeHolderIndex, int xSize, int ySize, int zSize) {
        var patternTag = new ListTag();
        var index = 0;
        for (int x = 0; x < xSize; x++) {
            var xTag = new ListTag();
            for (int y = 0; y < ySize; y++) {
                var row = new int[zSize];
                for (int z = 0; z < zSize; z++) {
                    row[z] = placeHolderIndex.get(index++);
                }
                xTag.add(new IntArrayTag(row));
            }
            patternTag.add(xTag);
        }
        return patternTag;
    }

    /**
     * Deserializes a placeholder grid from the indexed placeholder format.
     *
     * @param placeHoldersTag   serialized placeholder compound
     * @param predicateResource predicate resource used to resolve placeholder references
     * @return reconstructed 3D placeholder grid
     */
    public static BlockPlaceholder[][][] deserializeBlockPlaceholders(CompoundTag placeHoldersTag, PredicateResource predicateResource) {
        if (placeHoldersTag == null || predicateResource == null) {
            throw new IllegalArgumentException("Placeholder data or predicate resource is missing");
        }
        if (!placeHoldersTag.contains("holders", Tag.TAG_LIST)) {
            throw new IllegalArgumentException("Placeholder data is missing its holders list");
        }
        var holdersValue = placeHoldersTag.get("holders");
        if (!(holdersValue instanceof ListTag holders) || !allCompounds(holders)) {
            throw new IllegalArgumentException("Placeholder holders must be a compound list");
        }
        var placeHoldersListTag = holders;
        var predicateRefs = deserializePredicateReferences(placeHoldersTag);
        var x = requireDimension(placeHoldersTag, "x", "placeholder");
        var y = requireDimension(placeHoldersTag, "y", "placeholder");
        var z = requireDimension(placeHoldersTag, "z", "placeholder");
        var pattern = deserializePlaceholderPattern(placeHoldersTag, x, y, z);
        var blockPlaceholders = new BlockPlaceholder[x][y][z];
        for (int i = 0; i < pattern.length; i++) {
            var index = pattern[i];
            if (index < -1 || index >= placeHoldersListTag.size()) {
                throw new IllegalArgumentException("Placeholder index " + index + " is outside the holders list");
            }
            var holder = index == -1 ? BlockPlaceholder.create(predicateResource, Either.left("any")) :
                    deserializeHolder(predicateResource, placeHoldersListTag.getCompound(index), predicateRefs);
            blockPlaceholders[i / (y * z)][(i / z) % y][i % z] = holder;
        }
        return blockPlaceholders;
    }

    private static List<Either<String, File>> deserializePredicateReferences(CompoundTag placeHoldersTag) {
        var predicates = new ArrayList<Either<String, File>>();
        if (!placeHoldersTag.contains("predicates")) {
            return predicates;
        }
        if (!(placeHoldersTag.get("predicates") instanceof ListTag predicatesTag) || !allCompounds(predicatesTag)) {
            throw new IllegalArgumentException("Placeholder predicates must be a compound list");
        }
        for (var tag : predicatesTag) {
            var compoundTag = (CompoundTag) tag;
            predicates.add(deserializePredicateReference(compoundTag));
        }
        return predicates;
    }

    private static Either<String, File> deserializePredicateReference(CompoundTag tag) {
        var key = tag.getString("key");
        var type = tag.getString("type");
        if (key.isBlank()) {
            throw new IllegalArgumentException("Placeholder predicate reference has no key");
        }
        if ("project".equals(type)) {
            return Either.right(new File(key));
        }
        if ("builtin".equals(type)) {
            return Either.left(key);
        }
        throw new IllegalArgumentException("Unknown placeholder predicate reference type: " + type);
    }

    private static BlockPlaceholder deserializeHolder(PredicateResource predicateResource,
                                                      CompoundTag tag,
                                                      List<Either<String, File>> predicateRefs) {
        if (hasIndexedPredicates(tag) && tag.contains("isController") && tag.contains("facing")) {
            if (!(tag.get("isController") instanceof NumericTag)) {
                throw new IllegalArgumentException("Holder controller flag is not numeric");
            }
            var holder = BlockPlaceholder.create(predicateResource);
            for (int predicateIndex : requireIntArray(tag, "predicates", "holder predicates")) {
                if (predicateIndex < 0 || predicateIndex >= predicateRefs.size()) {
                    throw new IllegalArgumentException("Holder predicate index " + predicateIndex + " is invalid");
                }
                holder.getPredicates().add(predicateRefs.get(predicateIndex));
            }
            holder.setController(getBooleanCompat(tag, "isController"));
            var facing = requireInt(tag, "facing", "holder facing");
            if (facing < 0 || facing >= Direction.values().length) {
                throw new IllegalArgumentException("Holder facing value is invalid: " + facing);
            }
            holder.setFacing(Direction.from3DDataValue(facing));
            return holder;
        }
        if (tag.contains("facing")) {
            var facing = requireInt(tag, "facing", "holder facing");
            if (facing < 0 || facing >= Direction.values().length) {
                throw new IllegalArgumentException("Holder facing value is invalid: " + facing);
            }
        }
        return BlockPlaceholder.fromTag(predicateResource, tag);
    }

    /**
     * Distinguishes indexed predicate references from the inline string/compound lists used by legacy projects.
     */
    private static boolean hasIndexedPredicates(CompoundTag tag) {
        var predicates = tag.get("predicates");
        return predicates instanceof IntArrayTag ||
                predicates instanceof ListTag list && list.stream().allMatch(NumericTag.class::isInstance);
    }

    private static int[] deserializePlaceholderPattern(CompoundTag placeHoldersTag, int xSize, int ySize, int zSize) {
        long cellCount = (long) xSize * ySize * zSize;
        if (cellCount > PatternLimits.MAX_PATTERN_CELLS || cellCount > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Placeholder grid is too large");
        }
        if (placeHoldersTag.contains("pattern", Tag.TAG_INT_ARRAY)) {
            var flat = placeHoldersTag.getIntArray("pattern");
            if (flat.length != cellCount) {
                throw new IllegalArgumentException("Flattened placeholder pattern length does not match its dimensions");
            }
            return flat;
        }
        if (!(placeHoldersTag.get("pattern") instanceof ListTag patternTag) || patternTag.size() != xSize) {
            throw new IllegalArgumentException("Placeholder pattern must contain one x-slice per dimension");
        }
        var pattern = new int[(int) cellCount];
        var index = 0;
        for (int x = 0; x < xSize; x++) {
            if (!(patternTag.get(x) instanceof ListTag xTag) || xTag.size() != ySize) {
                throw new IllegalArgumentException("Placeholder pattern y-slice does not match its dimensions at x=" + x);
            }
            for (int y = 0; y < ySize; y++) {
                var row = requireIntArray(xTag.get(y), "placeholder pattern row " + x + "," + y);
                if (row.length != zSize) {
                    throw new IllegalArgumentException("Placeholder pattern row does not match its z dimension at x=" + x + ", y=" + y);
                }
                for (int value : row) {
                    if (value < -1) {
                        throw new IllegalArgumentException("Placeholder pattern contains an invalid index: " + value);
                    }
                    pattern[index++] = value;
                }
            }
        }
        return pattern;
    }

    static boolean allCompounds(ListTag list) {
        for (Tag tag : list) {
            if (!(tag instanceof CompoundTag)) {
                return false;
            }
        }
        return true;
    }

    static int requireDimension(CompoundTag tag, String key, String context) {
        var value = requireInt(tag, key, context + " " + key);
        if (value <= 0 || value > PatternLimits.MAX_PATTERN_AXIS_SIZE) {
            throw new IllegalArgumentException("Invalid " + context + " dimension " + key + ": " + value);
        }
        return value;
    }

    private static int requireInt(CompoundTag tag, String key, String context) {
        if (!tag.contains(key)) {
            throw new IllegalArgumentException("Missing " + context);
        }
        var value = tag.get(key);
        if (!(value instanceof NumericTag numericTag)) {
            throw new IllegalArgumentException("Non-numeric " + context);
        }
        var number = numericTag.getAsDouble();
        if (!Double.isFinite(number) || number != Math.rint(number) || number < Integer.MIN_VALUE || number > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Invalid integer " + context);
        }
        return numericTag.getAsInt();
    }

    static int[] requireIntArray(CompoundTag tag, String key, String context) {
        if (!tag.contains(key)) {
            throw new IllegalArgumentException("Missing " + context);
        }
        return requireIntArray(tag.get(key), context);
    }

    static int[] requireIntArray(Tag tag, String context) {
        if (tag instanceof IntArrayTag intArrayTag) {
            return intArrayTag.getAsIntArray();
        }
        if (!(tag instanceof ListTag listTag)) {
            throw new IllegalArgumentException("" + context + " must be an integer array or numeric list");
        }
        var values = new int[listTag.size()];
        for (int i = 0; i < listTag.size(); i++) {
            var entry = listTag.get(i);
            if (!(entry instanceof NumericTag numericTag)) {
                throw new IllegalArgumentException(context + " contains a non-numeric value at index " + i);
            }
            var number = numericTag.getAsDouble();
            if (!Double.isFinite(number) || number != Math.rint(number) || number < Integer.MIN_VALUE || number > Integer.MAX_VALUE) {
                throw new IllegalArgumentException(context + " contains an invalid integer at index " + i);
            }
            values[i] = numericTag.getAsInt();
        }
        return values;
    }

    static void validateShapeInfo(CompoundTag tag, String context) {
        var x = requireDimension(tag, "x", context);
        var y = requireDimension(tag, "y", context);
        var z = requireDimension(tag, "z", context);
        var cells = (long) x * y * z;
        if (cells > PatternLimits.MAX_PATTERN_CELLS) {
            throw new IllegalArgumentException(context + " is too large");
        }
        if (!(tag.get("blocks") instanceof ListTag blocks) || !allCompounds(blocks) || blocks.size() != cells) {
            throw new IllegalArgumentException(context + " blocks do not match its dimensions");
        }
        for (int i = 0; i < blocks.size(); i++) {
            var block = (CompoundTag) blocks.get(i);
            if (block.contains("facing")) {
                if (!(block.get("facing") instanceof StringTag facingTag) || Direction.byName(facingTag.getAsString()) == null) {
                    throw new IllegalArgumentException(context + " contains an invalid controller facing at block " + i);
                }
            }
        }
        if (tag.contains("description")) {
            if (!(tag.get("description") instanceof ListTag description) ||
                    !description.stream().allMatch(StringTag.class::isInstance)) {
                throw new IllegalArgumentException(context + " description must be a string list");
            }
        }
    }

    /**
     * Reads an integer array from a compound in either modern int-array or legacy numeric-list form.
     *
     * @param tag compound containing the value
     * @param key value key
     * @return decoded integers, or an empty array when absent or incompatible
     */
    public static int[] getIntArrayCompat(CompoundTag tag, String key) {
        return tag.contains(key) ? getIntArrayCompat(tag.get(key)) : new int[0];
    }

    /**
     * Decodes an integer array from an NBT tag.
     *
     * @param tag int-array or numeric-list tag
     * @return decoded integers, or an empty array for unsupported tag types
     */
    public static int[] getIntArrayCompat(Tag tag) {
        if (tag instanceof IntArrayTag intArrayTag) {
            return intArrayTag.getAsIntArray();
        }
        if (tag instanceof ListTag listTag) {
            var values = new int[listTag.size()];
            for (int i = 0; i < listTag.size(); i++) {
                Tag entry = listTag.get(i);
                values[i] = entry instanceof NumericTag numericTag ? numericTag.getAsInt() : 0;
            }
            return values;
        }
        return new int[0];
    }

    /**
     * Reads a boolean from either a normal boolean tag or a legacy numeric tag.
     *
     * @param tag compound containing the value
     * @param key value key
     * @return decoded boolean, defaulting to {@code false} when absent
     */
    public static boolean getBooleanCompat(CompoundTag tag, String key) {
        if (!tag.contains(key)) {
            return false;
        }
        Tag value = tag.get(key);
        if (value instanceof NumericTag numericTag) {
            return numericTag.getAsInt() != 0;
        }
        return tag.getBoolean(key);
    }
}
