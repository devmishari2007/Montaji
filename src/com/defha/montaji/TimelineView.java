package com.defha.montaji;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

/**
 * Professional layered timeline: fixed center playhead with the
 * tracks scrolling beneath it, ruler with adaptive ticks,
 * filmstrip main track with trim handles on the selected clip,
 * overlay/caption lane, music + voice-over lane, transition
 * markers at cuts, pinch zoom and magnetic snapping to cuts.
 */
public final class TimelineView extends View {
    public interface Listener {
        void onScrub(long positionMs, boolean finished);
        void onSelectClip(int index);
        void onTrimBegin(int index);
        void onTrimStart(int index, long newTrimStartMs,
                boolean commit);
        void onTrimEnd(int index, long newTrimEndMs,
                boolean commit);
        void onTransitionTap(int clipIndex);
        void onAddClip();
        void onOverlayTap(String kind, int index);
        Bitmap thumbFor(Project.Clip clip);
    }

    private Project project;
    private Listener listener;
    private int selectedClip = 0;
    private long playheadMs = 0;
    private float pxPerSec;
    private boolean scrubbing = false;
    private float lastTouchX;
    private float downX;
    private float downY;
    private long downTime;
    private int dragMode = 0; // 0 scroll, 1 trim start, 2 trim end
    private boolean moved = false;
    private long lastSnapMs = -1;
    private final ScaleGestureDetector scaler;
    private boolean scaling = false;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public TimelineView(Context context) {
        super(context);
        pxPerSec = UiKit.dp(context, 55);
        setBackgroundColor(0xFF101018);
        scaler = new ScaleGestureDetector(context,
                new ScaleGestureDetector
                        .SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScale(
                            ScaleGestureDetector detector) {
                        scaling = true;
                        float min = UiKit.dp(getContext(), 12);
                        float max = UiKit.dp(getContext(), 320);
                        pxPerSec = Math.max(min, Math.min(max,
                                pxPerSec
                                        * detector.getScaleFactor()));
                        invalidate();
                        return true;
                    }

                    @Override
                    public void onScaleEnd(
                            ScaleGestureDetector detector) {
                        scaling = false;
                    }
                });
    }

    public void bind(Project project, Listener listener) {
        this.project = project;
        this.listener = listener;
        invalidate();
    }

    public void setSelectedClip(int index) {
        selectedClip = index;
        invalidate();
    }

    public void setPlayhead(long ms) {
        if (!scrubbing && dragMode == 0) {
            playheadMs = ms;
            invalidate();
        }
    }

    public void refresh() {
        invalidate();
    }

    private float dp(float v) { return UiKit.dp(getContext(), v); }

    private float xFor(long ms) {
        return getWidth() / 2f
                + (ms - playheadMs) * pxPerSec / 1000f;
    }

    private long msFor(float x) {
        return playheadMs + Math.round(
                (x - getWidth() / 2f) * 1000f / pxPerSec);
    }

    private float rulerH() { return dp(22); }
    private float overlayH() {
        if (project == null) return 0;
        boolean any = !project.texts.isEmpty()
                || !project.images.isEmpty()
                || !project.captions.isEmpty();
        return any ? dp(32) : 0;
    }
    private float mainH() { return dp(60); }
    private float audioH() { return dp(28); }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int h = (int) (rulerH() + overlayH() + mainH() + audioH()
                + dp(6));
        setMeasuredDimension(
                MeasureSpec.getSize(widthSpec), h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (project == null) return;
        drawRuler(canvas);
        drawOverlayLane(canvas);
        drawMainLane(canvas);
        drawAudioLane(canvas);
        drawPlayhead(canvas);
    }

    private void drawRuler(Canvas canvas) {
        paint.setColor(0xFF171724);
        canvas.drawRect(0, 0, getWidth(), rulerH(), paint);
        long total = Math.max(project.totalMs(), 1000);
        // Adaptive tick step.
        long[] steps = {100, 250, 500, 1000, 2000, 5000, 10000,
                30000, 60000};
        long step = steps[steps.length - 1];
        for (long s : steps) {
            if (s * pxPerSec / 1000f >= dp(46)) {
                step = s;
                break;
            }
        }
        textPaint.setColor(UiKit.MUTED);
        textPaint.setTextSize(dp(10));
        textPaint.setTextAlign(Paint.Align.CENTER);
        long first = Math.max(0,
                (msFor(0) / step) * step);
        for (long t = first; t <= total + step; t += step) {
            float x = xFor(t);
            if (x < -dp(40) || x > getWidth() + dp(40)) continue;
            paint.setColor(0xFF3A3A52);
            canvas.drawLine(x, rulerH() - dp(7), x, rulerH(),
                    paint);
            canvas.drawText(EditMath.formatTime(t), x,
                    rulerH() - dp(10), textPaint);
        }
    }

    private void laneBg(Canvas canvas, float top, float height,
            int color) {
        paint.setColor(color);
        canvas.drawRect(0, top, getWidth(), top + height, paint);
        paint.setColor(0xFF23233A);
        canvas.drawLine(0, top + height, getWidth(),
                top + height, paint);
    }

    private void drawBlock(Canvas canvas, float left, float top,
            float right, float height, int fill, String label,
            boolean selected) {
        if (right < 0 || left > getWidth()) return;
        RectF rect = new RectF(left, top + dp(3), right,
                top + height - dp(3));
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(fill);
        canvas.drawRoundRect(rect, dp(6), dp(6), paint);
        if (selected) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            paint.setColor(Color.WHITE);
            canvas.drawRoundRect(rect, dp(6), dp(6), paint);
            paint.setStyle(Paint.Style.FILL);
        }
        if (label != null && right - left > dp(34)) {
            textPaint.setColor(Color.WHITE);
            textPaint.setTextSize(dp(10.5f));
            textPaint.setTextAlign(Paint.Align.CENTER);
            canvas.save();
            canvas.clipRect(rect);
            canvas.drawText(label, (left + right) / 2f,
                    top + height / 2f + dp(3.5f), textPaint);
            canvas.restore();
        }
    }

    private void drawOverlayLane(Canvas canvas) {
        float top = rulerH();
        laneBg(canvas, top, overlayH(), 0xFF12121E);
        for (Project.TextItem t : project.texts) {
            drawBlock(canvas, xFor(t.startMs), top, xFor(t.endMs),
                    overlayH(),
                    t.hidden ? 0xFF3A3A4A : 0xFF7C4DBD,
                    "T " + t.text, false);
        }
        for (Project.ImageItem i : project.images) {
            drawBlock(canvas, xFor(i.startMs), top, xFor(i.endMs),
                    overlayH(),
                    i.hidden ? 0xFF3A3A4A : 0xFF0E7490,
                    "ملصق", false);
        }
        for (Project.Caption c : project.captions) {
            drawBlock(canvas, xFor(c.startMs),
                    top + overlayH() * 0.52f, xFor(c.endMs),
                    overlayH() * 0.48f, 0xFF9A3412, null, false);
        }

    }

    private void drawMainLane(Canvas canvas) {
        float top = rulerH() + overlayH();
        laneBg(canvas, top, mainH(), 0xFF141422);
        long cursor = 0;
        for (int i = 0; i < project.clips.size(); i++) {
            Project.Clip clip = project.clips.get(i);
            long dur = clip.timelineMs();
            float left = xFor(cursor);
            float right = xFor(cursor + dur);
            if (right > 0 && left < getWidth()) {
                RectF rect = new RectF(left + dp(1), top + dp(4),
                        right - dp(1), top + mainH() - dp(4));
                paint.setColor(0xFF262640);
                canvas.drawRoundRect(rect, dp(7), dp(7), paint);
                Bitmap thumb = listener == null ? null
                        : listener.thumbFor(clip);
                if (thumb != null) {
                    canvas.save();
                    android.graphics.Path clipPath =
                            new android.graphics.Path();
                    clipPath.addRoundRect(rect, dp(7), dp(7),
                            android.graphics.Path.Direction.CW);
                    canvas.clipPath(clipPath);
                    float thumbW = rect.height()
                            * thumb.getWidth()
                            / Math.max(1f, thumb.getHeight());
                    thumbW = Math.max(dp(28),
                            Math.min(dp(110), thumbW));
                    Paint bmpPaint = new Paint(
                            Paint.FILTER_BITMAP_FLAG);
                    for (float x = rect.left; x < rect.right;
                            x += thumbW) {
                        canvas.drawBitmap(thumb, null,
                                new RectF(x, rect.top,
                                        x + thumbW, rect.bottom),
                                bmpPaint);
                    }
                    canvas.restore();
                }
                // Duration label.
                textPaint.setColor(Color.WHITE);
                textPaint.setTextSize(dp(10));
                textPaint.setTextAlign(Paint.Align.LEFT);
                String label = EditMath.formatTimeTenths(dur)
                        + (clip.isImage ? " صورة" : "")
                        + (clip.speedCurve != 0 ? " منحنى"
                                : Math.abs(clip.speed - 1f) > 0.01f
                                ? " " + clip.speed + "x" : "");
                paint.setColor(0xAA000000);
                float labelW = textPaint.measureText(label)
                        + dp(8);
                canvas.drawRoundRect(new RectF(rect.left + dp(3),
                        rect.bottom - dp(16),
                        rect.left + dp(3) + labelW,
                        rect.bottom - dp(3)), dp(4), dp(4), paint);
                canvas.drawText(label, rect.left + dp(7),
                        rect.bottom - dp(6), textPaint);
                if (i == selectedClip) {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(dp(2.2f));
                    paint.setColor(UiKit.CYAN);
                    canvas.drawRoundRect(rect, dp(7), dp(7), paint);
                    paint.setStyle(Paint.Style.FILL);
                    drawHandle(canvas, rect.left, rect);
                    drawHandle(canvas, rect.right, rect);
                }
            }
            // Transition marker at the cut.
            if (i < project.clips.size() - 1) {
                float x = right;
                if (x > -dp(20) && x < getWidth() + dp(20)) {
                    boolean active = !"none".equals(
                            clip.transition);
                    paint.setColor(active ? UiKit.ACCENT
                            : 0xFF4A4A66);
                    float cy = top + mainH() / 2f;
                    float r = dp(10);
                    canvas.drawCircle(x, cy, r, paint);
                    paint.setColor(Color.WHITE);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(dp(1.6f));
                    canvas.drawLine(x - dp(4), cy - dp(4),
                            x + dp(4), cy + dp(4), paint);
                    canvas.drawLine(x + dp(4), cy - dp(4),
                            x - dp(4), cy + dp(4), paint);
                    paint.setStyle(Paint.Style.FILL);
                }
            }
            cursor += dur;
        }
        // Add button after last clip.
        float addX = xFor(cursor);
        if (addX < getWidth() + dp(60)) {
            float cy = top + mainH() / 2f;
            paint.setColor(UiKit.ACCENT);
            canvas.drawRoundRect(new RectF(
                    Math.max(addX + dp(6), dp(6)), top + dp(10),
                    Math.max(addX + dp(6), dp(6)) + dp(44),
                    top + mainH() - dp(10)), dp(9), dp(9), paint);
            paint.setColor(Color.WHITE);
            paint.setStrokeWidth(dp(2.4f));
            float cx = Math.max(addX + dp(6), dp(6)) + dp(22);
            canvas.drawLine(cx - dp(8), cy, cx + dp(8), cy,
                    paint);
            canvas.drawLine(cx, cy - dp(8), cx, cy + dp(8),
                    paint);
        }
        if (project.clips.isEmpty()) {
            textPaint.setColor(UiKit.MUTED);
            textPaint.setTextSize(dp(13));
            textPaint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText("اضغط + لإضافة مقاطع",
                    getWidth() / 2f, top + mainH() / 2f + dp(4),
                    textPaint);
        }
    }

    private void drawHandle(Canvas canvas, float x, RectF rect) {
        paint.setColor(UiKit.CYAN);
        float w = dp(13);
        canvas.drawRoundRect(new RectF(x - w / 2, rect.top,
                x + w / 2, rect.bottom), dp(5), dp(5), paint);
        paint.setColor(0xFF062A33);
        paint.setStrokeWidth(dp(1.8f));
        float cy = rect.centerY();
        canvas.drawLine(x - dp(2.5f), cy - dp(8),
                x - dp(2.5f), cy + dp(8), paint);
        canvas.drawLine(x + dp(2.5f), cy - dp(8),
                x + dp(2.5f), cy + dp(8), paint);
    }

    private void drawAudioLane(Canvas canvas) {
        float top = rulerH() + overlayH() + mainH();
        laneBg(canvas, top, audioH(), 0xFF12121E);
        long total = project.totalMs();
        if (project.music != null) {
            long start = project.music.startAtMs;
            long span = project.music.trimEndMs > 0
                    ? project.music.trimEndMs
                            - project.music.trimStartMs
                    : project.music.durationMs
                            - project.music.trimStartMs;
            long end = project.music.loop ? total
                    : Math.min(total, start + Math.max(0, span));
            drawBlock(canvas, xFor(start), top, xFor(end),
                    audioH(), 0xFF5B21B6,
                    "♪ " + project.music.name, false);
        }
        if (project.voiceover != null) {
            long start = project.voiceover.startAtMs;
            long end = Math.min(total,
                    start + project.voiceover.durationMs);
            drawBlock(canvas, xFor(start), top, xFor(end),
                    audioH(), 0xFF9A3412, "تعليق صوتي", false);
        }
        if (project.music == null && project.voiceover == null) {
            textPaint.setColor(0xFF55556E);
            textPaint.setTextSize(dp(10.5f));
            textPaint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText("♪ انقر «صوتي» لإضافة موسيقى خلفية",
                    getWidth() - dp(10),
                    top + audioH() / 2f + dp(3.5f), textPaint);
        }
    }

    private void drawPlayhead(Canvas canvas) {
        float x = getWidth() / 2f;
        paint.setColor(Color.WHITE);
        paint.setStrokeWidth(dp(2));
        canvas.drawLine(x, rulerH() - dp(4), x, getHeight(),
                paint);
        android.graphics.Path tri = new android.graphics.Path();
        tri.moveTo(x - dp(7), 0);
        tri.lineTo(x + dp(7), 0);
        tri.lineTo(x, dp(11));
        tri.close();
        canvas.drawPath(tri, paint);
    }

    // ------------------------------------------------ touch

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        scaler.onTouchEvent(event);
        if (project == null || listener == null) return true;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                downX = lastTouchX = event.getX();
                downY = event.getY();
                downTime = event.getEventTime();
                moved = false;
                dragMode = 0;
                // Trim handles of selected clip?
                if (selectedClip >= 0
                        && selectedClip < project.clips.size()) {
                    long start = project.clipStartMs(selectedClip);
                    long end = start + project.clips
                            .get(selectedClip).timelineMs();
                    float mainTop = rulerH() + overlayH();
                    if (downY > mainTop
                            && downY < mainTop + mainH()) {
                        if (Math.abs(downX - xFor(start))
                                < dp(20)) {
                            dragMode = 1;
                        } else if (Math.abs(downX - xFor(end))
                                < dp(20)) {
                            dragMode = 2;
                        }
                    }
                }
                if (dragMode != 0) {
                    listener.onTrimBegin(selectedClip);
                }
                scrubbing = true;
                getParent().requestDisallowInterceptTouchEvent(
                        true);
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (scaling) {
                    lastTouchX = event.getX();
                    return true;
                }
                float dx = event.getX() - lastTouchX;
                if (Math.abs(event.getX() - downX) > dp(6)
                        || Math.abs(event.getY() - downY) > dp(6)) {
                    moved = true;
                }
                lastTouchX = event.getX();
                if (dragMode == 1 || dragMode == 2) {
                    Project.Clip clip = project.clips
                            .get(selectedClip);
                    long deltaMs = Math.round(
                            dx * 1000f / pxPerSec
                                    * Math.max(0.25f, clip.speed));
                    if (dragMode == 1) {
                        long end = clip.trimEndMs > 0
                                ? clip.trimEndMs
                                : clip.durationMs;
                        long next = Math.max(0, Math.min(
                                end - 200,
                                clip.trimStartMs + deltaMs));
                        listener.onTrimStart(selectedClip, next,
                                false);
                    } else {
                        long next = Math.max(
                                clip.trimStartMs + 200,
                                Math.min(clip.durationMs,
                                        (clip.trimEndMs > 0
                                                ? clip.trimEndMs
                                                : clip.durationMs)
                                                + deltaMs));
                        listener.onTrimEnd(selectedClip, next,
                                false);
                    }
                    invalidate();
                    return true;
                }
                if (moved) {
                    long deltaMs = Math.round(
                            -dx * 1000f / pxPerSec);
                    long next = clampPlayhead(
                            playheadMs + deltaMs);
                    next = snap(next);
                    playheadMs = next;
                    listener.onScrub(next, false);
                    invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                scrubbing = false;
                if (dragMode == 1) {
                    listener.onTrimStart(selectedClip,
                            project.clips.get(selectedClip)
                                    .trimStartMs, true);
                } else if (dragMode == 2) {
                    listener.onTrimEnd(selectedClip,
                            project.clips.get(selectedClip)
                                    .trimEndMs, true);
                } else if (!moved
                        && event.getEventTime() - downTime < 400) {
                    handleTap(event.getX(), event.getY());
                } else if (moved) {
                    listener.onScrub(playheadMs, true);
                }
                dragMode = 0;
                return true;
            }
            default:
                return true;
        }
    }

    private long clampPlayhead(long ms) {
        return Math.max(0, Math.min(
                Math.max(0, project.totalMs()), ms));
    }

    private long snap(long ms) {
        float thresholdMs = dp(9) * 1000f / pxPerSec;
        long cursor = 0;
        for (Project.Clip clip : project.clips) {
            if (Math.abs(ms - cursor) <= thresholdMs) {
                if (lastSnapMs != cursor) {
                    lastSnapMs = cursor;
                    performHapticFeedback(
                            HapticFeedbackConstants
                                    .CLOCK_TICK);
                }
                return cursor;
            }
            cursor += clip.timelineMs();
        }
        if (Math.abs(ms - cursor) <= thresholdMs) return cursor;
        lastSnapMs = -1;
        return ms;
    }

    private void handleTap(float x, float y) {
        long ms = msFor(x);
        float overlayTop = rulerH();
        float mainTop = overlayTop + overlayH();
        float audioTop = mainTop + mainH();
        if (y > mainTop && y < audioTop) {
            // Transition marker?
            long cursor = 0;
            for (int i = 0; i < project.clips.size(); i++) {
                cursor += project.clips.get(i).timelineMs();
                if (i < project.clips.size() - 1
                        && Math.abs(x - xFor(cursor)) < dp(18)) {
                    listener.onTransitionTap(i);
                    return;
                }
            }
            // Add button?
            if (x > xFor(project.totalMs()) + dp(2)
                    && x < xFor(project.totalMs()) + dp(58)) {
                listener.onAddClip();
                return;
            }
            int index = project.clipIndexAt(
                    Math.max(0, Math.min(ms,
                            project.totalMs() - 1)));
            if (index >= 0) {
                selectedClip = index;
                playheadMs = clampPlayhead(ms);
                listener.onSelectClip(index);
                listener.onScrub(playheadMs, true);
                invalidate();
            } else if (project.clips.isEmpty()) {
                listener.onAddClip();
            }
        } else if (y > overlayTop && y < mainTop) {
            for (int i = 0; i < project.texts.size(); i++) {
                Project.TextItem t = project.texts.get(i);
                if (ms >= t.startMs && ms <= t.endMs) {
                    listener.onOverlayTap("text", i);
                    return;
                }
            }
            for (int i = 0; i < project.images.size(); i++) {
                Project.ImageItem img = project.images.get(i);
                if (ms >= img.startMs && ms <= img.endMs) {
                    listener.onOverlayTap("sticker", i);
                    return;
                }
            }
            for (int i = 0; i < project.captions.size(); i++) {
                Project.Caption c = project.captions.get(i);
                if (ms >= c.startMs && ms <= c.endMs) {
                    listener.onOverlayTap("caption", i);
                    return;
                }
            }
            playheadMs = clampPlayhead(ms);
            listener.onScrub(playheadMs, true);
            invalidate();
        } else {
            playheadMs = clampPlayhead(ms);
            listener.onScrub(playheadMs, true);
            invalidate();
        }
    }
}
