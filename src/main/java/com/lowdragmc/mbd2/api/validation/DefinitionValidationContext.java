package com.lowdragmc.mbd2.api.validation;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/** The serialized configuration is authoritative even before Forge constructs the runtime factories. */
public record DefinitionValidationContext(DefinitionValidationReport report, String path, CompoundTag tag) {
    public DefinitionValidationContext child(String field, CompoundTag value) {
        return new DefinitionValidationContext(report, fieldPath(field), value);
    }

    public void error(String field, String code, String message) {
        report.add(DefinitionValidationReport.Severity.ERROR, fieldPath(field), code, message);
    }

    public void warning(String field, String code, String message) {
        report.add(DefinitionValidationReport.Severity.WARNING, fieldPath(field), code, message);
    }

    public ListTag list(String field, int elementType) {
        if (!tag.contains(field)) return new ListTag();
        if (tag.get(field) instanceof ListTag list && (list.isEmpty() || list.getElementType() == elementType)) return list;
        error(field, "invalid_list", "Unexpected list or element type");
        return new ListTag();
    }

    public DefinitionValidationContext compound(String field) {
        if (tag.contains(field) && !tag.contains(field, Tag.TAG_COMPOUND)) {
            error(field, "invalid_compound", "Expected a compound");
        }
        return child(field, tag.getCompound(field));
    }

    private String fieldPath(String field) {
        if (path.isEmpty()) return field;
        return field.isEmpty() ? path : path + "." + field;
    }
}
