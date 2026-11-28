package com.lowdragmc.mbd2.common.machine.definition.config.event;

import com.lowdragmc.lowdraglib.gui.graphprocessor.data.parameter.ExposedParameter;
import com.lowdragmc.mbd2.common.graphprocessor.GraphParameterSet;
import com.lowdragmc.mbd2.common.machine.MBDMachine;
import net.minecraft.network.chat.Component;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.Optional;

/**
 * Base event for recipe operations that can reject work with a player-visible reason.
 * <p>
 * Event handlers may call {@link #fail(String)} or {@link #fail(Component)} to reject the operation and supply a
 * reason in one call. Graph handlers can return literal text through the {@code failure_reason} output and reject the
 * candidate through the event's normal recipe/cancel output. A reason without a rejected operation is ignored.
 */
public abstract class MachineRecipeFailureEvent extends MachineEvent {
    /**
     * Literal reason exposed to event graphs. Java and KubeJS handlers may also assign a formatted reason with
     * {@link #setFailureReason(Component)}.
     */
    @GraphParameterSet(identity = "failure_reason", displayName = "failure reason", type = String.class)
    @Nullable
    public String failureReason;

    @Nullable
    private Component failureReasonComponent;

    protected MachineRecipeFailureEvent(MBDMachine machine) {
        super(machine);
    }

    /**
     * Returns the configured formatted or literal reason, or {@code null} when no reason was supplied.
     */
    @Nullable
    public Component getFailureReason() {
        if (failureReasonComponent != null) return failureReasonComponent;
        return failureReason == null || failureReason.isBlank() ? null : Component.literal(failureReason);
    }

    /**
     * Sets a formatted or translatable reason without rejecting the operation by itself.
     *
     * @param reason reason to display when the operation is rejected; {@code null} clears it
     */
    public void setFailureReason(@Nullable Component reason) {
        this.failureReasonComponent = reason;
        this.failureReason = reason == null ? null : reason.getString();
    }

    /**
     * Sets a literal reason without rejecting the operation by itself.
     *
     * @param reason literal reason; {@code null} or blank clears it
     */
    public void setFailureReasonText(@Nullable String reason) {
        this.failureReasonComponent = null;
        this.failureReason = reason == null || reason.isBlank() ? null : reason;
    }

    /**
     * Clears both the formatted and literal reason.
     */
    public void clearFailureReason() {
        this.failureReasonComponent = null;
        this.failureReason = null;
    }

    /**
     * Rejects the operation while retaining any previously configured reason.
     */
    public void fail() {
        reject();
    }

    /**
     * Rejects the operation with a literal player-visible reason.
     */
    public void fail(@Nullable String reason) {
        setFailureReasonText(reason);
        reject();
    }

    /**
     * Rejects the operation with a formatted or translatable player-visible reason.
     */
    public void fail(@Nullable Component reason) {
        setFailureReason(reason);
        reject();
    }

    /**
     * Applies this event's normal rejection mechanism, such as clearing a recipe or cancelling the event.
     */
    protected abstract void reject();

    @Override
    public void bindParameters(Map<String, ExposedParameter> exposedParameters) {
        super.bindParameters(exposedParameters);
        // Graph processors and their exposed parameters are reused between events.
        Optional.ofNullable(exposedParameters.get("failure_reason")).ifPresent(parameter -> parameter.setValue(""));
    }

    @Override
    public void gatherParameters(Map<String, ExposedParameter> exposedParameters) {
        super.gatherParameters(exposedParameters);
        Optional.ofNullable(exposedParameters.get("failure_reason"))
                .map(ExposedParameter::getValue)
                .ifPresent(value -> {
                    if (value instanceof Component component) {
                        setFailureReason(component);
                    } else {
                        setFailureReasonText(value.toString());
                    }
                });
    }
}
