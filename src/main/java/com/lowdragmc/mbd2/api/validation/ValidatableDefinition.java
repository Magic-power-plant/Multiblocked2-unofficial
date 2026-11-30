package com.lowdragmc.mbd2.api.validation;

public interface ValidatableDefinition {
    /** Inspect context.tag() without mutating it. Startup can invoke this on a factory prototype before deserialization. */
    default void validate(DefinitionValidationContext context) {
    }
}
