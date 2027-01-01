package dev.codeonigiri.milequests.client;

import net.minecraft.client.gui.GuiGraphics;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class NodeShape {
    private static final double[][] PENTAGON = polygon(5);
    private static final double[][] HEXAGON = polygon(6);
    private static final double[][] OCTAGON = polygon(8);
    private static final Row EMPTY = new Row(0, 0);
    private static final Map<Shape, Geometry> GEOMETRY = new HashMap<>();

    private NodeShape() {
    }

    record Row(int left, int right) {
        boolean contains(double x) {
            return x >= left && x < right;
        }
    }

    record Rect(int left, int top, int right, int bottom) {
    }

    static Row row(String shape, int size, int dy) {
        return dy < 0 || dy >= size ? EMPTY : geometry(shape, size).rows()[dy];
    }

    static Row calculateRow(String shape, int size, int dy) {
        if (dy < 0 || dy >= size) {
            return EMPTY;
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
        return interior(row, above, below);
    }

    private static Row interior(Row row, Row above, Row below) {
        return new Row(Math.max(row.left + 1, Math.max(above.left, below.left)),
                Math.min(row.right - 1, Math.min(above.right, below.right)));
    }

    static boolean contains(String shape, int x, int y, int size, double mx, double my) {
        return my >= y && my < y + size && row(shape, size, (int) (my - y)).contains(mx - x);
    }

    static void draw(GuiGraphics g, String shape, int x, int y, int size, int fill, int edge) {
        Geometry geometry = geometry(shape, size);
        fillRects(g, x, y, geometry.edges(), edge);
        fillRects(g, x, y, geometry.interiors(), fill);
    }

    static void fillInterior(GuiGraphics g, String shape, int x, int y, int size, int color) {
        fillRects(g, x, y, geometry(shape, size).interiors(), color);
    }

    private static void fillRects(GuiGraphics g, int x, int y, List<Rect> rects, int color) {
        for (Rect rect : rects) {
            g.fill(x + rect.left(), y + rect.top(), x + rect.right(), y + rect.bottom(), color);
        }
    }

    private static void appendSpan(List<Rect> rects, int y, int left, int right) {
        if (left >= right) {
            return;
        }
        int last = rects.size() - 1;
        if (last >= 0) {
            Rect prev = rects.get(last);
            if (prev.bottom() == y && prev.left() == left && prev.right() == right) {
                rects.set(last, new Rect(left, prev.top(), right, y + 1));
                return;
            }
        }
        rects.add(new Rect(left, y, right, y + 1));
    }

    static List<Rect> edgeRects(String shape, int size) {
        return geometry(shape, size).edges();
    }

    static List<Rect> interiorRects(String shape, int size) {
        return geometry(shape, size).interiors();
    }

    private static Geometry geometry(String shape, int size) {
        return GEOMETRY.computeIfAbsent(new Shape(shape, size), key -> {
            Row[] rows = new Row[size];
            List<Rect> interiors = new ArrayList<>();
            List<Rect> edges = new ArrayList<>();
            List<Rect> rightEdges = new ArrayList<>();
            boolean square = "square".equals(shape);
            if (square && size > 0) {
                edges.add(new Rect(0, 0, size, size));
            }
            for (int y = 0; y < size; y++) {
                rows[y] = calculateRow(shape, size, y);
            }
            for (int y = 0; y < size; y++) {
                Row row = rows[y];
                Row inside = interior(row, y == 0 ? EMPTY : rows[y - 1],
                        y == size - 1 ? EMPTY : rows[y + 1]);
                appendSpan(interiors, y, inside.left(), inside.right());
                if (!square) {
                    boolean hasInterior = inside.left() < inside.right();
                    appendSpan(edges, y, row.left(), hasInterior ? inside.left() : row.right());
                    if (hasInterior) {
                        appendSpan(rightEdges, y, inside.right(), row.right());
                    }
                }
            }
            edges.addAll(rightEdges);
            return new Geometry(rows, List.copyOf(edges), List.copyOf(interiors));
        });
    }

    private record Shape(String name, int size) {
    }

    private record Geometry(Row[] rows, List<Rect> edges, List<Rect> interiors) {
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
