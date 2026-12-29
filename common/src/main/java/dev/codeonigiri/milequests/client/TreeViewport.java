package dev.codeonigiri.milequests.client;

final class TreeViewport {
    private static final double MIN_SCALE = 0.25;
    private static final double MAX_SCALE = 3;
    private static final double ZOOM_STEP = 1.2;

    private double offsetX;
    private double offsetY;
    private double scale = 1;

    double offsetX() {
        return offsetX;
    }

    double offsetY() {
        return offsetY;
    }

    double scale() {
        return scale;
    }

    double screenX(double worldX) {
        return worldX * scale + offsetX;
    }

    double screenY(double worldY) {
        return worldY * scale + offsetY;
    }

    int screenStroke(int worldWidth) {
        return Math.max(1, (int) Math.round(worldWidth * scale));
    }

    double worldX(double screenX) {
        return worldDelta(screenX - offsetX);
    }

    double worldY(double screenY) {
        return worldDelta(screenY - offsetY);
    }

    double worldDelta(double screenDelta) {
        return screenDelta / scale;
    }

    void pan(double dx, double dy) {
        offsetX += dx;
        offsetY += dy;
    }

    void center(double worldX, double worldY, double screenX, double screenY) {
        offsetX = screenX - worldX * scale;
        offsetY = screenY - worldY * scale;
    }

    void zoom(double steps, double screenX, double screenY) {
        zoomTo(Math.max(MIN_SCALE, Math.min(MAX_SCALE, scale * Math.pow(ZOOM_STEP, steps))), screenX, screenY);
    }

    void resetZoom(double screenX, double screenY) {
        zoomTo(1, screenX, screenY);
    }

    private void zoomTo(double scale, double screenX, double screenY) {
        if (this.scale != scale) {
            double worldX = worldX(screenX);
            double worldY = worldY(screenY);
            this.scale = scale;
            center(worldX, worldY, screenX, screenY);
        }
    }
}
