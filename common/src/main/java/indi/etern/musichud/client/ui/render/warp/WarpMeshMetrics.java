package indi.etern.musichud.client.ui.render.warp;

public final class WarpMeshMetrics {
    public record Metrics(float minDet, float minDetRatio, float foldedFraction,
                          float maxCompression, float maxDetRatio, float maxOffset) {
    }

    private WarpMeshMetrics() {
    }

    public static Metrics measure(WarpMesh mesh) {
        int columns = mesh.columns();
        int rows = mesh.rows();
        if (columns < 2 || rows < 2) {
            throw new IllegalArgumentException("Warp mesh is too small");
        }
        float[] positions = mesh.positions();
        float baseDet = identityDet(columns);
        float minimum = Float.POSITIVE_INFINITY;
        float maximum = Float.NEGATIVE_INFINITY;
        int folded = 0;
        float maximumOffset = 0;
        for (int y = 0; y < rows - 1; y++) {
            for (int x = 0; x < columns - 1; x++) {
                int top = (y * columns + x) * 2;
                float first = triangleDet(positions, top, 2, columns * 2);
                float second = triangleDet(positions, top + columns * 2 + 2, -2, -columns * 2);
                minimum = Math.min(minimum, Math.min(first, second));
                maximum = Math.max(maximum, Math.max(first, second));
                if (first <= 0 || second <= 0) folded++;
            }
        }
        float[] uv = mesh.uv();
        for (int i = 0; i < positions.length; i += 2) {
            maximumOffset = Math.max(maximumOffset,
                    (float) Math.hypot(positions[i] - uv[i], positions[i + 1] - uv[i + 1]));
        }
        int cells = (columns - 1) * (rows - 1);
        float ratio = minimum / baseDet;
        float maxRatio = maximum / baseDet;
        float compression = ratio <= 1e-6f ? Float.POSITIVE_INFINITY : 1f / ratio;
        return new Metrics(minimum, ratio, folded / (float) cells, compression,
                maxRatio, maximumOffset);
    }

    public static float cellDet(WarpMesh mesh, int x, int y) {
        int columns = mesh.columns();
        float[] positions = mesh.positions();
        int top = (y * columns + x) * 2;
        return Math.min(triangleDet(positions, top, 2, columns * 2),
                triangleDet(positions, top + columns * 2 + 2, -2, -columns * 2));
    }

    private static float triangleDet(float[] positions, int top, int dx, int dy) {
        int right = top + dx;
        int bottom = top + dy;
        float ex = positions[right] - positions[top];
        float ey = positions[right + 1] - positions[top + 1];
        float fx = positions[bottom] - positions[top];
        float fy = positions[bottom + 1] - positions[top + 1];
        return ex * fy - ey * fx;
    }

    /** Check both triangles over the entire vertex shader mix from identity to target. */
    static boolean safeThroughoutCycle(WarpMesh mesh, double minArea, double minStretch) {
        int stride = mesh.columns() * 2;
        float[] p = mesh.positions();
        for (int y = 0; y < mesh.rows() - 1; y++) {
            for (int x = 0; x < mesh.columns() - 1; x++) {
                int top = y * stride + x * 2;
                if (!safeTriangle(p, top, 2, stride, minArea, minStretch)
                        || !safeTriangle(p, top + stride + 2, -2, -stride, minArea, minStretch)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean safeTriangle(float[] p, int origin, int dx, int dy,
                                        double minArea, double minStretch) {
        // J(t) = I + t * [[a,b],[c,d]]. Reverse both axes at the opposite corner.
        int scale = (dy - dx) / 2;
        double a = (p[origin + dx] - p[origin]) * scale - 1.0;
        double b = (p[origin + dy] - p[origin]) * scale;
        double c = (p[origin + dx + 1] - p[origin + 1]) * scale;
        double d = (p[origin + dy + 1] - p[origin + 1]) * scale - 1.0;
        double quadratic = a * d - b * c;
        double linear = a + d;
        if (minimumOnUnitInterval(quadratic, linear, 1) < minArea) return false;

        // For positive det, sigmaMax - sigmaMin = t * hypot(a-d, b+c).
        // Thus sigmaMin >= s iff det(J(t)) >= s*s + s*(sigmaMax - sigmaMin).
        double gap = Math.hypot(a - d, b + c);
        return minimumOnUnitInterval(quadratic, linear - minStretch * gap, 1)
                >= minStretch * minStretch;
    }

    private static double minimumOnUnitInterval(double a, double b, double c) {
        if (a > 0 && b < 0 && -b < 2 * a) return c - b * b / (4 * a);
        return Math.min(c, a + b + c);
    }

    public static float identityDet(int columns) {
        if (columns < 2) {
            throw new IllegalArgumentException("Invalid warp mesh columns");
        }
        float step = 1f / (columns - 1);
        return step * step;
    }
}
