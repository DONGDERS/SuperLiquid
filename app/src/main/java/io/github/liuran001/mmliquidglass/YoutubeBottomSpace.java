package io.github.liuran001.mmliquidglass;

record YoutubeBottomSpace(int height, int bottomMargin, int parentPadding) {
    static YoutubeBottomSpace reclaim(int height, int bottomMargin, int parentPadding,
                                      int available, int dockHeight) {
        if (dockHeight <= 0 || available <= dockHeight || bottomMargin < 0 || parentPadding < 0) return null;
        if (height == -1 && bottomMargin == 0 && parentPadding == dockHeight) {
            return new YoutubeBottomSpace(height, bottomMargin, 0);
        }
        if (parentPadding != 0) return null;
        if (height >= 0 && available - height - bottomMargin == dockHeight) {
            return new YoutubeBottomSpace(height + dockHeight, bottomMargin, parentPadding);
        }
        if (height == -1 && bottomMargin == dockHeight) {
            return new YoutubeBottomSpace(height, 0, parentPadding);
        }
        return null;
    }
}
