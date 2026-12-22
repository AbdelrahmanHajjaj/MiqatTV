package tv.miqat.companion;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** Equal tiles in as many columns as fit. */
final class TileGrid extends ViewGroup {
    private final int narrowest, gap;

    TileGrid(Context context, int narrowest, int gap) {
        super(context);
        this.narrowest = narrowest;
        this.gap = gap;
    }

    private int columns(int width) {
        return Math.max(1, (width + gap) / (narrowest + gap));
    }

    private int tile(int width) {
        int columns = columns(width);
        return Math.max(0, (width - gap * (columns - 1)) / columns);
    }

    private int rowHeight(int first, int columns) {
        int height = 0;
        for (int i = first; i < Math.min(getChildCount(), first + columns); i++)
            height = Math.max(height, getChildAt(i).getMeasuredHeight());
        return height;
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec), columns = columns(width);
        int across = MeasureSpec.makeMeasureSpec(tile(width), MeasureSpec.EXACTLY);
        int height = 0;
        for (int first = 0; first < getChildCount(); first += columns) {
            for (int i = first; i < Math.min(getChildCount(), first + columns); i++)
                getChildAt(i).measure(across, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            int row = rowHeight(first, columns);
            for (int i = first; i < Math.min(getChildCount(), first + columns); i++)
                getChildAt(i).measure(across, MeasureSpec.makeMeasureSpec(row, MeasureSpec.EXACTLY));
            height += row + (first == 0 ? 0 : gap);
        }
        setMeasuredDimension(width, resolveSize(height, heightSpec));
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int width = right - left, columns = columns(width), tile = tile(width), y = 0;
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        for (int first = 0; first < getChildCount(); first += columns) {
            int row = rowHeight(first, columns);
            for (int i = first; i < Math.min(getChildCount(), first + columns); i++) {
                int x = (i - first) * (tile + gap);
                if (rtl) x = width - x - tile;
                View child = getChildAt(i);
                child.layout(x, y, x + tile, y + row);
            }
            y += row + gap;
        }
    }
}
