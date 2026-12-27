package io.github.liuran001.mmliquidglass;

record VideoCaptureRegion(Bounds screen, Bounds buffer) {
    record Bounds(int left, int top, int right, int bottom) {
        int width() { return right - left; }
        int height() { return bottom - top; }
    }

    static Bounds project(Bounds capturedBuffer, Bounds surface, Bounds buffer) {
        if (surface.width() <= 0 || surface.height() <= 0 || buffer.width() <= 0 || buffer.height() <= 0
                || capturedBuffer.width() <= 0 || capturedBuffer.height() <= 0
                || capturedBuffer.left() < buffer.left() || capturedBuffer.top() < buffer.top()
                || capturedBuffer.right() > buffer.right() || capturedBuffer.bottom() > buffer.bottom()) return null;
        int left = surface.left() + (int) ((long) (capturedBuffer.left() - buffer.left())
                * surface.width() / buffer.width());
        int top = surface.top() + (int) ((long) (capturedBuffer.top() - buffer.top())
                * surface.height() / buffer.height());
        int right = surface.left() + (int) (((long) (capturedBuffer.right() - buffer.left())
                * surface.width() + buffer.width() - 1) / buffer.width());
        int bottom = surface.top() + (int) (((long) (capturedBuffer.bottom() - buffer.top())
                * surface.height() + buffer.height() - 1) / buffer.height());
        return new Bounds(left, top, right, bottom);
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
