package com.defha.montaji;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.MediaMetadataRetriever;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.CompositionPlayer;
import androidx.media3.transformer.ExportException;
import androidx.media3.transformer.ExportResult;
import androidx.media3.transformer.ProgressHolder;
import androidx.media3.transformer.Transformer;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * «مونتاجي» — professional video editor: trim/merge/split,
 * texts & stickers with animations, filters, transitions,
 * music & voice-over, on-device AI silence/filler removal and
 * animated Arabic captions, high-quality export with no
 * watermark. Preview and export share one Media3 composition.
 */
public final class MainActivity extends Activity {
    private static final int REQ_CLIPS = 101;
    private static final int REQ_MUSIC = 102;
    private static final int REQ_STICKER = 103;
    private static final int REQ_SRT = 104;
    private static final int REQ_RECORD = 105;
    private static final int REQ_NOTIF = 106;
    private static final int REQ_MEDIA = 107;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private ProjectStore store;
    private Project project;
    private final List<String> undoStack = new ArrayList<>();

    // Editor state
    private int selectedClip = 0;
    private int selectedText = -1;
    private int selectedImage = -1;
    private String panel = "clips";
    private boolean applyFilterToAll = false;
    private String captionLanguage = "ar";
    private boolean useAccurateModel = true;
    private volatile boolean aiCancelled = false;

    // Preview
    private CompositionPlayer compositionPlayer;
    private ExoPlayer fallbackPlayer;
    private boolean usingFallback = false;
    private SurfaceView surfaceView;
    private FrameLayout previewFrame;
    private SeekBar seekBar;
    private TextView timeLabel;
    private Icons.IconView playButton;
    private int previewQuality = 720; // short side cap, 0=auto
    private int previewFps = 0;       // 0=auto
    private String homeTab = "edit";
    private boolean seeking = false;
    private final Runnable rebuildRunnable = new Runnable() {
        @Override public void run() { rebuildPreview(); }
    };
    private final Runnable tickRunnable = new Runnable() {
        @Override public void run() {
            tick();
            ui.postDelayed(this, 120);
        }
    };

    // Timeline
    private TimelineView timelineView;
    private final List<String> redoStack = new ArrayList<>();
    private final Map<String, Bitmap> thumbCache = new HashMap<>();
    private final java.util.Set<String> thumbLoading =
            new java.util.HashSet<>();

    // Panel
    private LinearLayout panelBox;
    private LinearLayout toolbarBox;
    private LinearLayout sheetView;
    private TextView sheetTitle;
    private boolean sheetOpen = false;

    // Export / recording
    private Transformer exporter;
    private AlertDialog progressDialog;
    private ProgressBar progressBar;
    private TextView progressLabel;
    private MediaRecorder recorder;
    private File recordingFile;
    private boolean recording = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new ProjectStore(this);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(
                Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{
                    Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
        }
        Intent intent = getIntent();
        if (intent != null && (Intent.ACTION_SEND.equals(
                intent.getAction()) || Intent.ACTION_SEND_MULTIPLE
                .equals(intent.getAction()))) {
            project = new Project();
            List<Uri> uris = new ArrayList<>();
            if (Intent.ACTION_SEND_MULTIPLE.equals(
                    intent.getAction())) {
                ArrayList<Uri> list = intent
                        .getParcelableArrayListExtra(
                                Intent.EXTRA_STREAM);
                if (list != null) uris.addAll(list);
            } else {
                Uri uri = intent.getParcelableExtra(
                        Intent.EXTRA_STREAM);
                if (uri != null) uris.add(uri);
            }
            for (Uri uri : uris) addClipFromUri(uri, false);
            if (!project.clips.isEmpty()) {
                store.save(project);
                showEditor();
                return;
            }
        }
        showHome();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (project != null) store.save(project);
        Player p = activePlayer();
        if (p != null) p.setPlayWhenReady(false);
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        releasePlayers();
        if (exporter != null) exporter.cancel();
        super.onDestroy();
    }

    private Player activePlayer() {
        return usingFallback ? fallbackPlayer : compositionPlayer;
    }

    private void releasePlayers() {
        if (compositionPlayer != null) {
            compositionPlayer.release();
            compositionPlayer = null;
        }
        if (fallbackPlayer != null) {
            fallbackPlayer.release();
            fallbackPlayer = null;
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private int dp(float v) { return UiKit.dp(this, v); }

    // ------------------------------------------------ home

    private void showHome() {
        releasePlayers();
        ui.removeCallbacks(tickRunnable);
        project = null;
        LinearLayout root = UiKit.column(this);
        root.setBackgroundColor(UiKit.BG);

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = UiKit.column(this);
        body.setPadding(dp(18), dp(18), dp(18), dp(20));
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        if ("templates".equals(homeTab)) {
            buildTemplates(body);
        } else if ("me".equals(homeTab)) {
            buildMe(body);
        } else {
            buildHomeEdit(body);
        }

        // Bottom navigation: تحرير / قوالب / أنا
        LinearLayout nav = UiKit.row(this);
        nav.setBackgroundColor(0xFF12121E);
        nav.setPadding(dp(8), dp(6), dp(8), dp(8));
        String[][] tabs = {{"edit", "تحرير"},
                {"templates", "قوالب"}, {"me", "أنا"}};
        int[] tabIcons = {Icons.SCISSORS, Icons.TEMPLATE,
                Icons.USER};
        for (int i = 0; i < tabs.length; i++) {
            final String id = tabs[i][0];
            boolean active = id.equals(homeTab);
            LinearLayout item = UiKit.column(this);
            item.setGravity(Gravity.CENTER);
            Icons.IconView icon = new Icons.IconView(this,
                    tabIcons[i],
                    active ? UiKit.ACCENT : UiKit.MUTED);
            item.addView(icon, new LinearLayout.LayoutParams(
                    dp(26), dp(26)));
            TextView label = UiKit.text(this, tabs[i][1], 12,
                    active ? UiKit.ACCENT : UiKit.MUTED, active);
            label.setGravity(Gravity.CENTER);
            item.addView(label);
            item.setOnClickListener(v -> {
                homeTab = id;
                showHome();
            });
            nav.addView(item, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        root.addView(nav);
        setContentView(root);
    }

    private void buildHomeEdit(LinearLayout body) {
        LinearLayout top = UiKit.row(this);
        TextView logo = UiKit.text(this, "مونتاجي", 24,
                UiKit.TEXT, true);
        top.addView(logo, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView pro = UiKit.text(this, "بدون علامة مائية", 12,
                UiKit.YELLOW, true);
        pro.setPadding(dp(12), dp(6), dp(12), dp(6));
        pro.setBackground(UiKit.roundedStroke(0xFF2A2110,
                UiKit.YELLOW, 16, this));
        top.addView(pro);
        body.addView(top);

        // Big gradient create card.
        LinearLayout create = UiKit.column(this);
        create.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable gradient =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable
                                .Orientation.TL_BR,
                        new int[]{0xFF6D28D9, 0xFF8B5CF6,
                                0xFFD946EF});
        gradient.setCornerRadius(dp(22));
        create.setBackground(gradient);
        create.setPadding(dp(20), dp(26), dp(20), dp(26));
        LinearLayout.LayoutParams createLp =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
        createLp.setMargins(0, dp(16), 0, dp(6));
        create.setLayoutParams(createLp);
        Icons.IconView plus = new Icons.IconView(this, Icons.PLUS,
                Color.WHITE);
        create.addView(plus, new LinearLayout.LayoutParams(
                dp(44), dp(44)));
        TextView createLabel = UiKit.text(this, "إنشاء محتوى",
                24, Color.WHITE, true);
        createLabel.setGravity(Gravity.CENTER);
        create.addView(createLabel);
        create.setOnClickListener(v -> startNewProject(null));
        body.addView(create);

        // Circular quick tools (two rows of four).
        String[][] tools = {
                {"ai", "ذكاء وكابشن"}, {"vfx", "مؤثرات VFX"},
                {"text", "نص"}, {"audio", "صوتي"},
                {"enhance", "تحسين HD"}, {"curve", "سرعة منحنى"},
                {"transition", "انتقالات"}, {"ratio", "الأبعاد"},
        };
        int[] toolIcons = {Icons.AI, Icons.SPARKLE, Icons.TEXT,
                Icons.MUSIC, Icons.HD, Icons.CURVE,
                Icons.TRANSITION, Icons.RATIO};
        for (int row = 0; row < 2; row++) {
            LinearLayout toolRow = UiKit.row(this);
            toolRow.setPadding(0, dp(10), 0, 0);
            for (int col = 0; col < 4; col++) {
                int idx = row * 4 + col;
                final String targetPanel = tools[idx][0];
                LinearLayout item = UiKit.column(this);
                item.setGravity(Gravity.CENTER);
                FrameLayout circle = new FrameLayout(this);
                circle.setBackground(UiKit.rounded(
                        UiKit.SURFACE2, 30, this));
                Icons.IconView icon = new Icons.IconView(this,
                        toolIcons[idx], UiKit.TEXT);
                FrameLayout.LayoutParams iconLp =
                        new FrameLayout.LayoutParams(dp(28),
                                dp(28));
                iconLp.gravity = Gravity.CENTER;
                circle.addView(icon, iconLp);
                item.addView(circle, new LinearLayout.LayoutParams(
                        dp(60), dp(60)));
                TextView label = UiKit.text(this, tools[idx][1],
                        12, UiKit.MUTED, false);
                label.setGravity(Gravity.CENTER);
                item.addView(label);
                item.setOnClickListener(v -> {
                    List<Project> existing = store.list();
                    if (!existing.isEmpty()
                            && !existing.get(0).clips.isEmpty()) {
                        openProject(existing.get(0));
                        panel = targetPanel;
                        buildToolbar();
                        refreshPanel();
                    } else {
                        startNewProject(targetPanel);
                    }
                });
                toolRow.addView(item,
                        new LinearLayout.LayoutParams(0,
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                1f));
            }
            body.addView(toolRow);
        }

        // Projects.
        List<Project> projects = store.list();
        LinearLayout head = UiKit.row(this);
        head.setPadding(0, dp(20), 0, dp(4));
        head.addView(UiKit.text(this, "المشاريع", 20,
                UiKit.TEXT, true),
                new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (!projects.isEmpty()) {
            head.addView(UiKit.text(this,
                    projects.size() + " مشروع", 13,
                    UiKit.MUTED, false));
        }
        body.addView(head);
        if (projects.isEmpty()) {
            body.addView(UiKit.hint(this,
                    "لا مشاريع بعد. اضغط «إنشاء محتوى» واختر "
                    + "فيديوهاتك من الشبكة، وسيظهر مشروعك هنا "
                    + "بمصغرته ومدته."));
        }
        for (final Project p : projects) {
            LinearLayout card = UiKit.row(this);
            card.setBackground(UiKit.rounded(UiKit.SURFACE, 16,
                    this));
            card.setPadding(dp(12), dp(10), dp(12), dp(10));
            LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, dp(5), 0, dp(5));
            card.setLayoutParams(lp);
            ImageView thumb = new ImageView(this);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setBackground(UiKit.rounded(UiKit.SURFACE2, 10,
                    this));
            card.addView(thumb, new LinearLayout.LayoutParams(
                    dp(74), dp(74)));
            if (!p.clips.isEmpty()) {
                loadThumbnail(p.clips.get(0), thumb);
            }
            LinearLayout info = UiKit.column(this);
            info.setPadding(dp(12), 0, dp(12), 0);
            info.addView(UiKit.text(this, p.name, 16,
                    UiKit.TEXT, true));
            LinearLayout metaRow = UiKit.row(this);
            TextView dur = UiKit.text(this,
                    EditMath.formatTime(p.totalMs()), 12,
                    UiKit.TEXT, true);
            dur.setBackground(UiKit.rounded(UiKit.SURFACE2, 6,
                    this));
            dur.setPadding(dp(7), dp(2), dp(7), dp(2));
            metaRow.addView(dur);
            TextView date = UiKit.text(this,
                    new SimpleDateFormat("d MMMM", new Locale("ar"))
                            .format(new Date(p.modifiedMs)),
                    12, UiKit.MUTED, false);
            date.setPadding(dp(8), 0, dp(8), 0);
            metaRow.addView(date);
            info.addView(metaRow);
            info.addView(UiKit.text(this,
                    p.clips.size() + " مقطع"
                            + (p.captions.isEmpty() ? ""
                                    : " • " + p.captions.size()
                                            + " كابشن"),
                    12, UiKit.MUTED, false));
            card.addView(info, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView menu = UiKit.text(this, "•••", 18,
                    UiKit.MUTED, true);
            menu.setPadding(dp(8), dp(8), dp(8), dp(8));
            menu.setOnClickListener(v -> projectMenu(p));
            card.addView(menu);
            card.setOnClickListener(v -> openProject(p));
            body.addView(card);
        }
    }

    private void projectMenu(final Project p) {
        new AlertDialog.Builder(this)
                .setTitle(p.name)
                .setItems(new String[]{"فتح المشروع",
                        "حذف المشروع"}, (d, which) -> {
                    if (which == 0) {
                        openProject(p);
                    } else {
                        confirm("حذف المشروع؟",
                                "سيُحذف «" + p.name
                                        + "» نهائيًا. ملفات "
                                        + "الفيديو الأصلية لا تُمس.",
                                () -> {
                                    store.delete(p);
                                    showHome();
                                });
                    }
                })
                .show();
    }

    private void openProject(Project p) {
        project = p;
        selectedClip = 0;
        selectedText = -1;
        selectedImage = -1;
        undoStack.clear();
        redoStack.clear();
        panel = "clips"; sheetOpen = false;
        showEditor();
    }

    private void startNewProject(String targetPanel) {
        project = new Project();
        selectedClip = 0;
        selectedText = -1;
        selectedImage = -1;
        undoStack.clear();
        redoStack.clear();
        panel = targetPanel == null ? "clips" : targetPanel;
        store.save(project);
        showEditor();
        pickClips();
    }

    private void buildTemplates(LinearLayout body) {
        body.addView(UiKit.text(this, "قوالب جاهزة", 24,
                UiKit.TEXT, true));
        body.addView(UiKit.hint(this,
                "كل قالب يضبط الأبعاد ونمط الكابشن والفلتر "
                + "دفعة واحدة، ثم تختار مقاطعك وتكمل. كل شيء "
                + "قابل للتعديل بعدها."));
        String[][] templates = {
                {"ريلز كابشن نابض", "9:16 • كابشن منبثق أصفر • فلتر حيوي",
                        "9:16", "pop", "vivid"},
                {"كاريوكي كلمات", "9:16 • تلوين كلمة كلمة • فلتر دافئ",
                        "9:16", "karaoke", "warm"},
                {"يوتيوب نظيف", "16:9 • كابشن صندوق • بدون فلتر",
                        "16:9", "box", "none"},
                {"سينمائي هادئ", "16:9 • كابشن تلاشي • فيلم باهت",
                        "16:9", "fade", "faded"},
                {"مربع اجتماعي", "1:1 • كابشن منبثق • فلتر تباين",
                        "1:1", "pop", "contrastPop"},
                {"بورتريه كلاسيكي", "4:5 • كابشن صندوق • سيبيا",
                        "4:5", "box", "sepia"},
        };
        for (String[] t : templates) {
            LinearLayout card = UiKit.column(this);
            card.setBackground(UiKit.rounded(UiKit.SURFACE, 16,
                    this));
            card.setPadding(dp(16), dp(14), dp(16), dp(14));
            LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, dp(5), 0, dp(5));
            card.setLayoutParams(lp);
            card.addView(UiKit.text(this, t[0], 17,
                    UiKit.TEXT, true));
            card.addView(UiKit.text(this, t[1], 13,
                    UiKit.MUTED, false));
            card.setOnClickListener(v -> {
                project = new Project();
                project.name = t[0];
                project.ratio = t[2];
                project.captionStyle = t[3];
                project.captionsBurned = true;
                selectedClip = 0;
                panel = "clips"; sheetOpen = true;
                store.save(project);
                // Filter applies to clips once added via panel.
                pendingTemplateFilter = t[4];
                showEditor();
                pickClips();
            });
            body.addView(card);
        }
    }

    private String pendingTemplateFilter = null;

    private void buildMe(LinearLayout body) {
        body.addView(UiKit.text(this, "أنا", 24,
                UiKit.TEXT, true));
        LinearLayout info = UiKit.column(this);
        info.setBackground(UiKit.rounded(UiKit.SURFACE, 16,
                this));
        info.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(14), 0, dp(6));
        info.setLayoutParams(lp);
        info.addView(UiKit.text(this, "نسخة الكمبيوتر", 16,
                UiKit.TEXT, true));
        info.addView(UiKit.hint(this,
                "مع التطبيق ملف Montaji-Desktop.html — افتحه في "
                + "Chrome أو Edge على الكمبيوتر وستجد نفس المحرر: "
                + "قص ودمج ونصوص وفلاتر وانتقالات وحذف صمت "
                + "وكابشن وتصدير، كله دون إنترنت ودون علامة "
                + "مائية. توليد الكابشن العربي من الكلام يكون "
                + "هنا في الجوال، وتصدّر SRT لتستخدمه هناك."));
        body.addView(info);
        Button devInfo = UiKit.button(this,
                "معلوماتي", UiKit.ACCENT, 0xFFFFFFFF);
        devInfo.setOnClickListener(v -> DeveloperInfo.show(this,
                UiKit.ACCENT, UiKit.TEXT, UiKit.MUTED, UiKit.SURFACE2));
        body.addView(devInfo);
        Button legal = UiKit.button(this,
                "حول التطبيق والتراخيص", UiKit.SURFACE2,
                UiKit.MUTED);
        legal.setOnClickListener(v -> new AlertDialog.Builder(
                MainActivity.this)
                .setTitle("حول مونتاجي")
                .setMessage(LegalNotices.TEXT)
                .setPositiveButton("تم", null)
                .show());
        body.addView(legal);
    }

    private void confirm(String title, String message,
            final Runnable onYes) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("نعم", (d, w) -> onYes.run())
                .setNegativeButton("إلغاء", null)
                .show();
    }

    // ------------------------------------------------ editor

    private Icons.IconView iconButton(int icon, int color,
            View.OnClickListener listener) {
        Icons.IconView view = new Icons.IconView(this, icon, color);
        view.setLayoutParams(new LinearLayout.LayoutParams(
                dp(42), dp(42)));
        view.setPadding(dp(7), dp(7), dp(7), dp(7));
        UiKit.ripple(view, 21);
        view.setOnClickListener(listener);
        return view;
    }

    private void showEditor() {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(UiKit.BG);
        LinearLayout root = UiKit.column(this);
        root.setBackgroundColor(UiKit.BG);
        frame.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        // Top bar: close + help (right in RTL), name, gear,
        // export pill.
        LinearLayout top = UiKit.row(this);
        top.setPadding(dp(8), dp(6), dp(8), dp(2));
        top.addView(iconButton(Icons.CLOSE, UiKit.TEXT, v -> {
            store.save(project);
            showHome();
        }));
        top.addView(iconButton(Icons.HELP, UiKit.MUTED,
                v -> showHelp()));
        final TextView nameView = UiKit.text(this, project.name,
                15, UiKit.TEXT, true);
        nameView.setGravity(Gravity.CENTER);
        nameView.setOnClickListener(v -> renameProject(nameView));
        top.addView(nameView, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(iconButton(Icons.GEAR, UiKit.TEXT,
                v -> showPreviewSettings()));
        TextView export = UiKit.text(this, "تصدير", 15,
                Color.WHITE, true);
        export.setPadding(dp(24), dp(9), dp(24), dp(9));
        android.graphics.drawable.GradientDrawable exportBg =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable
                                .Orientation.LEFT_RIGHT,
                        new int[]{0xFF7C3AED, 0xFFA855F7});
        exportBg.setCornerRadius(dp(12));
        export.setBackground(exportBg);
        export.setOnClickListener(v -> showExportDialog());
        top.addView(export);
        root.addView(top);

        // Preview (fixed area; tools never resize it).
        previewFrame = new FrameLayout(this);
        previewFrame.setBackgroundColor(Color.BLACK);
        surfaceView = new SurfaceView(this);
        previewFrame.addView(surfaceView,
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout previewWrap = UiKit.column(this);
        previewWrap.setGravity(Gravity.CENTER);
        previewWrap.setBackgroundColor(0xFF08080F);
        previewWrap.addView(previewFrame);
        root.addView(previewWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Transport row: undo/redo/delete/duplicate/split/
        // keyframe/crop ... play. Timecode with frames below.
        LinearLayout transport = UiKit.row(this);
        transport.setPadding(dp(6), dp(2), dp(6), dp(0));
        transport.addView(iconButton(Icons.UNDO, UiKit.TEXT,
                v -> undo()));
        transport.addView(iconButton(Icons.REDO, UiKit.TEXT,
                v -> redo()));
        transport.addView(iconButton(Icons.TRASH, UiKit.TEXT,
                v -> deleteSelectedClip()));
        transport.addView(iconButton(Icons.COPY, UiKit.TEXT,
                v -> duplicateSelectedClip()));
        transport.addView(iconButton(Icons.SCISSORS, UiKit.TEXT,
                v -> splitAtPlayhead()));
        transport.addView(iconButton(Icons.KEYFRAME, UiKit.TEXT,
                v -> {
                    panel = "text"; sheetOpen = true;
                    buildToolbar();
                    refreshPanel();
                    toast("اختر نصًا ثم فعّل «حركة من موضع "
                            + "لموضع»");
                }));
        transport.addView(iconButton(Icons.CROP, UiKit.TEXT,
                v -> {
                    panel = "ratio"; sheetOpen = true;
                    buildToolbar();
                    refreshPanel();
                }));
        View spacer = new View(this);
        transport.addView(spacer, new LinearLayout.LayoutParams(
                0, 1, 1f));
        playButton = iconButton(Icons.PLAY, UiKit.TEXT,
                v -> togglePlay());
        transport.addView(playButton);
        root.addView(transport);

        LinearLayout timeRow = UiKit.row(this);
        timeRow.setPadding(dp(14), 0, dp(14), dp(2));
        timeLabel = UiKit.text(this, "00:00 00f / 00:00", 13,
                UiKit.TEXT, true);
        timeRow.addView(timeLabel);
        View timeSpacer = new View(this);
        timeRow.addView(timeSpacer, new LinearLayout.LayoutParams(
                0, 1, 1f));
        timeRow.addView(UiKit.text(this,
                "اسحب الشريط • قرّب بإصبعين للتكبير", 11,
                UiKit.MUTED, false));
        root.addView(timeRow);
        // SeekBar kept hidden for state compatibility.
        seekBar = new SeekBar(this);
        seekBar.setMax(10000);
        seekBar.setVisibility(View.GONE);
        root.addView(seekBar);

        // Layered timeline.
        timelineView = new TimelineView(this);
        timelineView.bind(project, timelineListener());
        root.addView(timelineView);

        // Category bar with icons.
        toolbarBox = UiKit.row(this);
        toolbarBox.setBackgroundColor(0xFF101018);
        toolbarBox.setPadding(dp(4), dp(4), dp(4), dp(6));
        HorizontalScrollView toolbarScroll =
                new HorizontalScrollView(this);
        toolbarScroll.setHorizontalScrollBarEnabled(false);
        toolbarScroll.addView(toolbarBox);
        root.addView(toolbarScroll);

        // Tool sheet: overlays the timeline, never resizes the
        // preview. Handle + title + close, 48% of screen height.
        sheetView = UiKit.column(this);
        android.graphics.drawable.GradientDrawable sheetBg =
                new android.graphics.drawable.GradientDrawable();
        sheetBg.setColor(UiKit.SHEET);
        float r = dp(20);
        sheetBg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        sheetView.setBackground(sheetBg);
        sheetView.setElevation(dp(12));
        View handle = new View(this);
        handle.setBackground(UiKit.rounded(0xFF3D3D52, 3, this));
        LinearLayout.LayoutParams handleLp =
                new LinearLayout.LayoutParams(dp(40), dp(4));
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handleLp.setMargins(0, dp(8), 0, dp(2));
        sheetView.addView(handle, handleLp);
        LinearLayout sheetHead = UiKit.row(this);
        sheetHead.setPadding(dp(16), dp(2), dp(8), dp(2));
        sheetTitle = UiKit.text(this, "", 15, UiKit.TEXT, true);
        sheetHead.addView(sheetTitle,
                new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        sheetHead.addView(iconButton(Icons.CLOSE, UiKit.MUTED,
                v -> {
                    sheetOpen = false;
                    refreshPanel();
                    buildToolbar();
                }));
        sheetView.addView(sheetHead);
        ScrollView panelScroll = new ScrollView(this);
        panelBox = UiKit.column(this);
        panelBox.setPadding(dp(14), dp(2), dp(14), dp(16));
        panelScroll.addView(panelBox);
        sheetView.addView(panelScroll,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 0,
                        1f));
        FrameLayout.LayoutParams sheetLp =
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
        sheetLp.gravity = Gravity.BOTTOM;
        frame.addView(sheetView, sheetLp);
        frame.post(() -> {
            int h = (int) (frame.getHeight() * 0.40f);
            if (h > 0) {
                FrameLayout.LayoutParams lp =
                        (FrameLayout.LayoutParams) sheetView
                                .getLayoutParams();
                lp.height = h;
                sheetView.setLayoutParams(lp);
            }
        });

        setContentView(frame);
        buildToolbar();
        refreshTimeline();
        refreshPanel();
        layoutPreview();
        rebuildPreview();
        ui.removeCallbacks(tickRunnable);
        ui.post(tickRunnable);
    }

    private TimelineView.Listener timelineListener() {
        return new TimelineView.Listener() {
            @Override
            public void onScrub(long positionMs, boolean finished) {
                Player p = activePlayer();
                if (p != null) {
                    if (p.isPlaying()) p.setPlayWhenReady(false);
                    p.seekTo(positionMs);
                }
                updateTimeLabel(positionMs);
            }

            @Override
            public void onSelectClip(int index) {
                selectedClip = index;
                refreshPanel();
            }

            @Override
            public void onTrimBegin(int index) {
                pushUndo();
            }

            @Override
            public void onTrimStart(int index, long newTrimStartMs,
                    boolean commit) {
                Project.Clip clip = project.clips.get(index);
                if (!commit && clip.trimStartMs == newTrimStartMs) {
                    return;
                }
                if (commit) {
                    scheduleRebuild();
                    refreshPanel();
                } else {
                    clip.trimStartMs = newTrimStartMs;
                    Player p = activePlayer();
                    if (p != null) {
                        p.seekTo(project.clipStartMs(index));
                    }
                    updateTimeLabel(project.clipStartMs(index));
                }
            }

            @Override
            public void onTrimEnd(int index, long newTrimEndMs,
                    boolean commit) {
                Project.Clip clip = project.clips.get(index);
                if (commit) {
                    scheduleRebuild();
                    refreshPanel();
                } else {
                    clip.trimEndMs = newTrimEndMs >= clip.durationMs
                            ? 0 : newTrimEndMs;
                    long endPos = project.clipStartMs(index)
                            + clip.timelineMs();
                    Player p = activePlayer();
                    if (p != null) p.seekTo(Math.max(0,
                            endPos - 30));
                    updateTimeLabel(endPos);
                }
            }

            @Override
            public void onTransitionTap(int clipIndex) {
                selectedClip = clipIndex;
                panel = "transition"; sheetOpen = true;
                buildToolbar();
                refreshPanel();
                Player p = activePlayer();
                if (p != null) {
                    p.seekTo(Math.max(0,
                            project.clipStartMs(clipIndex + 1)
                                    - 400));
                }
            }

            @Override
            public void onAddClip() {
                pickClips();
            }

            @Override
            public void onOverlayTap(String kind, int index) {
                if ("text".equals(kind)) {
                    selectedText = index;
                    panel = "text"; sheetOpen = true;
                } else if ("sticker".equals(kind)) {
                    selectedImage = index;
                    panel = "sticker"; sheetOpen = true;
                } else {
                    panel = "ai"; sheetOpen = true;
                }
                buildToolbar();
                refreshPanel();
            }

            @Override
            public Bitmap thumbFor(Project.Clip clip) {
                String key = clip.uri + "@" + clip.trimStartMs;
                Bitmap cached = thumbCache.get(key);
                if (cached == null) {
                    loadThumbnail(clip, null);
                }
                return cached;
            }
        };
    }

    private void showHelp() {
        new AlertDialog.Builder(this)
                .setTitle("كيف يعمل مونتاجي؟")
                .setMessage("• اسحب الخط الزمني تحت المؤشر الأوسط، "
                        + "وقرّب بإصبعين لتكبيره.\n"
                        + "• حدّد مقطعًا واسحب حافتيه البيضاوين "
                        + "للقص مباشرة.\n"
                        + "• اضغط علامة × بين مقطعين لاختيار "
                        + "الانتقال.\n"
                        + "• من «ذكاء وكابشن»: نزّل نموذج الكابشن "
                        + "مرة واحدة ثم «تنظيف ذكي شامل» يحذف "
                        + "الصمت والكلمات الزائدة ويضيف كابشنًا "
                        + "عربيًا متحركًا.\n"
                        + "• التصدير بجودة حتى 4K وبدون علامة "
                        + "مائية.")
                .setPositiveButton("فهمت", null)
                .show();
    }

    /** Preview quality/FPS sheet (real: rebuilds preview). */
    private void showPreviewSettings() {
        LinearLayout box = UiKit.column(this);
        box.setPadding(dp(20), dp(8), dp(20), dp(4));
        box.addView(UiKit.sectionTitle(this, "معاينة الجودة"));
        LinearLayout qualityRow = UiKit.row(this);
        final int[] qualities = {0, 480, 720, 1080};
        final String[] qualityNames = {"تلقائي", "منخفض",
                "متوسط", "عالي"};
        final Button[] qButtons = new Button[qualities.length];
        for (int i = 0; i < qualities.length; i++) {
            final int q = qualities[i];
            qButtons[i] = UiKit.chip(this, qualityNames[i],
                    previewQuality == q);
            final int index = i;
            qButtons[i].setOnClickListener(v -> {
                previewQuality = q;
                for (int j = 0; j < qButtons.length; j++) {
                    qButtons[j].setBackground(UiKit.rounded(
                            j == index ? UiKit.ACCENT
                                    : UiKit.SURFACE2, 12, this));
                }
                rebuildPreview();
            });
            qualityRow.addView(qButtons[i]);
        }
        box.addView(qualityRow);
        box.addView(UiKit.hint(this,
                "انتقل إلى دقة أقل إذا لم يكن التشغيل سلسًا"));
        box.addView(UiKit.sectionTitle(this,
                "معدل إطارات المعاينة FPS"));
        LinearLayout fpsRow = UiKit.row(this);
        final int[] fpsValues = {0, 16, 24, 30, 60};
        final String[] fpsNames = {"تلقائي", "16", "24", "30",
                "60"};
        final Button[] fButtons = new Button[fpsValues.length];
        for (int i = 0; i < fpsValues.length; i++) {
            final int fps = fpsValues[i];
            fButtons[i] = UiKit.chip(this, fpsNames[i],
                    previewFps == fps);
            final int index = i;
            fButtons[i].setOnClickListener(v -> {
                previewFps = fps;
                for (int j = 0; j < fButtons.length; j++) {
                    fButtons[j].setBackground(UiKit.rounded(
                            j == index ? UiKit.ACCENT
                                    : UiKit.SURFACE2, 12, this));
                }
                rebuildPreview();
            });
            fpsRow.addView(fButtons[i]);
        }
        box.addView(fpsRow);
        box.addView(UiKit.hint(this,
                "انتقل إلى FPS أقل إذا لم يكن التشغيل سلسًا. "
                + "إعدادات المعاينة لا تؤثر في جودة التصدير."));
        new AlertDialog.Builder(this)
                .setTitle("إعدادات المعاينة")
                .setView(box)
                .setPositiveButton("تم", null)
                .show();
    }

    private void deleteSelectedClip() {
        if (project.clips.isEmpty()) return;
        pushUndo();
        project.clips.remove(currentClipIndex());
        selectedClip = Math.max(0, Math.min(selectedClip,
                project.clips.size() - 1));
        scheduleRebuild();
        refreshPanel();
        toast("حُذف المقطع");
    }

    private void duplicateSelectedClip() {
        Project.Clip clip = currentClip();
        if (clip == null) return;
        pushUndo();
        project.clips.add(selectedClip + 1, clip.copy());
        selectedClip++;
        scheduleRebuild();
        refreshPanel();
        toast("نُسخ المقطع");
    }

    private int currentClipIndex() {
        return Math.max(0, Math.min(selectedClip,
                project.clips.size() - 1));
    }

    private void renameProject(final TextView nameView) {
        final EditText input = new EditText(this);
        input.setText(project.name);
        input.setSelection(input.getText().length());
        new AlertDialog.Builder(this)
                .setTitle("اسم المشروع")
                .setView(input)
                .setPositiveButton("حفظ", (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (!name.isEmpty()) {
                        project.name = name;
                        nameView.setText(name);
                        store.save(project);
                    }
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void layoutPreview() {
        if (previewFrame == null) return;
        previewFrame.post(() -> {
            ViewGroup parent = (ViewGroup) previewFrame.getParent();
            int availW = parent.getWidth();
            int availH = parent.getHeight();
            if (availW <= 0 || availH <= 0) return;
            float aspect = EditorEngine.aspectOf(project);
            int maxH = (int) (getResources().getDisplayMetrics()
                    .heightPixels * 0.46f);
            int capH = Math.min(availH, maxH);
            int w = availW;
            int h = Math.round(w / aspect);
            if (h > capH) {
                h = capH;
                w = Math.round(h * aspect);
            }
            LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(w, h);
            lp.gravity = Gravity.CENTER;
            previewFrame.setLayoutParams(lp);
        });
    }

    private void togglePlay() {
        Player p = activePlayer();
        if (p == null || project.clips.isEmpty()) {
            toast("أضف مقطع فيديو أولًا");
            return;
        }
        if (p.isPlaying()) {
            p.setPlayWhenReady(false);
        } else {
            if (p.getPlaybackState() == Player.STATE_ENDED) {
                p.seekTo(0);
            }
            p.setPlayWhenReady(true);
        }
    }

    private void tick() {
        Player p = activePlayer();
        if (p == null || project == null) return;
        long pos = Math.max(0, p.getCurrentPosition());
        updateTimeLabel(pos);
        if (timelineView != null) timelineView.setPlayhead(pos);
        if (playButton != null) {
            // Swap icon by rebuilding drawable state: color cue
            // plus content description; icon itself toggles via
            // tag check to avoid churn.
            Object tag = playButton.getTag();
            boolean playing = p.isPlaying();
            if (tag == null || (Boolean) tag != playing) {
                playButton.setTag(playing);
                Icons.IconView fresh = iconButton(
                        playing ? Icons.PAUSE : Icons.PLAY,
                        UiKit.TEXT, v -> togglePlay());
                fresh.setTag(playing);
                ViewGroup parent = (ViewGroup) playButton
                        .getParent();
                if (parent != null) {
                    int idx = parent.indexOfChild(playButton);
                    parent.removeView(playButton);
                    parent.addView(fresh, idx);
                    playButton = fresh;
                }
            }
        }
    }

    private void updateTimeLabel(long posMs) {
        if (timeLabel == null || project == null) return;
        int fps = previewFps > 0 ? previewFps : 30;
        timeLabel.setText(EditMath.formatTimeFrames(posMs, fps)
                + " / " + EditMath.formatTime(project.totalMs()));
    }

    private long playheadMs() {
        Player p = activePlayer();
        return p == null ? 0 : Math.max(0, p.getCurrentPosition());
    }

    // ------------------------------------------------ preview

    private final Runnable timelineRunnable = new Runnable() {
        @Override public void run() {
            refreshTimeline();
            if (project != null) store.save(project);
        }
    };

    private void scheduleRebuild() {
        ui.removeCallbacks(rebuildRunnable);
        ui.postDelayed(rebuildRunnable, 350);
        ui.removeCallbacks(timelineRunnable);
        ui.postDelayed(timelineRunnable, 250);
    }

    private void rebuildPreview() {
        if (project == null || surfaceView == null) return;
        layoutPreview();
        if (project.clips.isEmpty()) {
            releasePlayers();
            updateTimeLabel(0);
            return;
        }
        long pos = playheadMs();
        boolean wasPlaying = activePlayer() != null
                && activePlayer().isPlaying();
        try {
            if (usingFallback) {
                buildFallbackPreview(pos, wasPlaying);
                return;
            }
            if (compositionPlayer == null) {
                compositionPlayer = new CompositionPlayer.Builder(
                        this).build();
                compositionPlayer.addListener(new Player.Listener() {
                    @Override
                    public void onPlayerError(
                            PlaybackException error) {
                        // Honest fallback: simple playlist preview,
                        // effects still apply on export.
                        usingFallback = true;
                        toast("تعذّرت المعاينة الكاملة، فعّلت "
                                + "معاينة بسيطة. المؤثرات تظهر "
                                + "في التصدير.");
                        rebuildPreview();
                    }
                });
            }
            Composition composition = EditorEngine.buildComposition(
                    this, project,
                    previewQuality > 0 ? previewQuality : 720,
                    previewFps);
            compositionPlayer.setVideoSurfaceView(surfaceView);
            compositionPlayer.setComposition(composition, pos);
            compositionPlayer.prepare();
            compositionPlayer.setPlayWhenReady(wasPlaying);
        } catch (Exception e) {
            usingFallback = true;
            buildFallbackPreview(pos, wasPlaying);
        }
    }

    private void buildFallbackPreview(long pos, boolean wasPlaying) {
        try {
            if (fallbackPlayer == null) {
                fallbackPlayer = new ExoPlayer.Builder(this).build();
            }
            List<MediaItem> items = new ArrayList<>();
            for (Project.Clip clip : project.clips) {
                MediaItem.Builder b = new MediaItem.Builder()
                        .setUri(Uri.parse(clip.uri));
                if (!clip.isImage) {
                    MediaItem.ClippingConfiguration.Builder cfg =
                            new MediaItem.ClippingConfiguration
                                    .Builder()
                                    .setStartPositionMs(
                                            clip.trimStartMs);
                    if (clip.trimEndMs > 0) {
                        cfg.setEndPositionMs(clip.trimEndMs);
                    }
                    b.setClippingConfiguration(cfg.build());
                }
                items.add(b.build());
            }
            fallbackPlayer.setVideoSurfaceView(surfaceView);
            fallbackPlayer.setMediaItems(items);
            fallbackPlayer.prepare();
            // Map timeline position to item + offset.
            long cursor = 0;
            for (int i = 0; i < project.clips.size(); i++) {
                long d = project.clips.get(i).timelineMs();
                if (pos < cursor + d || i == project.clips.size() - 1) {
                    fallbackPlayer.seekTo(i,
                            Math.max(0, pos - cursor));
                    break;
                }
                cursor += d;
            }
            fallbackPlayer.setPlayWhenReady(wasPlaying);
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------ timeline

    private void refreshTimeline() {
        if (timelineView == null || project == null) return;
        timelineView.bind(project, timelineListener());
        timelineView.setSelectedClip(selectedClip);
        timelineView.refresh();
    }

    private void loadThumbnail(final Project.Clip clip,
            final ImageView view) {
        String key = clip.uri + "@" + clip.trimStartMs;
        Bitmap cached = thumbCache.get(key);
        if (cached != null) {
            if (view != null) view.setImageBitmap(cached);
            return;
        }
        if (!thumbLoading.add(key)) return;
        new Thread(() -> {
            Bitmap bmp = null;
            try {
                if (clip.isImage) {
                    InputStream in = getContentResolver()
                            .openInputStream(Uri.parse(clip.uri));
                    if (in != null) {
                        android.graphics.BitmapFactory.Options o =
                                new android.graphics.BitmapFactory
                                        .Options();
                        o.inSampleSize = 8;
                        bmp = android.graphics.BitmapFactory
                                .decodeStream(in, null, o);
                        in.close();
                    }
                } else {
                    MediaMetadataRetriever retriever =
                            new MediaMetadataRetriever();
                    retriever.setDataSource(this,
                            Uri.parse(clip.uri));
                    bmp = retriever.getFrameAtTime(
                            clip.trimStartMs * 1000,
                            MediaMetadataRetriever
                                    .OPTION_CLOSEST_SYNC);
                    retriever.release();
                    if (bmp != null && bmp.getWidth() > 320) {
                        bmp = Bitmap.createScaledBitmap(bmp, 320,
                                Math.max(1, 320 * bmp.getHeight()
                                        / bmp.getWidth()), true);
                    }
                }
            } catch (Exception ignored) {
            }
            thumbLoading.remove(key);
            if (bmp != null) {
                thumbCache.put(key, bmp);
                final Bitmap result = bmp;
                ui.post(() -> {
                    if (view != null) {
                        view.setImageBitmap(result);
                    }
                    if (timelineView != null) {
                        timelineView.refresh();
                    }
                });
            }
        }).start();
    }

    // ------------------------------------------------ toolbar

    private void buildToolbar() {
        if (toolbarBox == null) return;
        toolbarBox.removeAllViews();
        String[][] tabs = {
                {"clips", "تحرير"}, {"text", "نص"},
                {"audio", "صوتي"}, {"ai", "ذكاء وكابشن"},
                {"vfx", "مؤثرات"}, {"layers", "طبقات"},
                {"effects", "تعديل"}, {"transition", "انتقالات"},
                {"trim", "قص وسرعة"}, {"sticker", "ملصق"},
                {"ratio", "الخلفية"},
        };
        int[] icons = {Icons.SCISSORS, Icons.TEXT, Icons.MUSIC,
                Icons.AI, Icons.SPARKLE, Icons.LAYERS,
                Icons.SLIDERS, Icons.TRANSITION, Icons.GAUGE,
                Icons.IMAGE, Icons.BACKGROUND};
        for (int i = 0; i < tabs.length; i++) {
            final String id = tabs[i][0];
            boolean active = panel.equals(id) && sheetOpen;
            LinearLayout item = UiKit.column(this);
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(10), dp(2), dp(10), dp(2));
            if (active) {
                item.setBackground(UiKit.rounded(0xFF241B3D, 12,
                        this));
            }
            Icons.IconView icon = new Icons.IconView(this,
                    icons[i],
                    active ? UiKit.ACCENT : UiKit.TEXT);
            item.addView(icon, new LinearLayout.LayoutParams(
                    dp(27), dp(27)));
            TextView label = UiKit.text(this, tabs[i][1], 11.5f,
                    active ? UiKit.ACCENT : UiKit.MUTED, active);
            label.setGravity(Gravity.CENTER);
            item.addView(label);
            item.setOnClickListener(v -> {
                if (panel.equals(id) && sheetOpen) {
                    sheetOpen = false;
                } else {
                    panel = id;
                    sheetOpen = true;
                }
                buildToolbar();
                refreshPanel();
            });
            toolbarBox.addView(item);
        }
    }

    private void refreshPanel() {
        if (panelBox == null || project == null) return;
        if (sheetView != null) {
            sheetView.setVisibility(sheetOpen
                    ? View.VISIBLE : View.GONE);
            if (sheetTitle != null) {
                sheetTitle.setText(panelTitle(panel));
            }
        }
        panelBox.removeAllViews();
        switch (panel) {
            case "trim": panelTrim(); break;
            case "text": panelText(); break;
            case "sticker": panelSticker(); break;
            case "ai": panelAi(); break;
            case "effects": panelEffects(); break;
            case "transition": panelTransition(); break;
            case "audio": panelAudio(); break;
            case "ratio": panelRatio(); break;
            case "layers": panelLayers(); break;
            case "vfx": panelVfx(); break;
            default: panelClips(); break;
        }
    }

    private String panelTitle(String id) {
        switch (id) {
            case "text": return "النص";
            case "audio": return "الصوتيات";
            case "ai": return "ذكاء وكابشن";
            case "vfx": return "المؤثرات";
            case "layers": return "الطبقات";
            case "effects": return "التعديل والفلاتر";
            case "transition": return "الانتقالات";
            case "trim": return "القص والسرعة";
            case "sticker": return "الملصقات";
            case "ratio": return "الخلفية والأبعاد";
            default: return "تحرير المقاطع";
        }
    }

    private Project.Clip currentClip() {
        if (project.clips.isEmpty()) return null;
        selectedClip = Math.max(0, Math.min(selectedClip,
                project.clips.size() - 1));
        return project.clips.get(selectedClip);
    }

    private void pushUndo() {
        try {
            undoStack.add(project.toJson());
            while (undoStack.size() > 30) undoStack.remove(0);
            redoStack.clear();
        } catch (Exception ignored) {
        }
    }

    private void redo() {
        if (redoStack.isEmpty()) {
            toast("لا يوجد ما يمكن إعادته");
            return;
        }
        try {
            undoStack.add(project.toJson());
            String json = redoStack.remove(redoStack.size() - 1);
            project = Project.fromJson(json);
            selectedClip = Math.min(selectedClip,
                    Math.max(0, project.clips.size() - 1));
            store.save(project);
            refreshTimeline();
            refreshPanel();
            rebuildPreview();
            toast("تمت الإعادة");
        } catch (Exception e) {
            toast("تعذّرت الإعادة");
        }
    }

    private void undo() {
        if (undoStack.isEmpty()) {
            toast("لا يوجد ما يمكن التراجع عنه");
            return;
        }
        try {
            redoStack.add(project.toJson());
            String json = undoStack.remove(undoStack.size() - 1);
            project = Project.fromJson(json);
            selectedClip = Math.min(selectedClip,
                    Math.max(0, project.clips.size() - 1));
            store.save(project);
            refreshTimeline();
            refreshPanel();
            rebuildPreview();
            toast("تم التراجع");
        } catch (Exception e) {
            toast("تعذّر التراجع");
        }
    }

    // ------------------------------------------------ picking

    private void pickClips() {
        String[] perms = Build.VERSION.SDK_INT >= 33
                ? new String[]{
                        Manifest.permission.READ_MEDIA_VIDEO,
                        Manifest.permission.READ_MEDIA_IMAGES}
                : new String[]{
                        Manifest.permission
                                .READ_EXTERNAL_STORAGE};
        boolean granted = true;
        for (String perm : perms) {
            if (checkSelfPermission(perm)
                    != PackageManager.PERMISSION_GRANTED) {
                granted = false;
            }
        }
        if (!granted) {
            requestPermissions(perms, REQ_MEDIA);
            return;
        }
        showMediaPicker();
    }

    private void showMediaPicker() {
        final View editorRoot = findViewById(android.R.id.content);
        MediaPicker picker = new MediaPicker(this,
                new MediaPicker.Listener() {
                    @Override
                    public void onPicked(List<Uri> uris) {
                        showEditor();
                        pushUndo();
                        int added = 0;
                        for (Uri uri : uris) {
                            if (addClipFromUri(uri, true)) {
                                added++;
                            }
                        }
                        if (added > 0) {
                            if (pendingTemplateFilter != null) {
                                for (Project.Clip clip
                                        : project.clips) {
                                    clip.filter =
                                            pendingTemplateFilter;
                                }
                                pendingTemplateFilter = null;
                            }
                            toast("أُضيف " + added + " مقطع");
                            scheduleRebuild();
                            refreshPanel();
                        }
                    }

                    @Override
                    public void onCancel() {
                        showEditor();
                    }

                    @Override
                    public void onPickFromFiles() {
                        showEditor();
                        pickClipsFromFiles();
                    }
                });
        setContentView(picker);
    }

    private void pickClipsFromFiles() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{"video/*", "image/*"});
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, REQ_CLIPS);
    }

    private void pickAudio() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("audio/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, REQ_MUSIC);
    }

    private void pickSticker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("image/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, REQ_STICKER);
    }

    private void pickSrt() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("*/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivityForResult(intent, REQ_SRT);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode,
            Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null
                || project == null) {
            return;
        }
        List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount();
                    i++) {
                uris.add(data.getClipData().getItemAt(i).getUri());
            }
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        for (Uri uri : uris) {
            try {
                getContentResolver().takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {
            }
        }
        switch (requestCode) {
            case REQ_CLIPS: {
                pushUndo();
                int added = 0;
                for (Uri uri : uris) {
                    if (addClipFromUri(uri, true)) added++;
                }
                if (added > 0) {
                    toast("أُضيف " + added + " مقطع");
                    scheduleRebuild();
                    refreshPanel();
                }
                break;
            }
            case REQ_MUSIC:
                if (!uris.isEmpty()) {
                    pushUndo();
                    project.music = probeAudio(uris.get(0));
                    toast("أُضيفت الموسيقى: " + project.music.name);
                    scheduleRebuild();
                    refreshPanel();
                }
                break;
            case REQ_STICKER:
                if (!uris.isEmpty()) {
                    pushUndo();
                    Project.ImageItem item = new Project.ImageItem();
                    item.uri = uris.get(0).toString();
                    item.name = displayName(uris.get(0));
                    item.startMs = playheadMs();
                    item.endMs = Math.min(project.totalMs(),
                            item.startMs + 3000);
                    if (item.endMs <= item.startMs) {
                        item.endMs = item.startMs + 3000;
                    }
                    project.images.add(item);
                    selectedImage = project.images.size() - 1;
                    scheduleRebuild();
                    refreshPanel();
                }
                break;
            case REQ_SRT:
                if (!uris.isEmpty()) importSrt(uris.get(0));
                break;
            default:
                break;
        }
    }

    private String displayName(Uri uri) {
        String name = null;
        try {
            android.database.Cursor cursor = getContentResolver()
                    .query(uri, null, null, null, null);
            if (cursor != null) {
                int idx = cursor.getColumnIndex(
                        OpenableColumns.DISPLAY_NAME);
                if (idx >= 0 && cursor.moveToFirst()) {
                    name = cursor.getString(idx);
                }
                cursor.close();
            }
        } catch (Exception ignored) {
        }
        if (name == null) name = uri.getLastPathSegment();
        return name == null ? "ملف" : name;
    }

    private boolean addClipFromUri(Uri uri, boolean notify) {
        String type = getContentResolver().getType(uri);
        boolean isImage = type != null && type.startsWith("image/");
        Project.Clip clip = new Project.Clip();
        clip.uri = uri.toString();
        clip.name = displayName(uri);
        clip.isImage = isImage;
        try {
            if (isImage) {
                android.graphics.BitmapFactory.Options opts =
                        new android.graphics.BitmapFactory.Options();
                opts.inJustDecodeBounds = true;
                InputStream in = getContentResolver()
                        .openInputStream(uri);
                android.graphics.BitmapFactory.decodeStream(
                        in, null, opts);
                if (in != null) in.close();
                clip.width = opts.outWidth;
                clip.height = opts.outHeight;
                clip.durationMs = 3000;
                clip.trimEndMs = 3000;
            } else {
                MediaMetadataRetriever retriever =
                        new MediaMetadataRetriever();
                retriever.setDataSource(this, uri);
                clip.durationMs = parseLong(retriever
                        .extractMetadata(MediaMetadataRetriever
                                .METADATA_KEY_DURATION));
                clip.width = (int) parseLong(retriever
                        .extractMetadata(MediaMetadataRetriever
                                .METADATA_KEY_VIDEO_WIDTH));
                clip.height = (int) parseLong(retriever
                        .extractMetadata(MediaMetadataRetriever
                                .METADATA_KEY_VIDEO_HEIGHT));
                int rotation = (int) parseLong(retriever
                        .extractMetadata(MediaMetadataRetriever
                                .METADATA_KEY_VIDEO_ROTATION));
                if (rotation == 90 || rotation == 270) {
                    int tmp = clip.width;
                    clip.width = clip.height;
                    clip.height = tmp;
                }
                retriever.release();
                if (clip.durationMs <= 0) {
                    if (notify) {
                        toast("تعذّرت قراءة: " + clip.name);
                    }
                    return false;
                }
            }
        } catch (Exception e) {
            if (notify) toast("تعذّرت قراءة: " + clip.name);
            return false;
        }
        project.clips.add(clip);
        selectedClip = project.clips.size() - 1;
        return true;
    }

    private Project.AudioTrack probeAudio(Uri uri) {
        Project.AudioTrack track = new Project.AudioTrack();
        track.uri = uri.toString();
        track.name = displayName(uri);
        try {
            MediaMetadataRetriever retriever =
                    new MediaMetadataRetriever();
            retriever.setDataSource(this, uri);
            track.durationMs = parseLong(retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION));
            retriever.release();
        } catch (Exception ignored) {
        }
        return track;
    }

    private long parseLong(String s) {
        try {
            return s == null ? 0 : Long.parseLong(s);
        } catch (Exception e) {
            return 0;
        }
    }

    // ------------------------------------------------ panels

    private void panelClips() {
        Button add = UiKit.button(this, "إضافة مقاطع فيديو أو صور",
                UiKit.ACCENT, Color.WHITE);
        add.setOnClickListener(v -> pickClips());
        panelBox.addView(add);
        Project.Clip clip = currentClip();
        if (clip == null) {
            panelBox.addView(UiKit.hint(this,
                    "ابدأ بإضافة مقاطع. يمكنك اختيار عدة فيديوهات "
                    + "دفعة واحدة وستترتب على الخط الزمني، ثم قصّها "
                    + "وربطها بانتقالات وإضافة نصوص وكابشن."));
            return;
        }
        panelBox.addView(UiKit.sectionTitle(this,
                "المقطع " + (selectedClip + 1) + " من "
                        + project.clips.size() + ": " + clip.name));
        panelBox.addView(UiKit.hint(this,
                "المدة على الخط: "
                        + EditMath.formatTimeTenths(clip.timelineMs())
                        + (clip.width > 0
                                ? " • " + clip.width + "×"
                                        + clip.height : "")
                        + " • اضغط أي مقطع في الخط الزمني لتحديده."));

        LinearLayout row1 = UiKit.row(this);
        Button split = UiKit.button(this, "✂ تقسيم عند المؤشر",
                UiKit.SURFACE2, UiKit.TEXT);
        split.setOnClickListener(v -> splitAtPlayhead());
        row1.addView(split);
        Button dup = UiKit.button(this, "نسخ المقطع",
                UiKit.SURFACE2, UiKit.TEXT);
        dup.setOnClickListener(v -> {
            pushUndo();
            project.clips.add(selectedClip + 1, clip.copy());
            selectedClip++;
            scheduleRebuild();
            refreshPanel();
        });
        row1.addView(dup);
        Button del = UiKit.button(this, "حذف",
                UiKit.SURFACE2, UiKit.DANGER);
        del.setOnClickListener(v -> {
            pushUndo();
            project.clips.remove(selectedClip);
            selectedClip = Math.max(0, selectedClip - 1);
            scheduleRebuild();
            refreshPanel();
        });
        row1.addView(del);
        panelBox.addView(row1);

        LinearLayout row2 = UiKit.row(this);
        Button moveR = UiKit.button(this, "تقديم ◀",
                UiKit.SURFACE2, UiKit.TEXT);
        moveR.setOnClickListener(v -> moveClip(-1));
        row2.addView(moveR);
        Button moveL = UiKit.button(this, "تأخير ›",
                UiKit.SURFACE2, UiKit.TEXT);
        moveL.setOnClickListener(v -> moveClip(1));
        row2.addView(moveL);
        Button rotate = UiKit.button(this, "تدوير ٩٠°",
                UiKit.SURFACE2, UiKit.TEXT);
        rotate.setOnClickListener(v -> {
            pushUndo();
            clip.rotation = (clip.rotation + 90) % 360;
            scheduleRebuild();
        });
        row2.addView(rotate);
        Button flip = UiKit.button(this,
                clip.flipH ? "إلغاء العكس" : "عكس أفقي",
                UiKit.SURFACE2, UiKit.TEXT);
        flip.setOnClickListener(v -> {
            pushUndo();
            clip.flipH = !clip.flipH;
            scheduleRebuild();
            refreshPanel();
        });
        row2.addView(flip);
        panelBox.addView(row2);
    }

    private void moveClip(int delta) {
        int target = selectedClip + delta;
        if (target < 0 || target >= project.clips.size()) return;
        pushUndo();
        Project.Clip clip = project.clips.remove(selectedClip);
        project.clips.add(target, clip);
        selectedClip = target;
        scheduleRebuild();
        refreshPanel();
    }

    private void splitAtPlayhead() {
        long pos = playheadMs();
        int index = project.clipIndexAt(pos);
        if (index < 0) return;
        Project.Clip clip = project.clips.get(index);
        long local = pos - project.clipStartMs(index);
        if (local < 200 || local > clip.timelineMs() - 200) {
            toast("حرّك المؤشر داخل المقطع بعيدًا عن طرفيه");
            return;
        }
        pushUndo();
        float speed = clip.speed <= 0 ? 1f : clip.speed;
        long cutSource = clip.trimStartMs
                + Math.round(local * speed);
        Project.Clip second = clip.copy();
        if (clip.isImage) {
            clip.durationMs = local;
            clip.trimEndMs = local;
            second.durationMs = second.timelineMs() - local;
            second.trimStartMs = 0;
            second.trimEndMs = second.durationMs;
        } else {
            second.trimStartMs = cutSource;
            clip.trimEndMs = cutSource;
        }
        clip.transition = "none";
        project.clips.add(index + 1, second);
        selectedClip = index + 1;
        scheduleRebuild();
        refreshPanel();
        toast("قُسّم المقطع");
    }

    private void panelTrim() {
        final Project.Clip clip = currentClip();
        if (clip == null) {
            panelBox.addView(UiKit.hint(this, "أضف مقطعًا أولًا."));
            return;
        }
        panelBox.addView(UiKit.sectionTitle(this,
                "قص المقطع " + (selectedClip + 1)));
        if (clip.isImage) {
            panelBox.addView(UiKit.slider(this, "مدة الصورة (ثانية)",
                    0.5f, 15f, clip.timelineMs() / 1000f, "%.1f",
                    (value, fromUser) -> {
                        if (!fromUser) return;
                        clip.durationMs = Math.round(value * 1000);
                        clip.trimEndMs = clip.durationMs;
                        scheduleRebuild();
                    }));
        } else {
            float durSec = clip.durationMs / 1000f;
            panelBox.addView(UiKit.slider(this, "بداية القص (ثانية)",
                    0f, Math.max(0.1f, durSec),
                    clip.trimStartMs / 1000f, "%.2f",
                    (value, fromUser) -> {
                        if (!fromUser) return;
                        long end = clip.trimEndMs > 0
                                ? clip.trimEndMs : clip.durationMs;
                        clip.trimStartMs = Math.min(
                                Math.round(value * 1000),
                                end - 200);
                        Player p = activePlayer();
                        if (p != null) {
                            p.seekTo(project
                                    .clipStartMs(selectedClip) + 10);
                        }
                        scheduleRebuild();
                    }));
            panelBox.addView(UiKit.slider(this, "نهاية القص (ثانية)",
                    0f, Math.max(0.1f, durSec),
                    (clip.trimEndMs > 0 ? clip.trimEndMs
                            : clip.durationMs) / 1000f, "%.2f",
                    (value, fromUser) -> {
                        if (!fromUser) return;
                        clip.trimEndMs = Math.max(
                                Math.round(value * 1000),
                                clip.trimStartMs + 200);
                        if (clip.trimEndMs >= clip.durationMs) {
                            clip.trimEndMs = 0;
                        }
                        scheduleRebuild();
                    }));
            LinearLayout speeds = UiKit.row(this);
            float[] speedValues = {0.25f, 0.5f, 1f, 1.5f, 2f, 3f};
            for (float s : speedValues) {
                final float speed = s;
                Button b = UiKit.chip(this, s + "x",
                        Math.abs(clip.speed - s) < 0.01f);
                b.setOnClickListener(v -> {
                    pushUndo();
                    clip.speed = speed;
                    scheduleRebuild();
                    refreshPanel();
                });
                speeds.addView(b);
            }
            panelBox.addView(UiKit.sectionTitle(this, "السرعة"));
            panelBox.addView(speeds);
            panelBox.addView(UiKit.slider(this, "سرعة مخصصة",
                    0.25f, 3f, clip.speed, "%.2fx",
                    (value, fromUser) -> {
                        if (!fromUser) return;
                        clip.speed = value;
                        scheduleRebuild();
                    }));
            panelBox.addView(UiKit.sectionTitle(this,
                    "سرعة المنحنى"));
            String[] curveNames = {"بدون", "بطيء-سريع-بطيء",
                    "تسريع تدريجي", "إبطاء تدريجي",
                    "سريع-بطيء-سريع"};
            LinearLayout curves = UiKit.row(this);
            for (int i = 0; i < curveNames.length; i++) {
                final int curve = i;
                Button b = UiKit.chip(this, curveNames[i],
                        clip.speedCurve == curve);
                b.setOnClickListener(v -> {
                    pushUndo();
                    clip.speedCurve = curve;
                    scheduleRebuild();
                    refreshPanel();
                });
                curves.addView(b);
            }
            HorizontalScrollView curveScroll =
                    new HorizontalScrollView(this);
            curveScroll.setHorizontalScrollBarEnabled(false);
            curveScroll.addView(curves);
            panelBox.addView(curveScroll);
        }
        panelBox.addView(UiKit.slider(this, "مستوى صوت المقطع",
                0f, 1f, clip.muted ? 0f : clip.volume, "%.2f",
                (value, fromUser) -> {
                    if (!fromUser) return;
                    clip.volume = value;
                    clip.muted = value <= 0.01f;
                    scheduleRebuild();
                }));
        panelBox.addView(UiKit.hint(this,
                "القص والسرعة يظهران مباشرة في المعاينة، والصوت "
                + "يحافظ على نبرته عند تغيير السرعة."));
    }

    private static final int[] TEXT_COLORS = {
            0xFFFFFFFF, 0xFFFFD60A, 0xFF22D3EE, 0xFF8B5CF6,
            0xFFF87171, 0xFF34D399, 0xFFFF8A3D, 0xFF000000
    };
    private static final String[] TEXT_COLOR_NAMES = {
            "أبيض", "أصفر", "سماوي", "بنفسجي", "أحمر", "أخضر",
            "برتقالي", "أسود"
    };

    private void panelText() {
        Button add = UiKit.button(this, "إضافة نص عند المؤشر",
                UiKit.ACCENT, Color.WHITE);
        add.setOnClickListener(v -> {
            pushUndo();
            Project.TextItem item = new Project.TextItem();
            item.text = "اكتب نصك هنا";
            item.startMs = playheadMs();
            item.endMs = Math.min(Math.max(project.totalMs(),
                    item.startMs + 3000), item.startMs + 3000);
            project.texts.add(item);
            selectedText = project.texts.size() - 1;
            scheduleRebuild();
            refreshPanel();
            editTextDialog(item);
        });
        panelBox.addView(add);
        if (project.texts.isEmpty()) {
            panelBox.addView(UiKit.hint(this,
                    "نصوص بعناوين متحركة: انبثاق، تلاشي، صعود، "
                    + "ارتداد، أو كتابة حرفًا حرفًا — بألوان وخلفية "
                    + "وحدود، وتُحرق في الفيديو عند التصدير."));
            return;
        }
        LinearLayout list = UiKit.row(this);
        for (int i = 0; i < project.texts.size(); i++) {
            final int index = i;
            Project.TextItem item = project.texts.get(i);
            String label = item.text.length() > 14
                    ? item.text.substring(0, 14) + "…" : item.text;
            Button b = UiKit.chip(this, label, i == selectedText);
            b.setOnClickListener(v -> {
                selectedText = index;
                Player p = activePlayer();
                if (p != null) p.seekTo(item.startMs + 10);
                refreshPanel();
            });
            list.addView(b);
        }
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(list);
        panelBox.addView(scroll);

        if (selectedText < 0
                || selectedText >= project.texts.size()) {
            selectedText = 0;
        }
        final Project.TextItem item = project.texts.get(selectedText);
        LinearLayout row = UiKit.row(this);
        Button edit = UiKit.button(this, "تعديل النص",
                UiKit.SURFACE2, UiKit.TEXT);
        edit.setOnClickListener(v -> editTextDialog(item));
        row.addView(edit);
        Button del = UiKit.button(this, "حذف النص",
                UiKit.SURFACE2, UiKit.DANGER);
        del.setOnClickListener(v -> {
            pushUndo();
            project.texts.remove(item);
            selectedText = -1;
            scheduleRebuild();
            refreshPanel();
        });
        row.addView(del);
        panelBox.addView(row);

        panelBox.addView(UiKit.sectionTitle(this, "اللون"));
        LinearLayout colors = UiKit.row(this);
        for (int i = 0; i < TEXT_COLORS.length; i++) {
            final int color = TEXT_COLORS[i];
            Button b = UiKit.chip(this, TEXT_COLOR_NAMES[i],
                    item.color == color);
            b.setOnClickListener(v -> {
                item.color = color;
                scheduleRebuild();
                refreshPanel();
            });
            colors.addView(b);
        }
        HorizontalScrollView colorScroll =
                new HorizontalScrollView(this);
        colorScroll.setHorizontalScrollBarEnabled(false);
        colorScroll.addView(colors);
        panelBox.addView(colorScroll);

        panelBox.addView(UiKit.sectionTitle(this, "الحركة"));
        String[][] anims = {
                {"pop", "انبثاق"}, {"fade", "تلاشي"},
                {"slideUp", "صعود"}, {"bounce", "ارتداد"},
                {"typewriter", "كتابة"}, {"none", "بدون"}
        };
        LinearLayout animRow = UiKit.row(this);
        for (String[] anim : anims) {
            final String id = anim[0];
            Button b = UiKit.chip(this, anim[1],
                    id.equals(item.animation));
            b.setOnClickListener(v -> {
                item.animation = id;
                Player p = activePlayer();
                if (p != null) {
                    p.seekTo(item.startMs + 10);
                    p.setPlayWhenReady(true);
                }
                scheduleRebuild();
                refreshPanel();
            });
            animRow.addView(b);
        }
        HorizontalScrollView animScroll =
                new HorizontalScrollView(this);
        animScroll.setHorizontalScrollBarEnabled(false);
        animScroll.addView(animRow);
        panelBox.addView(animScroll);

        panelBox.addView(UiKit.slider(this, "الحجم", 0.02f, 0.12f,
                item.size, "%.3f", (value, fromUser) -> {
                    if (fromUser) {
                        item.size = value;
                        scheduleRebuild();
                    }
                }));
        panelBox.addView(UiKit.slider(this, "الموضع الأفقي", 0.05f,
                0.95f, item.x, "%.2f", (value, fromUser) -> {
                    if (fromUser) {
                        item.x = value;
                        scheduleRebuild();
                    }
                }));
        panelBox.addView(UiKit.slider(this, "الموضع العمودي", 0.05f,
                0.95f, item.y, "%.2f", (value, fromUser) -> {
                    if (fromUser) {
                        item.y = value;
                        scheduleRebuild();
                    }
                }));
        // Keyframe motion: move from x/y to x2/y2 over duration.
        boolean keyframed = item.x2 >= 0 && item.y2 >= 0;
        Button keyframe = UiKit.chip(this,
                keyframed ? "حركة من موضع لموضع: مفعّلة"
                        : "حركة من موضع لموضع",
                keyframed);
        keyframe.setOnClickListener(v -> {
            pushUndo();
            if (item.x2 >= 0) {
                item.x2 = -1;
                item.y2 = -1;
            } else {
                item.x2 = Math.min(0.95f, item.x + 0.25f);
                item.y2 = Math.max(0.05f, item.y - 0.2f);
            }
            scheduleRebuild();
            refreshPanel();
        });
        panelBox.addView(keyframe);
        if (keyframed) {
            panelBox.addView(UiKit.slider(this,
                    "موضع النهاية الأفقي", 0.05f, 0.95f, item.x2,
                    "%.2f", (value, fromUser) -> {
                        if (fromUser) {
                            item.x2 = value;
                            scheduleRebuild();
                        }
                    }));
            panelBox.addView(UiKit.slider(this,
                    "موضع النهاية العمودي", 0.05f, 0.95f, item.y2,
                    "%.2f", (value, fromUser) -> {
                        if (fromUser) {
                            item.y2 = value;
                            scheduleRebuild();
                        }
                    }));
            panelBox.addView(UiKit.hint(this,
                    "النص يتحرك بسلاسة من موضعه الأول إلى موضع "
                    + "النهاية طوال مدة ظهوره."));
        }
        LinearLayout toggles = UiKit.row(this);
        Button bg = UiKit.chip(this, "خلفية", item.bgEnabled);
        bg.setOnClickListener(v -> {
            item.bgEnabled = !item.bgEnabled;
            scheduleRebuild();
            refreshPanel();
        });
        toggles.addView(bg);
        Button outline = UiKit.chip(this, "حدود", item.outline);
        outline.setOnClickListener(v -> {
            item.outline = !item.outline;
            scheduleRebuild();
            refreshPanel();
        });
        toggles.addView(outline);
        Button bold = UiKit.chip(this, "عريض", item.bold);
        bold.setOnClickListener(v -> {
            item.bold = !item.bold;
            scheduleRebuild();
            refreshPanel();
        });
        toggles.addView(bold);
        panelBox.addView(toggles);
        panelBox.addView(timingControls(item.startMs, item.endMs,
                (start, end) -> {
                    item.startMs = start;
                    item.endMs = end;
                    scheduleRebuild();
                }));
    }

    private interface TimingListener {
        void onTiming(long startMs, long endMs);
    }

    private View timingControls(final long startMs, final long endMs,
            final TimingListener listener) {
        LinearLayout box = UiKit.column(this);
        box.addView(UiKit.hint(this, "يظهر من "
                + EditMath.formatTimeTenths(startMs) + " إلى "
                + EditMath.formatTimeTenths(endMs)));
        LinearLayout row = UiKit.row(this);
        Button setStart = UiKit.button(this, "البداية = المؤشر",
                UiKit.SURFACE2, UiKit.TEXT);
        setStart.setOnClickListener(v -> {
            long s = playheadMs();
            listener.onTiming(s, Math.max(endMs, s + 500));
            refreshPanel();
        });
        row.addView(setStart);
        Button setEnd = UiKit.button(this, "النهاية = المؤشر",
                UiKit.SURFACE2, UiKit.TEXT);
        setEnd.setOnClickListener(v -> {
            long e = playheadMs();
            listener.onTiming(Math.min(startMs, e - 500), e);
            refreshPanel();
        });
        row.addView(setEnd);
        Button whole = UiKit.button(this, "طوال الفيديو",
                UiKit.SURFACE2, UiKit.TEXT);
        whole.setOnClickListener(v -> {
            listener.onTiming(0, Math.max(1000, project.totalMs()));
            refreshPanel();
        });
        row.addView(whole);
        box.addView(row);
        return box;
    }

    private void editTextDialog(final Project.TextItem item) {
        final EditText input = new EditText(this);
        input.setText(item.text);
        input.setSelection(input.getText().length());
        new AlertDialog.Builder(this)
                .setTitle("النص")
                .setView(input)
                .setPositiveButton("حفظ", (d, w) -> {
                    pushUndo();
                    item.text = input.getText().toString();
                    scheduleRebuild();
                    refreshPanel();
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void panelSticker() {
        Button add = UiKit.button(this, "إضافة صورة / ملصق",
                UiKit.ACCENT, Color.WHITE);
        add.setOnClickListener(v -> pickSticker());
        panelBox.addView(add);
        if (project.images.isEmpty()) {
            panelBox.addView(UiKit.hint(this,
                    "أضف شعارك أو صورة أو ملصقًا فوق الفيديو مع "
                    + "حركة ظهور وتحكم بالحجم والموضع والشفافية."));
            return;
        }
        LinearLayout list = UiKit.row(this);
        for (int i = 0; i < project.images.size(); i++) {
            final int index = i;
            Button b = UiKit.chip(this,
                    project.images.get(i).name, i == selectedImage);
            b.setOnClickListener(v -> {
                selectedImage = index;
                refreshPanel();
            });
            list.addView(b);
        }
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(list);
        panelBox.addView(scroll);
        if (selectedImage < 0
                || selectedImage >= project.images.size()) {
            selectedImage = 0;
        }
        final Project.ImageItem item =
                project.images.get(selectedImage);
        Button del = UiKit.button(this, "حذف الملصق",
                UiKit.SURFACE2, UiKit.DANGER);
        del.setOnClickListener(v -> {
            pushUndo();
            project.images.remove(item);
            selectedImage = -1;
            scheduleRebuild();
            refreshPanel();
        });
        panelBox.addView(del);
        String[][] anims = {
                {"fade", "تلاشي"}, {"pop", "انبثاق"}, {"none", "بدون"}
        };
        LinearLayout animRow = UiKit.row(this);
        for (String[] anim : anims) {
            final String id = anim[0];
            Button b = UiKit.chip(this, anim[1],
                    id.equals(item.animation));
            b.setOnClickListener(v -> {
                item.animation = id;
                scheduleRebuild();
                refreshPanel();
            });
            animRow.addView(b);
        }
        panelBox.addView(animRow);
        panelBox.addView(UiKit.slider(this, "الحجم", 0.05f, 1f,
                item.scale, "%.2f", (value, fromUser) -> {
                    if (fromUser) {
                        item.scale = value;
                        scheduleRebuild();
                    }
                }));
        panelBox.addView(UiKit.slider(this, "الموضع الأفقي", 0.05f,
                0.95f, item.x, "%.2f", (value, fromUser) -> {
                    if (fromUser) {
                        item.x = value;
                        scheduleRebuild();
                    }
                }));
        panelBox.addView(UiKit.slider(this, "الموضع العمودي", 0.05f,
                0.95f, item.y, "%.2f", (value, fromUser) -> {
                    if (fromUser) {
                        item.y = value;
                        scheduleRebuild();
                    }
                }));
        panelBox.addView(UiKit.slider(this, "الشفافية", 0.1f, 1f,
                item.opacity, "%.2f", (value, fromUser) -> {
                    if (fromUser) {
                        item.opacity = value;
                        scheduleRebuild();
                    }
                }));
        panelBox.addView(UiKit.slider(this, "الدوران", -180f, 180f,
                item.rotation, "%.0f°", (value, fromUser) -> {
                    if (fromUser) {
                        item.rotation = value;
                        scheduleRebuild();
                    }
                }));
        panelBox.addView(timingControls(item.startMs, item.endMs,
                (start, end) -> {
                    item.startMs = start;
                    item.endMs = end;
                    scheduleRebuild();
                }));
    }

    // ------------------------------------------------ AI panel

    private float silenceThresholdDb = -40f;
    private long silenceMinMs = 600;
    private String fillerText = null;

    private void panelAi() {
        panelBox.addView(UiKit.sectionTitle(this,
                "تنظيف ذكي بضغطة واحدة"));
        panelBox.addView(UiKit.hint(this,
                "يحذف الصمت، ثم يولّد الكابشن العربي، ثم يحذف "
                + "الكلمات الزائدة (يعني، اممم…) — كل شيء على "
                + "جهازك، صوتك لا يغادر الهاتف."));
        Button smart = UiKit.button(this, "تنظيف ذكي شامل",
                UiKit.ACCENT, Color.WHITE);
        smart.setTextSize(16);
        smart.setOnClickListener(v -> runSmartClean());
        panelBox.addView(smart);

        // Silence
        panelBox.addView(UiKit.sectionTitle(this,
                "🔇 حذف لحظات الصمت"));
        panelBox.addView(UiKit.slider(this,
                "حساسية الصمت (dB) — الأقل = أهدأ", -60f, -25f,
                silenceThresholdDb, "%.0f",
                (value, fromUser) -> {
                    if (fromUser) silenceThresholdDb = value;
                }));
        LinearLayout minRow = UiKit.row(this);
        long[] mins = {300, 600, 1000, 1500};
        for (long m : mins) {
            final long value = m;
            Button b = UiKit.chip(this, (m / 1000f) + " ث",
                    silenceMinMs == m);
            b.setOnClickListener(v -> {
                silenceMinMs = value;
                refreshPanel();
            });
            minRow.addView(b);
        }
        panelBox.addView(UiKit.hint(this,
                "أقصر صمت يُحذف:"));
        panelBox.addView(minRow);
        Button silence = UiKit.button(this,
                "تحليل وحذف الصمت الآن", UiKit.SURFACE2, UiKit.TEXT);
        silence.setOnClickListener(v -> runSilenceRemoval());
        panelBox.addView(silence);

        // Captions
        panelBox.addView(UiKit.sectionTitle(this,
                "كابشن عربي تلقائي"));
        LyricsModelManager manager = new LyricsModelManager(this);
        boolean smallReady = manager.isPresent(
                LyricsModelInfo.SMALL);
        boolean accurateReady = manager.isPresent(
                LyricsModelInfo.ACCURATE);
        if (!smallReady && !accurateReady) {
            panelBox.addView(UiKit.hint(this,
                    "نموذج التعرف على الكلام يُنزَّل مرة واحدة "
                    + "بضغطتك ويعمل بعدها دون إنترنت: الصغير "
                    + "سريع (~48MB)، والدقيق أفضل للعربي (~96MB)."));
            LinearLayout dl = UiKit.row(this);
            Button dlSmall = UiKit.button(this,
                    "تنزيل الصغير 48MB", UiKit.SURFACE2, UiKit.TEXT);
            dlSmall.setOnClickListener(v -> downloadModel(
                    LyricsModelInfo.SMALL));
            dl.addView(dlSmall);
            Button dlAcc = UiKit.button(this,
                    "تنزيل الدقيق 96MB", UiKit.ACCENT, Color.WHITE);
            dlAcc.setOnClickListener(v -> downloadModel(
                    LyricsModelInfo.ACCURATE));
            dl.addView(dlAcc);
            panelBox.addView(dl);
        } else {
            LinearLayout modelRow = UiKit.row(this);
            if (smallReady) {
                Button b = UiKit.chip(this, "النموذج الصغير",
                        !useAccurateModel);
                b.setOnClickListener(v -> {
                    useAccurateModel = false;
                    refreshPanel();
                });
                modelRow.addView(b);
            }
            if (accurateReady) {
                Button b = UiKit.chip(this, "النموذج الدقيق",
                        useAccurateModel);
                b.setOnClickListener(v -> {
                    useAccurateModel = true;
                    refreshPanel();
                });
                modelRow.addView(b);
            } else {
                Button b = UiKit.button(this,
                        "تنزيل الدقيق 96MB", UiKit.SURFACE2,
                        UiKit.TEXT);
                b.setOnClickListener(v -> downloadModel(
                        LyricsModelInfo.ACCURATE));
                modelRow.addView(b);
            }
            panelBox.addView(modelRow);
            LinearLayout langRow = UiKit.row(this);
            String[][] langs = {
                    {"ar", "العربية"}, {"auto", "اكتشاف تلقائي"},
                    {"en", "English"}
            };
            for (String[] lang : langs) {
                final String id = lang[0];
                Button b = UiKit.chip(this, lang[1],
                        id.equals(captionLanguage));
                b.setOnClickListener(v -> {
                    captionLanguage = id;
                    refreshPanel();
                });
                langRow.addView(b);
            }
            panelBox.addView(langRow);
            Button gen = UiKit.button(this,
                    "توليد الكابشن من الكلام", UiKit.ACCENT,
                    Color.WHITE);
            gen.setOnClickListener(v -> runCaptionGeneration());
            panelBox.addView(gen);
        }

        // Caption style
        panelBox.addView(UiKit.sectionTitle(this, "حركة الكابشن"));
        String[][] styles = {
                {"pop", "انبثاق"}, {"karaoke", "تلوين الكلمات"},
                {"box", "صندوق"}, {"fade", "تلاشي"},
                {"none", "ثابت"}
        };
        LinearLayout styleRow = UiKit.row(this);
        for (String[] style : styles) {
            final String id = style[0];
            Button b = UiKit.chip(this, style[1],
                    id.equals(project.captionStyle));
            b.setOnClickListener(v -> {
                project.captionStyle = id;
                project.captionsBurned = true;
                scheduleRebuild();
                refreshPanel();
            });
            styleRow.addView(b);
        }
        HorizontalScrollView styleScroll =
                new HorizontalScrollView(this);
        styleScroll.setHorizontalScrollBarEnabled(false);
        styleScroll.addView(styleRow);
        panelBox.addView(styleScroll);

        LinearLayout capToggles = UiKit.row(this);
        Button burn = UiKit.chip(this, "حرق الكابشن في الفيديو",
                project.captionsBurned);
        burn.setOnClickListener(v -> {
            project.captionsBurned = !project.captionsBurned;
            scheduleRebuild();
            refreshPanel();
        });
        capToggles.addView(burn);
        Button importSrt = UiKit.button(this, "استيراد SRT",
                UiKit.SURFACE2, UiKit.TEXT);
        importSrt.setOnClickListener(v -> pickSrt());
        capToggles.addView(importSrt);
        if (!project.captions.isEmpty()) {
            Button exportSrt = UiKit.button(this, "تصدير SRT",
                    UiKit.SURFACE2, UiKit.TEXT);
            exportSrt.setOnClickListener(v -> exportSrt());
            capToggles.addView(exportSrt);
        }
        panelBox.addView(capToggles);
        panelBox.addView(UiKit.slider(this, "حجم الكابشن", 0.025f,
                0.08f, project.captionSize, "%.3f",
                (value, fromUser) -> {
                    if (fromUser) {
                        project.captionSize = value;
                        scheduleRebuild();
                    }
                }));
        panelBox.addView(UiKit.slider(this, "موضع الكابشن", 0.15f,
                0.95f, project.captionY, "%.2f",
                (value, fromUser) -> {
                    if (fromUser) {
                        project.captionY = value;
                        scheduleRebuild();
                    }
                }));
        LinearLayout capColors = UiKit.row(this);
        for (int i = 0; i < TEXT_COLORS.length; i++) {
            final int color = TEXT_COLORS[i];
            Button b = UiKit.chip(this, TEXT_COLOR_NAMES[i],
                    project.captionColor == color);
            b.setOnClickListener(v -> {
                project.captionColor = color;
                scheduleRebuild();
                refreshPanel();
            });
            capColors.addView(b);
        }
        HorizontalScrollView capColorScroll =
                new HorizontalScrollView(this);
        capColorScroll.setHorizontalScrollBarEnabled(false);
        capColorScroll.addView(capColors);
        panelBox.addView(capColorScroll);

        if (!project.captions.isEmpty()) {
            panelBox.addView(UiKit.sectionTitle(this,
                    "سطور الكابشن (" + project.captions.size()
                            + ") — اضغط سطرًا لتعديله"));
            int shown = Math.min(project.captions.size(), 60);
            for (int i = 0; i < shown; i++) {
                final Project.Caption cap = project.captions.get(i);
                Button b = UiKit.button(this,
                        EditMath.formatTime(cap.startMs) + "  "
                                + cap.text,
                        UiKit.SURFACE2, UiKit.TEXT);
                b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                b.setOnClickListener(v -> editCaptionDialog(cap));
                panelBox.addView(b, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            if (project.captions.size() > shown) {
                panelBox.addView(UiKit.hint(this, "و"
                        + (project.captions.size() - shown)
                        + " سطرًا آخر…"));
            }
        }

        // Fillers
        panelBox.addView(UiKit.sectionTitle(this,
                "🧹 حذف الكلمات الزائدة"));
        panelBox.addView(UiKit.hint(this,
                "يعتمد على الكابشن: ولّده أولًا، ثم احذف كلمات مثل "
                + "«يعني» و«اممم» من الفيديو نفسه مع إعادة ضبط "
                + "توقيت الكابشن."));
        if (fillerText == null) {
            StringBuilder sb = new StringBuilder();
            for (String f : EditMath.DEFAULT_FILLERS) {
                if (sb.length() > 0) sb.append("، ");
                sb.append(f);
            }
            fillerText = sb.toString();
        }
        final EditText fillerInput = new EditText(this);
        fillerInput.setText(fillerText);
        fillerInput.setTextColor(UiKit.TEXT);
        fillerInput.setHintTextColor(UiKit.MUTED);
        fillerInput.setBackground(UiKit.rounded(UiKit.SURFACE2, 12,
                this));
        fillerInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        panelBox.addView(fillerInput);
        Button filler = UiKit.button(this,
                "حذف الكلمات الزائدة الآن", UiKit.SURFACE2,
                UiKit.TEXT);
        filler.setOnClickListener(v -> {
            fillerText = fillerInput.getText().toString();
            runFillerRemoval();
        });
        panelBox.addView(filler);
    }

    private void editCaptionDialog(final Project.Caption cap) {
        final EditText input = new EditText(this);
        input.setText(cap.text);
        input.setSelection(input.getText().length());
        new AlertDialog.Builder(this)
                .setTitle("كابشن " + EditMath.formatTime(cap.startMs)
                        + " — " + EditMath.formatTime(cap.endMs))
                .setView(input)
                .setPositiveButton("حفظ", (d, w) -> {
                    pushUndo();
                    cap.text = input.getText().toString().trim();
                    scheduleRebuild();
                    refreshPanel();
                })
                .setNeutralButton("حذف السطر", (d, w) -> {
                    pushUndo();
                    project.captions.remove(cap);
                    scheduleRebuild();
                    refreshPanel();
                })
                .setNegativeButton("إلغاء", null)
                .show();
        Player p = activePlayer();
        if (p != null) p.seekTo(cap.startMs + 10);
    }

    private String[] fillerWords() {
        if (fillerText == null) return EditMath.DEFAULT_FILLERS;
        List<String> out = new ArrayList<>();
        for (String part : fillerText.split("[،,\\n]")) {
            String t = part.trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out.toArray(new String[0]);
    }

    // ------------------------------------------------ AI runs

    private void showProgress(String title) {
        LinearLayout box = UiKit.column(this);
        box.setPadding(dp(20), dp(16), dp(20), dp(8));
        progressLabel = UiKit.text(this, "جارٍ البدء…", 14,
                UiKit.TEXT, false);
        box.addView(progressLabel);
        progressBar = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(1000);
        box.addView(progressBar);
        aiCancelled = false;
        progressDialog = new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(box)
                .setCancelable(false)
                .setNegativeButton("إلغاء", (d, w) -> {
                    aiCancelled = true;
                    if (exporter != null) {
                        exporter.cancel();
                        exporter = null;
                    }
                    WorkService.stop(this);
                })
                .show();
        WorkService.start(this, title);
    }

    private void updateProgress(float fraction, String detail) {
        ui.post(() -> {
            if (progressBar != null) {
                progressBar.setProgress(
                        Math.round(fraction * 1000));
            }
            if (progressLabel != null && detail != null) {
                progressLabel.setText(detail);
            }
        });
        WorkService.update(this, "مونتاجي يعمل…",
                Math.round(fraction * 100));
    }

    private void hideProgress() {
        ui.post(() -> {
            if (progressDialog != null) {
                progressDialog.dismiss();
                progressDialog = null;
            }
        });
        WorkService.stop(this);
    }

    private AiTools.Progress aiProgress() {
        return new AiTools.Progress() {
            @Override
            public void onProgress(float fraction, String detail) {
                updateProgress(fraction, detail);
            }
            @Override public boolean isCancelled() {
                return aiCancelled;
            }
        };
    }

    private void runSilenceRemoval() {
        if (project.clips.isEmpty()) {
            toast("أضف مقطعًا أولًا");
            return;
        }
        showProgress("حذف لحظات الصمت");
        new Thread(() -> {
            try {
                List<EditMath.Range> cuts = AiTools.findSilence(
                        this, project, silenceThresholdDb,
                        silenceMinMs, 120, aiProgress());
                ui.post(() -> {
                    hideProgress();
                    if (cuts.isEmpty()) {
                        toast("لم أجد صمتًا يستحق الحذف بهذه "
                                + "الحساسية");
                        return;
                    }
                    long total = EditMath.totalLength(cuts);
                    confirm("حذف الصمت؟",
                            "وجدت " + cuts.size() + " لحظة صمت، "
                                    + "مجموعها "
                                    + EditMath.formatTimeTenths(total)
                                    + ". سيُقصّ الفيديو وتُضبط "
                                    + "النصوص والكابشن. يمكنك "
                                    + "التراجع بعدها.",
                            () -> {
                                pushUndo();
                                long cut = AiTools.applyCutsFull(
                                        project, cuts);
                                selectedClip = 0;
                                scheduleRebuild();
                                refreshPanel();
                                toast("حُذف "
                                        + EditMath
                                                .formatTimeTenths(cut)
                                        + " من الصمت ✂");
                            });
                });
            } catch (Exception e) {
                ui.post(() -> {
                    hideProgress();
                    if (!aiCancelled) {
                        toast("تعذّر تحليل الصمت: " + e.getMessage());
                    }
                });
            }
        }).start();
    }

    private void downloadModel(LyricsModelInfo.Variant variant) {
        showProgress("تنزيل نموذج الكابشن");
        new Thread(() -> {
            LyricsModelManager manager =
                    new LyricsModelManager(this);
            manager.download(variant,
                    new LyricsModelManager.Listener() {
                        @Override
                        public void onProgress(long downloaded,
                                long total) {
                            updateProgress(total > 0
                                            ? downloaded
                                                    / (float) total
                                            : 0,
                                    "نُزّل " + (downloaded / 1048576)
                                            + " من "
                                            + (total / 1048576)
                                            + " ميغابايت");
                            if (aiCancelled) manager.cancel();
                        }
                        @Override public void onDone() {
                            ui.post(() -> {
                                hideProgress();
                                useAccurateModel = variant
                                        == LyricsModelInfo.ACCURATE;
                                toast("النموذج جاهز، الكابشن يعمل "
                                        + "الآن دون إنترنت");
                                refreshPanel();
                            });
                        }
                        @Override public void onError(String message) {
                            ui.post(() -> {
                                hideProgress();
                                toast(message);
                            });
                        }
                        @Override public void onCancelled() {
                            ui.post(() -> {
                                hideProgress();
                                toast("أُلغي التنزيل، والجزء المنزّل "
                                        + "محفوظ للاستكمال");
                            });
                        }
                    });
        }).start();
    }

    private void runCaptionGeneration() {
        if (project.clips.isEmpty()) {
            toast("أضف مقطعًا أولًا");
            return;
        }
        LyricsModelManager manager = new LyricsModelManager(this);
        LyricsModelInfo.Variant variant = useAccurateModel
                && manager.isPresent(LyricsModelInfo.ACCURATE)
                ? LyricsModelInfo.ACCURATE
                : LyricsModelInfo.SMALL;
        if (!manager.isPresent(variant)) {
            toast("نزّل نموذج الكابشن أولًا");
            return;
        }
        showProgress("توليد الكابشن العربي");
        new Thread(() -> {
            try {
                List<Project.Caption> captions = AiTools.transcribe(
                        this, project, variant, captionLanguage,
                        aiProgress());
                ui.post(() -> {
                    hideProgress();
                    if (captions.isEmpty()) {
                        toast("لم أسمع كلامًا واضحًا في المقاطع");
                        return;
                    }
                    pushUndo();
                    project.captions.clear();
                    project.captions.addAll(captions);
                    project.captionsBurned = true;
                    scheduleRebuild();
                    refreshPanel();
                    Player p = activePlayer();
                    if (p != null) {
                        p.seekTo(0);
                        p.setPlayWhenReady(true);
                    }
                    toast("جاهز: " + captions.size()
                            + " سطر كابشن متحرك");
                });
            } catch (Exception e) {
                ui.post(() -> {
                    hideProgress();
                    if (!aiCancelled) {
                        toast("تعذّر توليد الكابشن: "
                                + e.getMessage());
                    }
                });
            }
        }).start();
    }

    private void runFillerRemoval() {
        if (project.captions.isEmpty()) {
            toast("ولّد الكابشن أولًا — حذف الكلمات يعتمد عليه");
            return;
        }
        List<EditMath.Range> cuts = EditMath.fillerRanges(
                project.captions, fillerWords(), 40);
        if (cuts.isEmpty()) {
            toast("لم أجد كلمات زائدة من قائمتك في الكابشن");
            return;
        }
        long total = EditMath.totalLength(cuts);
        confirm("حذف الكلمات الزائدة؟",
                "وجدت " + cuts.size() + " موضعًا، مجموعها "
                        + EditMath.formatTimeTenths(total)
                        + ". ستُقصّ من الفيديو ويُنظَّف نص الكابشن "
                        + "ويُضبط توقيته. يمكنك التراجع بعدها.",
                () -> {
                    pushUndo();
                    String[] fillers = fillerWords();
                    for (Project.Caption cap : project.captions) {
                        cap.text = EditMath.stripFillers(cap.text,
                                fillers);
                    }
                    long cut = AiTools.applyCutsFull(project, cuts);
                    selectedClip = 0;
                    scheduleRebuild();
                    refreshPanel();
                    toast("حُذفت الكلمات الزائدة ("
                            + EditMath.formatTimeTenths(cut) + ") 🧹");
                });
    }

    private void runSmartClean() {
        if (project.clips.isEmpty()) {
            toast("أضف مقطعًا أولًا");
            return;
        }
        LyricsModelManager manager = new LyricsModelManager(this);
        boolean modelReady = manager.isPresent(
                LyricsModelInfo.ACCURATE)
                || manager.isPresent(LyricsModelInfo.SMALL);
        if (!modelReady) {
            toast("نزّل نموذج الكابشن أولًا من قسم الكابشن "
                    + "بالأسفل، ثم جرّب التنظيف الشامل");
            return;
        }
        confirm("تنظيف ذكي شامل؟",
                "سأحذف الصمت، ثم أولّد الكابشن العربي، ثم أحذف "
                        + "الكلمات الزائدة — بترتيب واحد. يمكنك "
                        + "التراجع خطوة بخطوة بعدها.",
                () -> {
                    showProgress("التنظيف الذكي الشامل");
                    new Thread(() -> {
                        try {
                            // 1) Silence
                            List<EditMath.Range> silence =
                                    AiTools.findSilence(this,
                                            project,
                                            silenceThresholdDb,
                                            silenceMinMs, 120,
                                            aiProgress());
                            final long[] cutMs = {0};
                            if (!silence.isEmpty()) {
                                ui.post(() -> pushUndo());
                                Thread.sleep(60);
                                cutMs[0] += AiTools.applyCutsFull(
                                        project, silence);
                            }
                            // 2) Captions
                            LyricsModelInfo.Variant variant =
                                    manager.isPresent(
                                            LyricsModelInfo.ACCURATE)
                                            ? LyricsModelInfo.ACCURATE
                                            : LyricsModelInfo.SMALL;
                            List<Project.Caption> captions =
                                    AiTools.transcribe(this, project,
                                            variant, captionLanguage,
                                            aiProgress());
                            project.captions.clear();
                            project.captions.addAll(captions);
                            project.captionsBurned = true;
                            // 3) Fillers
                            List<EditMath.Range> fillers =
                                    EditMath.fillerRanges(captions,
                                            fillerWords(), 40);
                            if (!fillers.isEmpty()) {
                                String[] words = fillerWords();
                                for (Project.Caption cap
                                        : project.captions) {
                                    cap.text = EditMath.stripFillers(
                                            cap.text, words);
                                }
                                cutMs[0] += AiTools.applyCutsFull(
                                        project, fillers);
                            }
                            ui.post(() -> {
                                hideProgress();
                                selectedClip = 0;
                                scheduleRebuild();
                                refreshPanel();
                                toast("اكتمل التنظيف الذكي حُذف "
                                        + EditMath.formatTimeTenths(
                                                cutMs[0])
                                        + " وأُضيف "
                                        + project.captions.size()
                                        + " سطر كابشن");
                            });
                        } catch (Exception e) {
                            ui.post(() -> {
                                hideProgress();
                                if (!aiCancelled) {
                                    toast("توقف التنظيف الذكي: "
                                            + e.getMessage());
                                }
                            });
                        }
                    }).start();
                });
    }

    private void importSrt(Uri uri) {
        try {
            InputStream in = getContentResolver()
                    .openInputStream(uri);
            StringBuilder sb = new StringBuilder();
            byte[] buf = new byte[8192];
            int read;
            while (in != null && (read = in.read(buf)) > 0) {
                sb.append(new String(buf, 0, read,
                        StandardCharsets.UTF_8));
            }
            if (in != null) in.close();
            List<Project.Caption> captions =
                    EditMath.parseSrt(sb.toString());
            if (captions.isEmpty()) {
                toast("لم أجد سطور كابشن في الملف");
                return;
            }
            pushUndo();
            project.captions.clear();
            project.captions.addAll(captions);
            project.captionsBurned = true;
            scheduleRebuild();
            refreshPanel();
            toast("استُورد " + captions.size() + " سطر كابشن");
        } catch (Exception e) {
            toast("تعذّر استيراد الملف");
        }
    }

    private void exportSrt() {
        try {
            File dir = new File(getCacheDir(), "exports");
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            File out = new File(dir, project.name + ".srt");
            FileOutputStream fos = new FileOutputStream(out);
            fos.write(EditMath.toSrt(project.captions)
                    .getBytes(StandardCharsets.UTF_8));
            fos.close();
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("application/x-subrip");
            share.putExtra(Intent.EXTRA_STREAM,
                    ShareProvider.uriFor(this, out));
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(share,
                    "مشاركة ملف الكابشن SRT"));
        } catch (Exception e) {
            toast("تعذّر تصدير SRT");
        }
    }

    // ------------------------------------------------ more panels

    // ------------------------------------------------ layers & VFX

    private void panelLayers() {
        panelBox.addView(UiKit.sectionTitle(this,
                "الطبقات (الأعلى يغطي الأدنى)"));
        if (project.texts.isEmpty() && project.images.isEmpty()
                && project.captions.isEmpty()) {
            panelBox.addView(UiKit.hint(this,
                    "لا طبقات بعد. أضف نصًا أو ملصقًا أو ولّد "
                    + "كابشنًا وستظهر هنا للترتيب والإخفاء."));
            return;
        }
        for (int i = project.texts.size() - 1; i >= 0; i--) {
            final int index = i;
            final Project.TextItem item = project.texts.get(i);
            panelBox.addView(layerRow("T  " + item.text,
                    item.hidden,
                    () -> {
                        selectedText = index;
                        panel = "text"; sheetOpen = true;
                        buildToolbar();
                        refreshPanel();
                    },
                    () -> {
                        item.hidden = !item.hidden;
                        scheduleRebuild();
                        refreshPanel();
                    },
                    index < project.texts.size() - 1 ? () -> {
                        pushUndo();
                        project.texts.remove(index);
                        project.texts.add(index + 1, item);
                        scheduleRebuild();
                        refreshPanel();
                    } : null,
                    index > 0 ? () -> {
                        pushUndo();
                        project.texts.remove(index);
                        project.texts.add(index - 1, item);
                        scheduleRebuild();
                        refreshPanel();
                    } : null));
        }
        for (int i = project.images.size() - 1; i >= 0; i--) {
            final int index = i;
            final Project.ImageItem item = project.images.get(i);
            panelBox.addView(layerRow("ملصق  " + item.name,
                    item.hidden,
                    () -> {
                        selectedImage = index;
                        panel = "sticker"; sheetOpen = true;
                        buildToolbar();
                        refreshPanel();
                    },
                    () -> {
                        item.hidden = !item.hidden;
                        scheduleRebuild();
                        refreshPanel();
                    },
                    index < project.images.size() - 1 ? () -> {
                        pushUndo();
                        project.images.remove(index);
                        project.images.add(index + 1, item);
                        scheduleRebuild();
                        refreshPanel();
                    } : null,
                    index > 0 ? () -> {
                        pushUndo();
                        project.images.remove(index);
                        project.images.add(index - 1, item);
                        scheduleRebuild();
                        refreshPanel();
                    } : null));
        }
        if (!project.captions.isEmpty()) {
            panelBox.addView(layerRow(
                    "كابشن  " + project.captions.size() + " سطر",
                    !project.captionsBurned,
                    () -> {
                        panel = "ai"; sheetOpen = true;
                        buildToolbar();
                        refreshPanel();
                    },
                    () -> {
                        project.captionsBurned =
                                !project.captionsBurned;
                        scheduleRebuild();
                        refreshPanel();
                    }, null, null));
        }
        panelBox.addView(UiKit.hint(this,
                "العين تخفي الطبقة دون حذفها، والأسهم تغيّر "
                + "ترتيب التكديس."));
    }

    private View layerRow(String label, boolean hidden,
            Runnable onTap, Runnable onEye, Runnable onUp,
            Runnable onDown) {
        LinearLayout row = UiKit.row(this);
        row.setBackground(UiKit.rounded(UiKit.SURFACE, 12, this));
        row.setPadding(dp(12), dp(6), dp(8), dp(6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(3), 0, dp(3));
        row.setLayoutParams(lp);
        TextView name = UiKit.text(this, label, 14,
                hidden ? UiKit.MUTED : UiKit.TEXT, false);
        name.setOnClickListener(v -> onTap.run());
        row.addView(name, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (onUp != null) {
            TextView up = UiKit.text(this, "▲", 15,
                    UiKit.MUTED, true);
            up.setPadding(dp(8), dp(6), dp(8), dp(6));
            up.setOnClickListener(v -> onUp.run());
            row.addView(up);
        }
        if (onDown != null) {
            TextView down = UiKit.text(this, "▼", 15,
                    UiKit.MUTED, true);
            down.setPadding(dp(8), dp(6), dp(8), dp(6));
            down.setOnClickListener(v -> onDown.run());
            row.addView(down);
        }
        row.addView(iconButton(hidden ? Icons.EYE_OFF : Icons.EYE,
                hidden ? UiKit.MUTED : UiKit.CYAN,
                v -> onEye.run()));
        return row;
    }

    private void panelVfx() {
        final Project.Clip clip = currentClip();
        if (clip == null) {
            panelBox.addView(UiKit.hint(this, "أضف مقطعًا أولًا."));
            return;
        }
        panelBox.addView(UiKit.sectionTitle(this,
                "مؤثرات المقطع " + (selectedClip + 1)));
        java.util.List<View> vfxTiles = new ArrayList<>();
        for (int i = 0; i < TimeEffects.VFX_IDS.length; i++) {
            final String id = TimeEffects.VFX_IDS[i];
            vfxTiles.add(tile(TimeEffects.VFX_NAMES[i],
                    id.equals(clip.vfx), null, Icons.SPARKLE,
                    v -> {
                        pushUndo();
                        clip.vfx = id;
                        scheduleRebuild();
                        refreshPanel();
                        Player p = activePlayer();
                        if (p != null) {
                            p.seekTo(project.clipStartMs(
                                    selectedClip) + 10);
                            p.setPlayWhenReady(true);
                        }
                    }));
        }
        panelBox.addView(tileRow(vfxTiles.toArray(new View[0])));
        Button applyAll = UiKit.button(this,
                "تطبيق المؤثر على كل المقاطع", UiKit.SURFACE2,
                UiKit.TEXT);
        applyAll.setOnClickListener(v -> {
            pushUndo();
            for (Project.Clip c : project.clips) {
                c.vfx = clip.vfx;
            }
            scheduleRebuild();
            toast("طُبّق على كل المقاطع");
        });
        panelBox.addView(applyAll);
        panelBox.addView(UiKit.sectionTitle(this, "تحسين الجودة"));
        Button enhance = UiKit.chip(this,
                clip.enhance ? "تحسين HD: مفعّل ✓"
                        : "تحسين HD: حدة ووضوح",
                clip.enhance);
        enhance.setOnClickListener(v -> {
            pushUndo();
            clip.enhance = !clip.enhance;
            scheduleRebuild();
            refreshPanel();
        });
        panelBox.addView(enhance);
        panelBox.addView(UiKit.hint(this,
                "المؤثرات تظهر في المعاينة والتصدير معًا. "
                + "تحسين HD يزيد الحدة فعليًا، لكنه لا يخترع "
                + "تفاصيل غير موجودة في المصدر."));
    }

    // ------------------------------------------------ tiles

    /**
     * Tool tile: 58dp preview square + label under it, accent
     * ring when selected — the way pro editors present filters,
     * transitions and effects.
     */
    private View tile(String label, boolean selected,
            int[] gradientColors, int icon,
            View.OnClickListener listener) {
        LinearLayout item = UiKit.column(this);
        item.setGravity(Gravity.CENTER);
        item.setPadding(dp(4), dp(4), dp(4), dp(2));
        FrameLayout box = new FrameLayout(this);
        box.setBackground(gradientColors != null
                ? UiKit.gradient(gradientColors, 12, this)
                : UiKit.rounded(UiKit.SURFACE2, 12, this));
        if (selected) {
            android.graphics.drawable.GradientDrawable ring =
                    new android.graphics.drawable
                            .GradientDrawable();
            ring.setColor(0x00000000);
            ring.setCornerRadius(dp(12));
            ring.setStroke(dp(2), UiKit.ACCENT);
            FrameLayout ringView = new FrameLayout(this);
            ringView.setBackground(ring);
            box.addView(ringView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
        }
        if (icon > 0) {
            Icons.IconView iconView = new Icons.IconView(this,
                    icon, selected ? UiKit.ACCENT : UiKit.TEXT);
            FrameLayout.LayoutParams iconLp =
                    new FrameLayout.LayoutParams(dp(26), dp(26));
            iconLp.gravity = Gravity.CENTER;
            box.addView(iconView, iconLp);
        }
        item.addView(box, new LinearLayout.LayoutParams(dp(58),
                dp(58)));
        TextView name = UiKit.text(this, label, 11,
                selected ? UiKit.ACCENT : UiKit.MUTED, selected);
        name.setGravity(Gravity.CENTER);
        name.setPadding(0, dp(4), 0, 0);
        item.addView(name);
        item.setOnClickListener(listener);
        return item;
    }

    private View tileRow(View... tiles) {
        LinearLayout row = UiKit.row(this);
        for (View tile : tiles) row.addView(tile);
        HorizontalScrollView scroll = new HorizontalScrollView(
                this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(row);
        return scroll;
    }

    private void panelEffects() {
        final Project.Clip clip = currentClip();
        if (clip == null) {
            panelBox.addView(UiKit.hint(this, "أضف مقطعًا أولًا."));
            return;
        }
        panelBox.addView(UiKit.sectionTitle(this,
                "فلاتر المقطع " + (selectedClip + 1)));
        Button all = UiKit.chip(this, "تطبيق الفلتر على كل المقاطع",
                applyFilterToAll);
        all.setOnClickListener(v -> {
            applyFilterToAll = !applyFilterToAll;
            refreshPanel();
        });
        panelBox.addView(all);
        int[][] swatches = {
                {0xFF3A3A4A, 0xFF55556E}, {0xFFF59E0B, 0xFFEF4444},
                {0xFFF97316, 0xFFFACC15}, {0xFF38BDF8, 0xFF2563EB},
                {0xFF111111, 0xFFEEEEEE}, {0xFF92400E, 0xFFD6A35C},
                {0xFF22D3EE, 0xFFA855F7}, {0xFF78716C, 0xFFD6D3D1},
                {0xFF1F2937, 0xFFF9FAFB}, {0xFFFBCFE8, 0xFF93C5FD},
                {0xFF0F172A, 0xFF334155}, {0xFF7C2D12, 0xFFFDBA74},
        };
        java.util.List<View> filterTiles = new ArrayList<>();
        for (int i = 0; i < TimeEffects.FILTER_IDS.length; i++) {
            final String id = TimeEffects.FILTER_IDS[i];
            filterTiles.add(tile(TimeEffects.FILTER_NAMES[i],
                    id.equals(clip.filter),
                    swatches[Math.min(i, swatches.length - 1)], 0,
                    v -> {
                        pushUndo();
                        if (applyFilterToAll) {
                            for (Project.Clip c : project.clips) {
                                c.filter = id;
                            }
                        } else {
                            clip.filter = id;
                        }
                        scheduleRebuild();
                        refreshPanel();
                    }));
        }
        panelBox.addView(tileRow(filterTiles.toArray(
                new View[0])));
        panelBox.addView(UiKit.sectionTitle(this, "ضبط يدوي"));
        panelBox.addView(UiKit.slider(this, "السطوع", -0.5f, 0.5f,
                clip.brightness, "%.2f", (value, fromUser) -> {
                    if (fromUser) {
                        clip.brightness = value;
                        scheduleRebuild();
                    }
                }));
        panelBox.addView(UiKit.slider(this, "التباين", -0.5f, 0.5f,
                clip.contrast, "%.2f", (value, fromUser) -> {
                    if (fromUser) {
                        clip.contrast = value;
                        scheduleRebuild();
                    }
                }));
        panelBox.addView(UiKit.slider(this, "تشبع الألوان", -1f, 1f,
                clip.saturation, "%.2f", (value, fromUser) -> {
                    if (fromUser) {
                        clip.saturation = value;
                        scheduleRebuild();
                    }
                }));
        Button reset = UiKit.button(this, "تصفير الضبط اليدوي",
                UiKit.SURFACE2, UiKit.TEXT);
        reset.setOnClickListener(v -> {
            clip.brightness = 0;
            clip.contrast = 0;
            clip.saturation = 0;
            scheduleRebuild();
            refreshPanel();
        });
        panelBox.addView(reset);
    }

    private void panelTransition() {
        final Project.Clip clip = currentClip();
        if (clip == null) {
            panelBox.addView(UiKit.hint(this, "أضف مقطعًا أولًا."));
            return;
        }
        if (selectedClip >= project.clips.size() - 1) {
            panelBox.addView(UiKit.hint(this,
                    "الانتقال يكون بين مقطعين. حدّد مقطعًا ليس "
                    + "الأخير، أو أضف مقطعًا بعده."));
        } else {
            panelBox.addView(UiKit.sectionTitle(this,
                    "الانتقال من المقطع " + (selectedClip + 1)
                            + " إلى " + (selectedClip + 2)));
        }
        java.util.List<View> transitionTiles = new ArrayList<>();
        for (int i = 0; i < TimeEffects.TRANSITION_IDS.length;
                i++) {
            final String id = TimeEffects.TRANSITION_IDS[i];
            transitionTiles.add(tile(
                    TimeEffects.TRANSITION_NAMES[i],
                    id.equals(clip.transition), null,
                    Icons.TRANSITION, v -> {
                        pushUndo();
                        clip.transition = id;
                        Player p = activePlayer();
                        if (p != null) {
                            long cut = project.clipStartMs(
                                    selectedClip)
                                    + clip.timelineMs();
                            p.seekTo(Math.max(0, cut
                                    - clip.transitionMs - 400));
                            p.setPlayWhenReady(true);
                        }
                        scheduleRebuild();
                        refreshPanel();
                    }));
        }
        panelBox.addView(tileRow(transitionTiles.toArray(
                new View[0])));
        panelBox.addView(UiKit.slider(this, "مدة الانتقال (ثانية)",
                0.2f, 2f, clip.transitionMs / 1000f, "%.1f",
                (value, fromUser) -> {
                    if (fromUser) {
                        clip.transitionMs = Math.round(value * 1000);
                        scheduleRebuild();
                    }
                }));
        Button all = UiKit.button(this,
                "تطبيق هذا الانتقال على كل الوصلات",
                UiKit.SURFACE2, UiKit.TEXT);
        all.setOnClickListener(v -> {
            pushUndo();
            for (Project.Clip c : project.clips) {
                c.transition = clip.transition;
                c.transitionMs = clip.transitionMs;
            }
            scheduleRebuild();
            toast("طُبّق الانتقال على كل الوصلات");
        });
        panelBox.addView(all);
        panelBox.addView(UiKit.hint(this,
                "الانتقالات تظهر في المعاينة مباشرة: تلاشي أسود "
                + "أو أبيض، زوم، انزلاق، وميض، أو ضبابي."));
    }

    private void panelAudio() {
        panelBox.addView(UiKit.sectionTitle(this, "الموسيقى"));
        if (project.music == null) {
            Button add = UiKit.button(this, "إضافة موسيقى",
                    UiKit.ACCENT, Color.WHITE);
            add.setOnClickListener(v -> pickAudio());
            panelBox.addView(add);
        } else {
            final Project.AudioTrack music = project.music;
            panelBox.addView(UiKit.text(this, music.name, 14,
                    UiKit.TEXT, true));
            panelBox.addView(UiKit.slider(this, "مستوى الموسيقى",
                    0f, 1f, music.volume, "%.2f",
                    (value, fromUser) -> {
                        if (fromUser) {
                            music.volume = value;
                            scheduleRebuild();
                        }
                    }));
            panelBox.addView(UiKit.slider(this,
                    "دخول تدريجي (ثانية)", 0f, 5f,
                    music.fadeInMs / 1000f, "%.1f",
                    (value, fromUser) -> {
                        if (fromUser) {
                            music.fadeInMs = Math.round(
                                    value * 1000);
                            scheduleRebuild();
                        }
                    }));
            panelBox.addView(UiKit.slider(this,
                    "خروج تدريجي (ثانية)", 0f, 5f,
                    music.fadeOutMs / 1000f, "%.1f",
                    (value, fromUser) -> {
                        if (fromUser) {
                            music.fadeOutMs = Math.round(
                                    value * 1000);
                            scheduleRebuild();
                        }
                    }));
            LinearLayout row = UiKit.row(this);
            Button loop = UiKit.chip(this, "تكرار حتى النهاية",
                    music.loop);
            loop.setOnClickListener(v -> {
                music.loop = !music.loop;
                scheduleRebuild();
                refreshPanel();
            });
            row.addView(loop);
            Button change = UiKit.button(this, "تغيير",
                    UiKit.SURFACE2, UiKit.TEXT);
            change.setOnClickListener(v -> pickAudio());
            row.addView(change);
            Button remove = UiKit.button(this, "إزالة",
                    UiKit.SURFACE2, UiKit.DANGER);
            remove.setOnClickListener(v -> {
                pushUndo();
                project.music = null;
                scheduleRebuild();
                refreshPanel();
            });
            row.addView(remove);
            panelBox.addView(row);
        }

        panelBox.addView(UiKit.sectionTitle(this,
                "التعليق الصوتي"));
        if (project.voiceover == null) {
            Button record = UiKit.button(this,
                    recording ? "⏹ إيقاف التسجيل"
                            : "تسجيل تعليق صوتي",
                    recording ? UiKit.DANGER : UiKit.ACCENT,
                    Color.WHITE);
            record.setOnClickListener(v -> toggleRecording());
            panelBox.addView(record);
            panelBox.addView(UiKit.hint(this,
                    "يُسجَّل التعليق ويُضاف عند موضع المؤشر الحالي "
                    + "في الخط الزمني."));
        } else {
            final Project.AudioTrack vo = project.voiceover;
            panelBox.addView(UiKit.text(this,
                    "تعليق صوتي عند "
                            + EditMath.formatTime(vo.startAtMs)
                            + " • مدته "
                            + EditMath.formatTime(vo.durationMs),
                    14, UiKit.TEXT, false));
            panelBox.addView(UiKit.slider(this, "مستوى التعليق",
                    0f, 1f, vo.volume, "%.2f",
                    (value, fromUser) -> {
                        if (fromUser) {
                            vo.volume = value;
                            scheduleRebuild();
                        }
                    }));
            Button remove = UiKit.button(this, "إزالة التعليق",
                    UiKit.SURFACE2, UiKit.DANGER);
            remove.setOnClickListener(v -> {
                pushUndo();
                project.voiceover = null;
                scheduleRebuild();
                refreshPanel();
            });
            panelBox.addView(remove);
        }

        panelBox.addView(UiKit.sectionTitle(this,
                "🔊 صوت المقاطع الأصلي"));
        panelBox.addView(UiKit.slider(this, "المستوى العام", 0f, 1f,
                project.muteOriginal ? 0f : project.originalVolume,
                "%.2f", (value, fromUser) -> {
                    if (fromUser) {
                        project.originalVolume = value;
                        project.muteOriginal = value <= 0.01f;
                        scheduleRebuild();
                    }
                }));
        Button mute = UiKit.chip(this, "كتم الصوت الأصلي كله",
                project.muteOriginal);
        mute.setOnClickListener(v -> {
            project.muteOriginal = !project.muteOriginal;
            scheduleRebuild();
            refreshPanel();
        });
        panelBox.addView(mute);
    }

    private void toggleRecording() {
        if (recording) {
            stopRecording();
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{
                    Manifest.permission.RECORD_AUDIO}, REQ_RECORD);
            return;
        }
        try {
            File dir = new File(getFilesDir(), "voiceover");
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            recordingFile = new File(dir,
                    "vo-" + System.currentTimeMillis() + ".m4a");
            recorder = new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(
                    MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioSamplingRate(44100);
            recorder.setAudioEncodingBitRate(128000);
            recorder.setOutputFile(recordingFile.getAbsolutePath());
            recorder.prepare();
            recorder.start();
            recording = true;
            toast("جارٍ التسجيل… اضغط إيقاف عند الانتهاء");
            refreshPanel();
        } catch (Exception e) {
            toast("تعذّر بدء التسجيل: " + e.getMessage());
        }
    }

    private void stopRecording() {
        try {
            recorder.stop();
        } catch (Exception ignored) {
        }
        try {
            recorder.release();
        } catch (Exception ignored) {
        }
        recorder = null;
        recording = false;
        if (recordingFile != null && recordingFile.length() > 1000) {
            pushUndo();
            Project.AudioTrack vo = probeAudio(
                    Uri.fromFile(recordingFile));
            vo.name = "تعليق صوتي";
            vo.volume = 1f;
            vo.startAtMs = playheadMs();
            project.voiceover = vo;
            toast("أُضيف التعليق الصوتي عند "
                    + EditMath.formatTime(vo.startAtMs));
            scheduleRebuild();
        } else {
            toast("التسجيل قصير جدًا، لم يُضف");
        }
        refreshPanel();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
            String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions,
                grantResults);
        if (requestCode == REQ_RECORD && grantResults.length > 0
                && grantResults[0]
                        == PackageManager.PERMISSION_GRANTED) {
            toggleRecording();
        }
        if (requestCode == REQ_MEDIA) {
            boolean any = false;
            for (int result : grantResults) {
                if (result == PackageManager.PERMISSION_GRANTED) {
                    any = true;
                }
            }
            if (any) {
                showMediaPicker();
            } else {
                toast("بدون إذن الوسائط اختر من الملفات");
                pickClipsFromFiles();
            }
        }
    }

    private void panelRatio() {
        panelBox.addView(UiKit.sectionTitle(this, "الخلفية والأبعاد"));
        String[][] ratios = {
                {"original", "الأصلية"}, {"9:16", "9:16 ريلز"},
                {"16:9", "16:9 يوتيوب"}, {"1:1", "1:1 مربع"},
                {"4:5", "4:5"}, {"3:4", "3:4"}
        };
        java.util.List<View> ratioTiles = new ArrayList<>();
        for (String[] ratio : ratios) {
            final String id = ratio[0];
            ratioTiles.add(tile(ratio[1],
                    id.equals(project.ratio), null, Icons.RATIO,
                    v -> {
                        pushUndo();
                        project.ratio = id;
                        layoutPreview();
                        scheduleRebuild();
                        refreshPanel();
                    }));
        }
        panelBox.addView(tileRow(ratioTiles.toArray(
                new View[0])));
        LinearLayout fitRow = UiKit.row(this);
        Button fill = UiKit.chip(this, "ملء الشاشة (قص الحواف)",
                project.fillCanvas);
        fill.setOnClickListener(v -> {
            project.fillCanvas = true;
            scheduleRebuild();
            refreshPanel();
        });
        fitRow.addView(fill);
        Button fit = UiKit.chip(this, "احتواء كامل (أشرطة)",
                !project.fillCanvas);
        fit.setOnClickListener(v -> {
            project.fillCanvas = false;
            scheduleRebuild();
            refreshPanel();
        });
        fitRow.addView(fit);
        panelBox.addView(fitRow);
        panelBox.addView(UiKit.hint(this,
                "9:16 للريلز والتيك توك، 16:9 لليوتيوب، 1:1 "
                + "للمنشورات. المعاينة والتصدير يستخدمان الأبعاد "
                + "نفسها."));
    }

    // ------------------------------------------------ export

    private int exportQuality = 1080;
    private int exportFps = 30;

    private void showExportDialog() {
        if (project.clips.isEmpty()) {
            toast("أضف مقطعًا أولًا");
            return;
        }
        LinearLayout box = UiKit.column(this);
        box.setPadding(dp(20), dp(10), dp(20), dp(4));
        box.addView(UiKit.text(this,
                "المدة " + EditMath.formatTime(project.totalMs())
                        + " • الأبعاد " + project.ratio
                        + " • بدون علامة مائية", 14,
                UiKit.MUTED, false));
        box.addView(UiKit.sectionTitle(this, "الجودة"));
        LinearLayout qualityRow = UiKit.row(this);
        final int[] qualities = {720, 1080, 1440, 2160};
        final String[] qualityNames = {"720p", "1080p", "1440p",
                "4K"};
        final Button[] qualityButtons = new Button[qualities.length];
        for (int i = 0; i < qualities.length; i++) {
            final int q = qualities[i];
            qualityButtons[i] = UiKit.chip(this, qualityNames[i],
                    exportQuality == q);
            final int index = i;
            qualityButtons[i].setOnClickListener(v -> {
                exportQuality = q;
                for (int j = 0; j < qualityButtons.length; j++) {
                    qualityButtons[j].setBackground(UiKit.rounded(
                            j == index ? UiKit.ACCENT
                                    : UiKit.SURFACE2, 12, this));
                }
            });
            qualityRow.addView(qualityButtons[i]);
        }
        box.addView(qualityRow);
        box.addView(UiKit.sectionTitle(this, "الإطارات"));
        LinearLayout fpsRow = UiKit.row(this);
        final int[] fpsValues = {24, 30, 60};
        final Button[] fpsButtons = new Button[fpsValues.length];
        for (int i = 0; i < fpsValues.length; i++) {
            final int fps = fpsValues[i];
            fpsButtons[i] = UiKit.chip(this, fps + " fps",
                    exportFps == fps);
            final int index = i;
            fpsButtons[i].setOnClickListener(v -> {
                exportFps = fps;
                for (int j = 0; j < fpsButtons.length; j++) {
                    fpsButtons[j].setBackground(UiKit.rounded(
                            j == index ? UiKit.ACCENT
                                    : UiKit.SURFACE2, 12, this));
                }
            });
            fpsRow.addView(fpsButtons[i]);
        }
        box.addView(fpsRow);
        box.addView(UiKit.hint(this,
                "جودة أعلى من مصدرك لا تضيف تفاصيل حقيقية لكنها "
                + "تحافظ على النصوص والكابشن حادة. التصدير يعمل "
                + "بمحرك الجهاز ويستمر لو خرجت من التطبيق."));
        new AlertDialog.Builder(this)
                .setTitle("تصدير الفيديو")
                .setView(box)
                .setPositiveButton("بدء التصدير",
                        (d, w) -> startExport())
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void startExport() {
        Player p = activePlayer();
        if (p != null) p.setPlayWhenReady(false);
        File dir = new File(getCacheDir(), "exports");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        String safeName = project.name.replaceAll("[^\\p{L}\\p{N} _-]",
                "").trim();
        if (safeName.isEmpty()) safeName = "montaji";
        final File outFile = new File(dir,
                safeName + "-" + System.currentTimeMillis() + ".mp4");
        showProgress("تصدير الفيديو");
        WorkService.start(this, "تصدير الفيديو");
        try {
            Composition composition = EditorEngine.buildComposition(
                    this, project, exportQuality, exportFps);
            exporter = EditorEngine.buildExporter(this,
                    exportQuality, exportFps,
                    new Transformer.Listener() {
                        @Override
                        public void onCompleted(
                                Composition composition,
                                ExportResult result) {
                            hideProgress();
                            onExportDone(outFile, result);
                        }

                        @Override
                        public void onError(
                                Composition composition,
                                ExportResult result,
                                ExportException exception) {
                            hideProgress();
                            showExportError(exception);
                        }
                    });
            exporter.start(composition, outFile.getAbsolutePath());
            pollExportProgress();
        } catch (Exception e) {
            hideProgress();
            showExportError(e);
        }
    }

    private void pollExportProgress() {
        ui.postDelayed(new Runnable() {
            @Override public void run() {
                if (exporter == null || progressDialog == null) {
                    return;
                }
                ProgressHolder holder = new ProgressHolder();
                int state = exporter.getProgress(holder);
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    updateProgress(holder.progress / 100f,
                            "جارٍ التصدير… " + holder.progress + "٪");
                }
                if (progressDialog != null
                        && progressDialog.isShowing()) {
                    ui.postDelayed(this, 400);
                }
            }
        }, 400);
    }

    private void onExportDone(final File outFile,
            ExportResult result) {
        exporter = null;
        String details = result.width + "×" + result.height
                + " • " + (outFile.length() / 1048576) + " ميغابايت"
                + " • " + EditMath.formatTime(result.durationMs)
                + "\nبدون علامة مائية ✓";
        new AlertDialog.Builder(this)
                .setTitle("اكتمل التصدير ")
                .setMessage(details)
                .setPositiveButton("حفظ في المعرض", (d, w) -> {
                    if (saveToGallery(outFile)) {
                        toast("حُفظ في المعرض: Movies/Montaji");
                    } else {
                        toast("تعذّر الحفظ في المعرض، شاركه بدلًا "
                                + "من ذلك");
                    }
                })
                .setNeutralButton("مشاركة", (d, w) -> shareFile(
                        outFile))
                .setNegativeButton("تم", null)
                .show();
    }

    private void showExportError(Exception exception) {
        exporter = null;
        String message = exception.getMessage();
        new AlertDialog.Builder(this)
                .setTitle("تعذّر التصدير")
                .setMessage("حدثت مشكلة أثناء التصدير"
                        + (message != null ? ":\n" + message : "")
                        + "\n\nجرّب جودة أقل (720p) أو أعد المحاولة. "
                        + "مشروعك محفوظ كما هو.")
                .setPositiveButton("تم", null)
                .show();
    }

    private boolean saveToGallery(File file) {
        try {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Video.Media.DISPLAY_NAME,
                    file.getName());
            values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
            if (Build.VERSION.SDK_INT >= 29) {
                values.put(MediaStore.Video.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_MOVIES + "/Montaji");
            }
            Uri uri = getContentResolver().insert(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    values);
            if (uri == null) return false;
            OutputStream out = getContentResolver()
                    .openOutputStream(uri);
            InputStream in = new FileInputStream(file);
            byte[] buf = new byte[65536];
            int read;
            while ((read = in.read(buf)) > 0) {
                out.write(buf, 0, read);
            }
            in.close();
            out.close();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void shareFile(File file) {
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("video/mp4");
        share.putExtra(Intent.EXTRA_STREAM,
                ShareProvider.uriFor(this, file));
        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(share,
                "مشاركة الفيديو"));
    }
}
