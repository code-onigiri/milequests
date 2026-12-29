package dev.codeonigiri.milequests.client;

final class GraphEdge {
    private GraphEdge() {
    }

    @FunctionalInterface
    interface Fill {
        void rectangle(int x1, int y1, int x2, int y2);
    }

    static void draw(int x1, int y1, int x2, int y2, int left, int top, int right, int bottom, Fill fill) {
        if (left >= right || top >= bottom) {
            return;
        }
        long dx = (long) x2 - x1;
        long dy = (long) y2 - y1;
        long steps = Math.max(1, Math.max(Math.abs(dx), Math.abs(dy)));
        // The old line stamps [x-1,x+1) by [y-1,y+1) at each sample. Keep the original
        // sample indices so clipping does not change rounding for partially visible diagonals.
        long first = Math.max(firstInside(x1, dx, steps, left, right),
                firstInside(y1, dy, steps, top, bottom));
        long end = Math.min(endInside(x1, dx, steps, left, right),
                endInside(y1, dy, steps, top, bottom));
        boolean horizontal = Math.abs(dx) >= Math.abs(dy);
        long minor = Math.abs(horizontal ? dy : dx);
        while (first < end) {
            long next = Math.min(end, firstAtLeast(minor, steps, offset(minor, first, steps) + 1));
            long ax = x1 + coordinate(dx, first, steps);
            long ay = y1 + coordinate(dy, first, steps);
            long bx = x1 + coordinate(dx, next - 1, steps);
            long by = y1 + coordinate(dy, next - 1, steps);
            fill.rectangle((int) Math.max(left, Math.min(ax, bx) - 1),
                    (int) Math.max(top, Math.min(ay, by) - 1),
                    (int) Math.min(right, Math.max(ax, bx) + 1),
                    (int) Math.min(bottom, Math.max(ay, by) + 1));
            first = next;
        }
    }

    private static long firstInside(int start, long delta, long steps, int low, int high) {
        return firstAtLeast(Math.abs(delta), steps, delta < 0 ? (long) start - high : (long) low - start);
    }

    private static long endInside(int start, long delta, long steps, int low, int high) {
        return firstAtLeast(Math.abs(delta), steps, (delta < 0 ? (long) start - low : (long) high - start) + 1);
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
