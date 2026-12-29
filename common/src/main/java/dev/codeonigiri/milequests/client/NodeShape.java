package dev.codeonigiri.milequests.client;

import net.minecraft.client.gui.GuiGraphics;

final class NodeShape {
    private static final double[][] PENTAGON = polygon(5);
    private static final double[][] HEXAGON = polygon(6);
    private static final double[][] OCTAGON = polygon(8);

    private NodeShape() {
    }

    record Row(int left, int right) {
        boolean contains(double x) {
            return x >= left && x < right;
        }
    }

    static Row row(String shape, int size, int dy) {
        if (dy < 0 || dy >= size) {
            return new Row(0, 0);
        }
        if ("diamond".equals(shape)) {
            int left = Math.abs(2 * dy + 1 - size) / 2;
            return new Row(left, size - left);
        }
        double y = 2.0 * (dy + 0.5) / size - 1.0;
        double halfWidth = switch (shape) {
            case "rsquare" -> {
                double corner = Math.max(0, Math.abs(y) - 0.6);
                yield 0.6 + Math.sqrt(0.16 - corner * corner);
            }
            case "circle" -> Math.sqrt(1 - y * y);
            case "pentagon" -> polygonWidth(PENTAGON, y);
            case "hexagon" -> polygonWidth(HEXAGON, y);
            case "octagon" -> polygonWidth(OCTAGON, y);
            default -> 1;
        };
        int left = (int) Math.ceil((1 - halfWidth) * size / 2 - 0.5);
        return new Row(left, size - left);
    }

    static Row interior(String shape, int size, int dy, Row row) {
        Row above = row(shape, size, dy - 1);
        Row below = row(shape, size, dy + 1);
        return new Row(Math.max(row.left + 1, Math.max(above.left, below.left)),
                Math.min(row.right - 1, Math.min(above.right, below.right)));
    }

    static boolean contains(String shape, int x, int y, int size, double mx, double my) {
        return my >= y && my < y + size && row(shape, size, (int) (my - y)).contains(mx - x);
    }

    static void draw(GuiGraphics g, String shape, int x, int y, int size, int fill, int edge) {
        if ("square".equals(shape)) {
            g.fill(x, y, x + size, y + size, edge);
            fillInterior(g, shape, x, y, size, fill);
            return;
        }
        for (int dy = 0; dy < size; dy++) {
            Row row = row(shape, size, dy);
            Row inside = interior(shape, size, dy, row);
            if (inside.left < inside.right) {
                fillRow(g, x, y + dy, row.left, inside.left, edge);
                fillRow(g, x, y + dy, inside.left, inside.right, fill);
                fillRow(g, x, y + dy, inside.right, row.right, edge);
            } else {
                fillRow(g, x, y + dy, row.left, row.right, edge);
            }
        }
    }

    static void fillInterior(GuiGraphics g, String shape, int x, int y, int size, int color) {
        if ("square".equals(shape)) {
            g.fill(x + 1, y + 1, x + size - 1, y + size - 1, color);
            return;
        }
        for (int dy = 1; dy < size - 1; dy++) {
            Row inside = interior(shape, size, dy, row(shape, size, dy));
            fillRow(g, x, y + dy, inside.left, inside.right, color);
        }
    }

    private static void fillRow(GuiGraphics g, int x, int y, int left, int right, int color) {
        if (left < right) {
            g.fill(x + left, y, x + right, y + 1, color);
        }
    }

    private static double[][] polygon(int sides) {
        double[][] vertices = new double[sides][2];
        double maxX = 0;
        double maxY = -1;
        for (int i = 0; i < sides; i++) {
            double angle = (i + (sides == 8 ? 0.5 : 0)) * 2 * Math.PI / sides;
            vertices[i][0] = Math.sin(angle);
            vertices[i][1] = -Math.cos(angle);
            maxX = Math.max(maxX, vertices[i][0]);
            maxY = Math.max(maxY, vertices[i][1]);
        }
        double minY = vertices[0][1];
        for (double[] vertex : vertices) {
            vertex[0] /= maxX;
            vertex[1] = 2 * (vertex[1] - minY) / (maxY - minY) - 1;
        }
        return vertices;
    }

    private static double polygonWidth(double[][] vertices, double y) {
        double right = 0;
        for (int i = 0; i < vertices.length; i++) {
            double[] a = vertices[i];
            double[] b = vertices[(i + 1) % vertices.length];
            if ((a[1] <= y && y < b[1]) || (b[1] <= y && y < a[1])) {
                right = Math.max(right, a[0] + (b[0] - a[0]) * (y - a[1]) / (b[1] - a[1]));
            }
        }
        return right;
    }
}
