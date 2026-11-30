package com.lowdragmc.mbd2.api.validation;

import com.lowdragmc.mbd2.MBD2;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** Diagnostics for a single machine or recipe type project, before it is published. */
public final class DefinitionValidationReport {
    public enum Severity { WARNING, ERROR }

    public record Issue(Severity severity, String path, String code, String message) {
        @Override
        public String toString() {
            return severity + " [" + code + "] " + path + ": " + message;
        }
    }

    private final String definitionId;
    private final File projectFile;
    private final List<Issue> issues = new ArrayList<>();

    public DefinitionValidationReport(String definitionId, File projectFile) {
        this.definitionId = definitionId;
        this.projectFile = projectFile;
    }

    public String definitionId() { return definitionId; }
    public File projectFile() { return projectFile; }
    public List<Issue> issues() { return List.copyOf(issues); }

    public void add(Severity severity, String path, String code, String message) {
        issues.add(new Issue(severity, path, code, message));
    }

    public boolean hasErrors() {
        return issues.stream().anyMatch(issue -> issue.severity == Severity.ERROR);
    }

    public void log() {
        for (var issue : issues) {
            if (issue.severity == Severity.ERROR) MBD2.LOGGER.error("{} ({}): {}", definitionId, projectFile, issue);
            else MBD2.LOGGER.warn("{} ({}): {}", definitionId, projectFile, issue);
        }
    }

    public String describe() {
        return issues.stream().map(Issue::toString).collect(Collectors.joining("\n"));
    }
}
