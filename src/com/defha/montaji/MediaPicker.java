package com.defha.montaji;

import android.app.Activity;
import android.content.ContentUris;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * In-app media picker like professional editors: 3-column grid
 * of device videos/photos with duration badges, tabs
 * (all/videos/photos), multi-select with order numbers and a
 * bottom bar with the selected count and Next button.
 */
public final class MediaPicker extends LinearLayout {
    public interface Listener {
        void onPicked(List<Uri> uris);
        void onCancel();
        void onPickFromFiles();
    }

    private static final class Item {
        Uri uri;
        boolean isVideo;
        long durationMs;
        long dateAdded;
    }

    private final Activity activity;
    private final Listener listener;
    private final List<Item> all = new ArrayList<>();
    private final List<Item> selected = new ArrayList<>();
    private String tab = "all";
    private GridLayout grid;
    private TextView countLabel;
    private TextView nextButton;
    private final List<TextView> tabViews = new ArrayList<>();
    private final List<Object[]> badgeRefs = new ArrayList<>();

    public MediaPicker(Activity activity, Listener listener) {
        super(activity);
        this.activity = activity;
        this.listener = listener;
        setOrientation(VERTICAL);
        setLayoutDirection(LAYOUT_DIRECTION_RTL);
        setBackgroundColor(0xFF0B0B12);
        buildHeader();
        ScrollView scroll = new ScrollView(activity);
        grid = new GridLayout(activity);
        grid.setColumnCount(3);
        grid.setPadding(dp(6), dp(6), dp(6), dp(6));
        scroll.addView(grid);
        addView(scroll, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        buildBottom();
        loadMedia();
        refreshGrid();
    }

    private int dp(float v) { return UiKit.dp(activity, v); }

    private void buildHeader() {
        LinearLayout top = UiKit.row(activity);
        top.setPadding(dp(12), dp(12), dp(12), dp(4));
        TextView title = UiKit.text(activity, "اختر الوسائط", 18,
                UiKit.TEXT, true);
        top.addView(title, new LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView files = UiKit.text(activity, "من الملفات", 13,
                UiKit.CYAN, true);
        files.setPadding(dp(10), dp(6), dp(10), dp(6));
        files.setOnClickListener(v -> listener.onPickFromFiles());
        top.addView(files);
        Icons.IconView close = new Icons.IconView(activity,
                Icons.CLOSE, UiKit.TEXT);
        close.setLayoutParams(new LayoutParams(dp(36), dp(36)));
        close.setOnClickListener(v -> listener.onCancel());
        top.addView(close);
        addView(top);

        LinearLayout tabs = UiKit.row(activity);
        tabs.setGravity(Gravity.CENTER);
        String[][] defs = {{"all", "الجميع"},
                {"video", "الفيديوهات"}, {"photo", "صور"}};
        for (String[] def : defs) {
            final String id = def[0];
            TextView t = UiKit.text(activity, def[1], 15,
                    UiKit.MUTED, true);
            t.setPadding(dp(18), dp(8), dp(18), dp(8));
            t.setOnClickListener(v -> {
                tab = id;
                refreshTabs();
                refreshGrid();
            });
            tabViews.add(t);
            tabs.addView(t);
        }
        addView(tabs);
        refreshTabs();
    }

    private void refreshTabs() {
        String[] ids = {"all", "video", "photo"};
        for (int i = 0; i < tabViews.size(); i++) {
            boolean active = ids[i].equals(tab);
            tabViews.get(i).setTextColor(active
                    ? UiKit.ACCENT : UiKit.MUTED);
            tabViews.get(i).setBackground(active
                    ? UiKit.rounded(0xFF241B3D, 10, activity)
                    : null);
        }
    }

    private void buildBottom() {
        LinearLayout bottom = UiKit.row(activity);
        bottom.setBackgroundColor(UiKit.SURFACE);
        bottom.setPadding(dp(16), dp(12), dp(16), dp(14));
        countLabel = UiKit.text(activity, "وسائط مختارة 0", 15,
                UiKit.TEXT, true);
        bottom.addView(countLabel, new LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        nextButton = UiKit.text(activity, "التالي", 15,
                UiKit.MUTED, true);
        nextButton.setPadding(dp(26), dp(10), dp(26), dp(10));
        nextButton.setBackground(UiKit.rounded(UiKit.SURFACE2,
                12, activity));
        nextButton.setOnClickListener(v -> {
            if (selected.isEmpty()) return;
            List<Uri> uris = new ArrayList<>();
            for (Item item : selected) uris.add(item.uri);
            listener.onPicked(uris);
        });
        bottom.addView(nextButton);
        addView(bottom);
    }

    private void updateBottom() {
        countLabel.setText("وسائط مختارة " + selected.size());
        boolean any = !selected.isEmpty();
        nextButton.setTextColor(any ? Color.WHITE : UiKit.MUTED);
        nextButton.setBackground(UiKit.rounded(
                any ? UiKit.ACCENT : UiKit.SURFACE2, 12, activity));
    }

    private void loadMedia() {
        all.clear();
        query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true);
        query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false);
        Collections.sort(all,
                (a, b) -> Long.compare(b.dateAdded, a.dateAdded));
        if (all.size() > 600) {
            all.subList(600, all.size()).clear();
        }
    }

    private void query(Uri collection, boolean isVideo) {
        String[] cols = isVideo
                ? new String[]{MediaStore.MediaColumns._ID,
                        MediaStore.Video.Media.DURATION,
                        MediaStore.MediaColumns.DATE_ADDED}
                : new String[]{MediaStore.MediaColumns._ID,
                        MediaStore.MediaColumns.DATE_ADDED};
        try (Cursor cursor = activity.getContentResolver().query(
                collection, cols, null, null,
                MediaStore.MediaColumns.DATE_ADDED + " DESC")) {
            if (cursor == null) return;
            int idCol = cursor.getColumnIndexOrThrow(
                    MediaStore.MediaColumns._ID);
            int dateCol = cursor.getColumnIndexOrThrow(
                    MediaStore.MediaColumns.DATE_ADDED);
            int durCol = isVideo ? cursor.getColumnIndex(
                    MediaStore.Video.Media.DURATION) : -1;
            while (cursor.moveToNext()) {
                Item item = new Item();
                item.uri = ContentUris.withAppendedId(collection,
                        cursor.getLong(idCol));
                item.isVideo = isVideo;
                item.dateAdded = cursor.getLong(dateCol);
                item.durationMs = durCol >= 0
                        ? cursor.getLong(durCol) : 0;
                all.add(item);
            }
        } catch (Exception ignored) {
        }
    }

    private void refreshGrid() {
        grid.removeAllViews();
        badgeRefs.clear();
        int cellW = (activity.getResources().getDisplayMetrics()
                .widthPixels - dp(12)) / 3;
        int shown = 0;
        for (Item item : all) {
            if ("video".equals(tab) && !item.isVideo) continue;
            if ("photo".equals(tab) && item.isVideo) continue;
            grid.addView(cell(item, cellW));
            if (++shown >= 300) break;
        }
        if (shown == 0) {
            TextView empty = UiKit.text(activity,
                    "لا وسائط هنا — جرّب «من الملفات» أو امنح "
                            + "إذن الوصول للوسائط.", 14,
                    UiKit.MUTED, false);
            empty.setPadding(dp(16), dp(24), dp(16), dp(24));
            grid.addView(empty);
        }
        updateBottom();
    }

    private View cell(final Item item, int cellW) {
        FrameLayout cell = new FrameLayout(activity);
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = cellW;
        lp.height = cellW;
        lp.setMargins(dp(2), dp(2), dp(2), dp(2));
        cell.setLayoutParams(lp);
        cell.setBackground(UiKit.rounded(UiKit.SURFACE2, 8,
                activity));

        ImageView thumb = new ImageView(activity);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cell.addView(thumb, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        loadThumb(item, thumb);

        if (item.isVideo) {
            TextView dur = UiKit.text(activity,
                    EditMath.formatTime(item.durationMs), 11,
                    Color.WHITE, true);
            dur.setBackgroundColor(0x99000000);
            dur.setPadding(dp(5), dp(1), dp(5), dp(1));
            FrameLayout.LayoutParams durLp =
                    new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
            durLp.gravity = Gravity.BOTTOM | Gravity.START;
            durLp.setMargins(dp(4), dp(4), dp(4), dp(4));
            cell.addView(dur, durLp);
            Icons.IconView play = new Icons.IconView(activity,
                    Icons.PLAY, 0xCCFFFFFF);
            FrameLayout.LayoutParams playLp =
                    new FrameLayout.LayoutParams(dp(22), dp(22));
            playLp.gravity = Gravity.BOTTOM | Gravity.END;
            playLp.setMargins(dp(4), dp(4), dp(4), dp(4));
            cell.addView(play, playLp);
        }

        final TextView badge = UiKit.text(activity, "", 13,
                Color.WHITE, true);
        badge.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams badgeLp =
                new FrameLayout.LayoutParams(dp(26), dp(26));
        badgeLp.gravity = Gravity.TOP | Gravity.END;
        badgeLp.setMargins(dp(5), dp(5), dp(5), dp(5));
        cell.addView(badge, badgeLp);
        updateBadge(item, badge);

        badgeRefs.add(new Object[]{item, badge});
        cell.setOnClickListener(v -> {
            if (selected.contains(item)) {
                selected.remove(item);
            } else {
                selected.add(item);
            }
            for (Object[] ref : badgeRefs) {
                updateBadge((Item) ref[0], (TextView) ref[1]);
            }
            updateBottom();
        });
        return cell;
    }

    private void updateBadge(Item item, TextView badge) {
        int index = selected.indexOf(item);
        if (index >= 0) {
            badge.setText(String.valueOf(index + 1));
            badge.setBackground(UiKit.rounded(UiKit.ACCENT, 13,
                    activity));
            badge.setVisibility(VISIBLE);
        } else {
            badge.setVisibility(INVISIBLE);
        }
    }

    private void loadThumb(final Item item, final ImageView view) {
        new Thread(() -> {
            Bitmap bmp = null;
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    bmp = activity.getContentResolver()
                            .loadThumbnail(item.uri,
                                    new Size(240, 240), null);
                }
            } catch (Exception ignored) {
            }
            if (bmp != null) {
                final Bitmap result = bmp;
                view.post(() -> view.setImageBitmap(result));
            }
        }).start();
    }
}
