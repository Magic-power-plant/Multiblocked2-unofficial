package com.lowdragmc.mbd2.common.gui.editor;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import net.minecraft.nbt.ByteArrayTag;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.EndTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.ShortTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;

final class NbtJsonCodec {
    private NbtJsonCodec() {
    }

    private static final Gson PATTERN_GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String JSON_TYPE_TABLE_KEY = "__mbd2_nbt_types";
    /** Version 1 row encoding: {@code {"rle":[value,count,...]}}. */
    private static final String JSON_PATTERN_RLE_KEY = "rle";

    static void writePatternJson(Writer writer, CompoundTag patternTag) throws IOException {
        var typeTable = new JsonObject();
        JsonElement json = tagToJson(patternTag, "", typeTable);
        compressPatternRows(json, typeTable);
        if (json.isJsonObject()) {
            var root = json.getAsJsonObject();
            if (root.has(JSON_TYPE_TABLE_KEY)) {
                throw new IOException("Pattern data uses reserved JSON metadata key: " + JSON_TYPE_TABLE_KEY);
            }
            if (typeTable.size() > 0) {
                root.add(JSON_TYPE_TABLE_KEY, typeTable);
            }
        }
        PATTERN_GSON.toJson(json, writer);
    }

    static CompoundTag readPatternJson(Reader reader) throws IOException {
        try {
            JsonElement json = JsonParser.parseReader(reader);
            expandCompressedPatternRows(json);
            Tag tag = jsonToTag(json);
            if (!(tag instanceof CompoundTag compoundTag)) {
                throw new IOException("Multiblock pattern json root must be an object");
            }
            return compoundTag;
        } catch (IOException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IOException("Invalid multiblock pattern JSON", e);
        }
    }

    private static void compressPatternRows(JsonElement json, JsonObject typeTable) {
        if (!json.isJsonObject()) {
            return;
        }
        var root = json.getAsJsonObject();
        var placeholdersElement = root.get("placeholders");
        if (placeholdersElement == null || !placeholdersElement.isJsonObject()) {
            return;
        }
        var placeholders = placeholdersElement.getAsJsonObject();
        var patternElement = placeholders.get("pattern");
        if (patternElement == null || !patternElement.isJsonArray()) {
            return;
        }
        JsonArray pattern = patternElement.getAsJsonArray();
        for (int x = 0; x < pattern.size(); x++) {
            var xElement = pattern.get(x);
            if (!xElement.isJsonArray()) {
                continue;
            }
            JsonArray xTag = xElement.getAsJsonArray();
            for (int y = 0; y < xTag.size(); y++) {
                JsonElement rowElement = xTag.get(y);
                if (!rowElement.isJsonArray()) {
                    continue;
                }
                JsonArray row = rowElement.getAsJsonArray();
                if (row.isEmpty() || !row.asList().stream().allMatch(NbtJsonCodec::isJsonInteger)) {
                    continue;
                }
                int value = row.get(0).getAsInt();
                int runLength = 1;
                JsonArray runs = null;
                for (int z = 1; z < row.size(); z++) {
                    int nextValue = row.get(z).getAsInt();
                    if (nextValue == value) {
                        runLength++;
                    } else {
                        if (runs == null) {
                            runs = new JsonArray();
                        }
                        runs.add(value);
                        runs.add(runLength);
                        value = nextValue;
                        runLength = 1;
                    }
                }
                // Drop metadata made obsolete by scalar/RLE compression.
                String rowPath = childPath(childPath(childPath(childPath("", "placeholders"), "pattern"), x), y);
                if (runs == null) {
                    removeTypeEntries(typeTable, rowPath);
                    xTag.set(y, new JsonPrimitive(value));
                    continue;
                }
                runs.add(value);
                runs.add(runLength);
                // A row with no equal adjacent values cannot benefit from run-length encoding.
                if (runs.size() != row.size() * 2) {
                    var rleRow = new JsonObject();
                    rleRow.add(JSON_PATTERN_RLE_KEY, runs);
                    // Numbers and the marker are ASCII, so compact character counts are also UTF-8 byte counts.
                    if (rleRow.toString().length() < row.toString().length()) {
                        removeTypeEntries(typeTable, rowPath);
                        xTag.set(y, rleRow);
                    }
                }
            }
        }
    }

    private static void expandCompressedPatternRows(JsonElement json) {
        if (!json.isJsonObject()) {
            return;
        }
        var root = json.getAsJsonObject();
        var placeholdersElement = root.get("placeholders");
        if (placeholdersElement == null || !placeholdersElement.isJsonObject()) {
            return;
        }
        var placeholders = placeholdersElement.getAsJsonObject();
        var patternElement = placeholders.get("pattern");
        if (patternElement == null || !patternElement.isJsonArray()) {
            return;
        }
        int zSize = placeholders.has("z") && isJsonInteger(placeholders.get("z")) ? placeholders.get("z").getAsInt() : 0;
        if (zSize < 0 || zSize > PatternLimits.MAX_PATTERN_AXIS_SIZE) {
            throw new IllegalArgumentException("Compressed pattern row width is invalid: " + zSize);
        }
        JsonArray pattern = patternElement.getAsJsonArray();
        if (pattern.size() > PatternLimits.MAX_PATTERN_AXIS_SIZE) {
            if (pattern.size() <= PatternLimits.MAX_PATTERN_CELLS && pattern.asList().stream().allMatch(NbtJsonCodec::isJsonInteger)) return;
            throw new IllegalArgumentException("Compressed pattern contains too many x-slices");
        }
        long cells = 0;
        for (int x = 0; x < pattern.size(); x++) {
            JsonElement xElement = pattern.get(x);
            if (!xElement.isJsonArray()) {
                continue;
            }
            JsonArray xTag = xElement.getAsJsonArray();
            if (xTag.size() > PatternLimits.MAX_PATTERN_AXIS_SIZE) {
                throw new IllegalArgumentException("Compressed pattern contains too many y-slices");
            }
            cells += (long) xTag.size() * zSize;
            if (cells > PatternLimits.MAX_PATTERN_CELLS) {
                throw new IllegalArgumentException("Expanded placeholder grid is too large");
            }
            for (int y = 0; y < xTag.size(); y++) {
                JsonElement rowElement = xTag.get(y);
                if (isJsonInteger(rowElement)) {
                    JsonArray row = new JsonArray();
                    int value = rowElement.getAsInt();
                    for (int z = 0; z < zSize; z++) {
                        row.add(value);
                    }
                    xTag.set(y, row);
                } else if (rowElement != null && rowElement.isJsonObject()) {
                    xTag.set(y, expandRleRow(rowElement.getAsJsonObject(), zSize, x, y));
                }
            }
        }
    }

    private static JsonArray expandRleRow(JsonObject rleRow, int zSize, int x, int y) {
        String location = " at " + x + "," + y;
        if (rleRow.size() != 1 || !rleRow.has(JSON_PATTERN_RLE_KEY)) {
            throw new IllegalArgumentException("Compressed pattern row must contain only an rle array" + location);
        }
        JsonArray runs = requireJsonArray(rleRow.get(JSON_PATTERN_RLE_KEY), "placeholder pattern rle row" + location);
        if (runs.isEmpty() || runs.size() % 2 != 0 || runs.size() / 2 > zSize) {
            throw new IllegalArgumentException("Compressed pattern rle run count is invalid" + location);
        }
        var row = new JsonArray();
        int expandedSize = 0;
        for (int i = 0; i < runs.size(); i += 2) {
            JsonElement valueElement = runs.get(i);
            JsonElement countElement = runs.get(i + 1);
            if (!isJsonInteger(valueElement) || !isJsonInteger(countElement)) {
                throw new IllegalArgumentException("Compressed pattern rle values and counts must be integers" + location);
            }
            int value = valueElement.getAsInt();
            int count = countElement.getAsInt();
            if (count <= 0 || count > zSize - expandedSize) {
                throw new IllegalArgumentException("Compressed pattern rle row width is invalid" + location);
            }
            for (int z = 0; z < count; z++) {
                row.add(value);
            }
            expandedSize += count;
        }
        if (expandedSize != zSize) {
            throw new IllegalArgumentException("Compressed pattern rle row does not match its z dimension" + location);
        }
        return row;
    }

    private static Tag jsonToTag(JsonElement json) {
        if (json != null && json.isJsonObject()) {
            var root = json.getAsJsonObject();
            var typeTableElement = root.get(JSON_TYPE_TABLE_KEY);
            if (typeTableElement != null && typeTableElement.isJsonObject()) {
                var typeTable = typeTableElement.getAsJsonObject();
                root.remove(JSON_TYPE_TABLE_KEY);
                return jsonToTag(root, "", typeTable);
            }
        }
        return jsonToTag(json, "", null);
    }

    private static Tag jsonToTag(JsonElement json, String path, @Nullable JsonObject typeTable) {
        var declaredType = typeTable == null ? null : getDeclaredType(typeTable, path);
        if (declaredType != null) {
            return jsonToDeclaredTag(json, path, declaredType, typeTable);
        }
        if (json == null || json.isJsonNull()) {
            return StringTag.valueOf("");
        }
        if (json.isJsonObject()) {
            var tag = new CompoundTag();
            JsonObject object = json.getAsJsonObject();
            for (var entry : object.entrySet()) {
                tag.put(entry.getKey(), jsonToTag(entry.getValue(), childPath(path, entry.getKey()), typeTable));
            }
            return tag;
        }
        if (json.isJsonArray()) {
            JsonArray array = json.getAsJsonArray();
            if (array.isEmpty()) {
                return new ListTag();
            }
            if (array.asList().stream().allMatch(NbtJsonCodec::isJsonInteger)) {
                var integerValues = array.asList().stream().map(NbtJsonCodec::parseJsonInteger).toList();
                if (integerValues.stream().allMatch(NbtJsonCodec::fitsInt)) {
                    return new IntArrayTag(integerValues.stream().mapToInt(BigInteger::intValue).toArray());
                }
                if (integerValues.stream().allMatch(NbtJsonCodec::fitsLong)) {
                    return new LongArrayTag(integerValues.stream().mapToLong(BigInteger::longValue).toArray());
                }
                throw new IllegalArgumentException("JSON integer array contains a value outside the NBT long range at " + path);
            }
            var tag = new ListTag();
            for (int i = 0; i < array.size(); i++) {
                tag.add(jsonToTag(array.get(i), childPath(path, i), typeTable));
            }
            return tag;
        }
        var primitive = json.getAsJsonPrimitive();
        if (primitive.isBoolean()) {
            return ByteTag.valueOf(primitive.getAsBoolean() ? (byte) 1 : (byte) 0);
        }
        if (primitive.isNumber()) {
            var number = parseJsonNumber(primitive);
            try {
                var integer = number.toBigIntegerExact();
                if (fitsInt(integer)) {
                    return IntTag.valueOf(integer.intValue());
                }
                if (fitsLong(integer)) {
                    return LongTag.valueOf(integer.longValue());
                }
                throw new IllegalArgumentException("JSON integer is outside the NBT long range at " + path);
            } catch (ArithmeticException ignored) {
                double doubleValue = number.doubleValue();
                if (!Double.isFinite(doubleValue)) {
                    throw new IllegalArgumentException("JSON number is outside the NBT double range at " + path);
                }
                float floatValue = (float) doubleValue;
                return (double) floatValue == doubleValue ? FloatTag.valueOf(floatValue) : DoubleTag.valueOf(doubleValue);
            }
        }
        return StringTag.valueOf(primitive.getAsString());
    }

    private static Tag jsonToDeclaredTag(JsonElement json, String path, String type, JsonObject typeTable) {
        return switch (type) {
            case "byte" -> ByteTag.valueOf((byte) requireJsonIntegral(json, path, Byte.MIN_VALUE, Byte.MAX_VALUE));
            case "short" -> ShortTag.valueOf((short) requireJsonIntegral(json, path, Short.MIN_VALUE, Short.MAX_VALUE));
            case "int" -> IntTag.valueOf((int) requireJsonIntegral(json, path, Integer.MIN_VALUE, Integer.MAX_VALUE));
            case "long" -> LongTag.valueOf(requireJsonIntegral(json, path, Long.MIN_VALUE, Long.MAX_VALUE));
            case "float" -> FloatTag.valueOf(requireJsonFloat(json, path));
            case "double" -> DoubleTag.valueOf(requireJsonDouble(json, path));
            case "string" -> StringTag.valueOf(requireJsonPrimitive(json, path).getAsString());
            case "byte_array" -> {
                var array = requireJsonArray(json, path);
                var values = new byte[array.size()];
                for (int i = 0; i < array.size(); i++) {
                    values[i] = (byte) requireJsonIntegral(array.get(i), childPath(path, i), Byte.MIN_VALUE, Byte.MAX_VALUE);
                }
                yield new ByteArrayTag(values);
            }
            case "int_array" -> new IntArrayTag(requireJsonArray(json, path).asList().stream()
                    .mapToInt(element -> (int) requireJsonIntegral(element, path, Integer.MIN_VALUE, Integer.MAX_VALUE)).toArray());
            case "long_array" -> new LongArrayTag(requireJsonArray(json, path).asList().stream()
                    .mapToLong(element -> requireJsonIntegral(element, path, Long.MIN_VALUE, Long.MAX_VALUE)).toArray());
            case "list" -> {
                var array = requireJsonArray(json, path);
                var list = new ListTag();
                for (int i = 0; i < array.size(); i++) {
                    list.add(jsonToTag(array.get(i), childPath(path, i), typeTable));
                }
                yield list;
            }
            default -> throw new IllegalArgumentException("Unknown NBT JSON type '" + type + "' at " + path);
        };
    }

    private static String getDeclaredType(JsonObject typeTable, String path) {
        var value = typeTable.get(path);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : null;
    }

    private static JsonPrimitive requireJsonPrimitive(JsonElement json, String path) {
        if (json == null || !json.isJsonPrimitive()) {
            throw new IllegalArgumentException("Expected JSON primitive at " + path);
        }
        return json.getAsJsonPrimitive();
    }

    private static JsonArray requireJsonArray(JsonElement json, String path) {
        if (json == null || !json.isJsonArray()) {
            throw new IllegalArgumentException("Expected JSON array at " + path);
        }
        return json.getAsJsonArray();
    }

    private static long requireJsonIntegral(JsonElement json, String path, long min, long max) {
        var value = parseJsonInteger(json);
        if (value.compareTo(BigInteger.valueOf(min)) < 0 || value.compareTo(BigInteger.valueOf(max)) > 0) {
            throw new IllegalArgumentException("JSON integer is outside the expected range at " + path);
        }
        return value.longValue();
    }

    private static float requireJsonFloat(JsonElement json, String path) {
        var primitive = requireJsonPrimitive(json, path);
        if (!primitive.isNumber()) {
            throw new IllegalArgumentException("Expected JSON number at " + path);
        }
        var value = Float.parseFloat(primitive.getAsString());
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException("JSON float is not finite at " + path);
        }
        return value;
    }

    private static double requireJsonDouble(JsonElement json, String path) {
        var primitive = requireJsonPrimitive(json, path);
        if (!primitive.isNumber()) {
            throw new IllegalArgumentException("Expected JSON number at " + path);
        }
        var value = Double.parseDouble(primitive.getAsString());
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("JSON double is not finite at " + path);
        }
        return value;
    }

    private static BigInteger parseJsonInteger(JsonElement element) {
        var primitive = requireJsonPrimitive(element, "number");
        if (!primitive.isNumber()) {
            throw new IllegalArgumentException("Expected JSON integer");
        }
        try {
            return new BigDecimal(primitive.getAsString()).toBigIntegerExact();
        } catch (NumberFormatException | ArithmeticException e) {
            throw new IllegalArgumentException("Expected JSON integer", e);
        }
    }

    private static BigDecimal parseJsonNumber(JsonPrimitive primitive) {
        try {
            return new BigDecimal(primitive.getAsString());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid JSON number", e);
        }
    }

    private static boolean fitsInt(BigInteger value) {
        return value.compareTo(BigInteger.valueOf(Integer.MIN_VALUE)) >= 0 &&
                value.compareTo(BigInteger.valueOf(Integer.MAX_VALUE)) <= 0;
    }

    private static boolean fitsLong(BigInteger value) {
        return value.compareTo(BigInteger.valueOf(Long.MIN_VALUE)) >= 0 &&
                value.compareTo(BigInteger.valueOf(Long.MAX_VALUE)) <= 0;
    }

    private static String childPath(String path, String key) {
        return path + "/" + key.replace("~", "~0").replace("/", "~1");
    }

    private static String childPath(String path, int index) {
        return path + "/" + index;
    }

    private static void removeTypeEntries(JsonObject typeTable, String path) {
        if ("int_array".equals(getDeclaredType(typeTable, path))) {
            // Exporter rows are IntArrayTags, which cannot have typed descendants. This is the hot O(1) path.
            typeTable.remove(path);
            return;
        }
        // Legacy numeric lists may declare types for their children, so retain the original subtree cleanup for them.
        var keys = new ArrayList<String>();
        String childPrefix = path + "/";
        for (var key : typeTable.keySet()) {
            if (key.equals(path) || key.startsWith(childPrefix)) {
                keys.add(key);
            }
        }
        keys.forEach(typeTable::remove);
    }

    private static JsonElement tagToJson(Tag tag, String path, JsonObject typeTable) {
        if (tag instanceof CompoundTag compoundTag) {
            var object = new JsonObject();
            for (var key : compoundTag.getAllKeys()) {
                object.add(key, tagToJson(compoundTag.get(key), childPath(path, key), typeTable));
            }
            return object;
        }
        if (tag instanceof ListTag listTag) {
            typeTable.addProperty(path, "list");
            var array = new JsonArray();
            for (int i = 0; i < listTag.size(); i++) {
                array.add(tagToJson(listTag.get(i), childPath(path, i), typeTable));
            }
            return array;
        }
        if (tag instanceof ByteArrayTag byteArrayTag) {
            typeTable.addProperty(path, "byte_array");
            var array = new JsonArray();
            for (byte value : byteArrayTag.getAsByteArray()) {
                array.add(value);
            }
            return array;
        }
        if (tag instanceof IntArrayTag intArrayTag) {
            typeTable.addProperty(path, "int_array");
            var array = new JsonArray();
            for (int value : intArrayTag.getAsIntArray()) {
                array.add(value);
            }
            return array;
        }
        if (tag instanceof LongArrayTag longArrayTag) {
            typeTable.addProperty(path, "long_array");
            var array = new JsonArray();
            for (long value : longArrayTag.getAsLongArray()) {
                array.add(value);
            }
            return array;
        }
        if (tag instanceof ByteTag byteTag) {
            typeTable.addProperty(path, "byte");
            return new JsonPrimitive(byteTag.getAsByte());
        }
        if (tag instanceof ShortTag shortTag) {
            typeTable.addProperty(path, "short");
            return new JsonPrimitive(shortTag.getAsShort());
        }
        if (tag instanceof IntTag intTag) {
            typeTable.addProperty(path, "int");
            return new JsonPrimitive(intTag.getAsInt());
        }
        if (tag instanceof LongTag longTag) {
            typeTable.addProperty(path, "long");
            return new JsonPrimitive(longTag.getAsLong());
        }
        if (tag instanceof FloatTag floatTag) {
            typeTable.addProperty(path, "float");
            return new JsonPrimitive(floatTag.getAsFloat());
        }
        if (tag instanceof DoubleTag doubleTag) {
            typeTable.addProperty(path, "double");
            return new JsonPrimitive(doubleTag.getAsDouble());
        }
        if (tag instanceof StringTag stringTag) {
            typeTable.addProperty(path, "string");
            return new JsonPrimitive(stringTag.getAsString());
        }
        if (tag instanceof EndTag) {
            throw new IllegalArgumentException("EndTag cannot be encoded in a multiblock pattern JSON object");
        }
        throw new IllegalArgumentException("Unsupported NBT tag in multiblock pattern JSON: " + tag.getClass().getName());
    }

    private static boolean isJsonInteger(JsonElement element) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            return false;
        }
        try {
            return fitsInt(parseJsonInteger(element));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
