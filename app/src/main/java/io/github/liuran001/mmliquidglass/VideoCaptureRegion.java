package io.github.liuran001.mmliquidglass;

record VideoCaptureRegion(Bounds screen, Bounds buffer) {
    record Bounds(int left, int top, int right, int bottom) {
        int width() { return right - left; }
        int height() { return bottom - top; }
    }

    static Bounds reposition(Bounds captured, Bounds previousSurface, Bounds currentSurface) {
        if (previousSurface.width() <= 0 || previousSurface.height() <= 0
                || previousSurface.width() != currentSurface.width()
                || previousSurface.height() != currentSurface.height()) return null;
        int offsetX = currentSurface.left() - previousSurface.left();
        int offsetY = currentSurface.top() - previousSurface.top();
        return new Bounds(captured.left() + offsetX, captured.top() + offsetY,
                captured.right() + offsetX, captured.bottom() + offsetY);
    }

    static VideoCaptureRegion map(Bounds surface, Bounds visible, Bounds buffer, Bounds requested) {
        if (surface.width() <= 0 || surface.height() <= 0
                || buffer.width() <= 0 || buffer.height() <= 0) return null;
        int left = Math.max(Math.max(surface.left(), visible.left()), requested.left());
        int top = Math.max(Math.max(surface.top(), visible.top()), requested.top());
        int right = Math.min(Math.min(surface.right(), visible.right()), requested.right());
        int bottom = Math.min(Math.min(surface.bottom(), visible.bottom()), requested.bottom());
        if (left >= right || top >= bottom) return null;
        int sourceLeft = buffer.left() + (int) ((long) (left - surface.left())
                * buffer.width() / surface.width());
        int sourceTop = buffer.top() + (int) ((long) (top - surface.top())
                * buffer.height() / surface.height());
        int sourceRight = buffer.left() + (int) (((long) (right - surface.left())
                * buffer.width() + surface.width() - 1) / surface.width());
        int sourceBottom = buffer.top() + (int) (((long) (bottom - surface.top())
                * buffer.height() + surface.height() - 1) / surface.height());
        return new VideoCaptureRegion(new Bounds(left, top, right, bottom),
                new Bounds(sourceLeft, sourceTop, sourceRight, sourceBottom));
    }
}
