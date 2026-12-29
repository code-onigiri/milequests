package dev.codeonigiri.milequests.client;

final class GraphEdge {
    private GraphEdge() {
    }

    record Bounds(int minX, int minY, int maxX, int maxY) {
        static Bounds between(int fromX, int fromY, int toX, int toY) {
            return new Bounds(Math.min(fromX, toX), Math.min(fromY, toY), Math.max(fromX, toX), Math.max(fromY, toY));
        }

        boolean intersects(double left, double top, double right, double bottom) {
            return maxX >= left && minX <= right && maxY >= top && minY <= bottom;
        }
    }

    static double cullPadding(int stroke, double scale) {
        return (stroke / 2 + 1) / scale;
    }

    @FunctionalInterface
    interface Fill {
        void rectangle(int x1, int y1, int x2, int y2);
    }

    static void draw(double fromX, double fromY, double toX, double toY, int stroke,
            int left, int top, int right, int bottom, Fill fill) {
        if (left >= right || top >= bottom) {
            return;
        }
        int before = stroke / 2;
        int after = stroke - before;
        double snap = stroke % 2 == 0 ? 0.5 : 0;
        int x1 = (int) Math.floor(fromX + snap);
        int y1 = (int) Math.floor(fromY + snap);
        int x2 = (int) Math.floor(toX + snap);
        int y2 = (int) Math.floor(toY + snap);
        long dx = (long) x2 - x1;
        long dy = (long) y2 - y1;
        long steps = Math.max(1, Math.max(Math.abs(dx), Math.abs(dy)));
        long lowX = (long) left - after + 1;
        long lowY = (long) top - after + 1;
        long highX = (long) right + before - 1;
        long highY = (long) bottom + before - 1;
        // Clip the stamps without changing the sample indices of partially visible diagonals.
        long first = Math.max(firstInside(x1, dx, steps, lowX, highX), firstInside(y1, dy, steps, lowY, highY));
        long end = Math.min(endInside(x1, dx, steps, lowX, highX), endInside(y1, dy, steps, lowY, highY));
        boolean horizontal = Math.abs(dx) >= Math.abs(dy);
        long minor = Math.abs(horizontal ? dy : dx);
        while (first < end) {
            long next = Math.min(end, firstAtLeast(minor, steps, offset(minor, first, steps) + 1));
            long ax = x1 + coordinate(dx, first, steps);
            long ay = y1 + coordinate(dy, first, steps);
            long bx = x1 + coordinate(dx, next - 1, steps);
            long by = y1 + coordinate(dy, next - 1, steps);
            fill.rectangle((int) Math.max(left, Math.min(ax, bx) - before),
                    (int) Math.max(top, Math.min(ay, by) - before),
                    (int) Math.min(right, Math.max(ax, bx) + after),
                    (int) Math.min(bottom, Math.max(ay, by) + after));
            first = next;
        }
    }

    private static long firstInside(int start, long delta, long steps, long low, long high) {
        return firstAtLeast(Math.abs(delta), steps, delta < 0 ? start - high : low - start);
    }

    private static long endInside(int start, long delta, long steps, long low, long high) {
        return firstAtLeast(Math.abs(delta), steps, (delta < 0 ? start - low : high - start) + 1);
    }

    private static long firstAtLeast(long distance, long steps, long target) {
        if (target <= 0) {
            return 0;
        }
        if (target > distance) {
            return steps + 1;
        }
        // ceil(target * steps / distance), with an unsigned product for full-range int coordinates.
        long product = target * steps;
        long quotient = Long.divideUnsigned(product, distance);
        return quotient * distance == product ? quotient : quotient + 1;
    }

    private static long coordinate(long delta, long step, long steps) {
        long distance = offset(Math.abs(delta), step, steps);
        return delta < 0 ? -distance : distance;
    }

    private static long offset(long distance, long step, long steps) {
        return Long.divideUnsigned(distance * step, steps);
    }
}
