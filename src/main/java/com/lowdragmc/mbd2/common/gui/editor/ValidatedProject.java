package com.lowdragmc.mbd2.common.gui.editor;

import com.lowdragmc.lowdraglib.gui.editor.data.IProject;
import com.lowdragmc.lowdraglib.gui.editor.ui.Editor;
import com.lowdragmc.mbd2.MBD2;
import com.lowdragmc.mbd2.api.validation.DefinitionValidationReport;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;

/** Common file lifecycle for machine and recipe type projects. */
public abstract class ValidatedProject implements IProject {
    private DefinitionValidationReport lastValidation;

    public DefinitionValidationReport getLastValidation() { return lastValidation; }

    protected abstract DefinitionValidationReport validateProject(File file, CompoundTag tag);

    @Override
    public abstract ValidatedProject newEmptyProject();

    protected File sourceFile(File file) { return file; }

    protected void writeProject(File file, CompoundTag tag) throws IOException {
        MachineProject.writeCompoundTagAtomically(file, tag);
    }

    @Override
    public void saveProject(File file) { saveProjectChecked(file); }

    public boolean saveProjectChecked(File file) {
        lastValidation = null;
        try {
            var tag = serializeNBT();
            lastValidation = validateProject(file, tag);
            lastValidation.log();
            if (lastValidation.hasErrors()) return false;
            writeProject(file, tag);
            return true;
        } catch (IOException | RuntimeException e) {
            MBD2.LOGGER.error("Failed to save project {}", file, e);
            return false;
        }
    }

    @Nullable
    @Override
    public IProject loadProject(File file) {
        lastValidation = null;
        try {
            var source = sourceFile(file);
            var tag = NbtIo.read(source);
            if (tag == null) throw new IOException("Missing project data");
            lastValidation = validateProject(source, tag);
            lastValidation.log();
            if (lastValidation.hasErrors()) {
                if (Editor.INSTANCE instanceof MachineEditor editor) editor.showValidation(lastValidation);
                return null;
            }
            var project = newEmptyProject();
            project.deserializeNBT(tag);
            project.lastValidation = lastValidation;
            return project;
        } catch (IOException | RuntimeException e) {
            if (lastValidation == null) lastValidation = new DefinitionValidationReport("", file);
            lastValidation.add(DefinitionValidationReport.Severity.ERROR, "$", "project_load_failed", e.toString());
            if (Editor.INSTANCE instanceof MachineEditor editor) editor.showValidation(lastValidation);
            MBD2.LOGGER.error("Failed to load project {}", file, e);
            return null;
        }
    }
}
