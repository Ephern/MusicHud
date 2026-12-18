package indi.etern.musichud.client.ui.hud.layout.doc;

/** A problem found while reading or validating a layout document. */
public record LayoutIssue(Severity severity, String path, String message) {
    public enum Severity {
        ERROR,
        WARNING
    }

    public static LayoutIssue error(String path, String message) {
        return new LayoutIssue(Severity.ERROR, path, message);
    }

    public static LayoutIssue warning(String path, String message) {
        return new LayoutIssue(Severity.WARNING, path, message);
    }

    public boolean isError() {
        return severity == Severity.ERROR;
    }

    @Override
    public String toString() {
        return severity + " " + path + ": " + message;
    }
}
