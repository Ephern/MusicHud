package indi.etern.musichud.client.ui.render.interop;

/** Unsupported directions require a fallback. */
public record InteropCapabilities(boolean canImport, boolean canExport) {
    public static final InteropCapabilities NONE = new InteropCapabilities(false, false);
    public static final InteropCapabilities FULL = new InteropCapabilities(true, true);
}
