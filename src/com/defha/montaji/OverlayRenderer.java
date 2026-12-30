package com.defha.montaji;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import androidx.media3.effect.BitmapOverlay;
import androidx.media3.effect.StaticOverlaySettings;

import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * One full-frame transparent overlay carrying every text item,
 * image sticker and the animated captions, drawn with Android
 * Canvas so Arabic shaping/bidi is the platform's own. The
 * bitmap is re-rendered only when the visible state changes
 * (quantized to ~30fps), and the same instance is returned
 * between changes so the GL pipeline can skip re-upload.
 */
public final class OverlayRenderer extends BitmapOverlay {
    private final Context context;
    private final Project project;
    private final int width;
    private final int height;

    private Bitmap current;
    private Bitmap previous;
    private String lastKey = "";
    private final Map<String, Bitmap> imageCache = new HashMap<>();

    public OverlayRenderer(Context context, Project project,
            int width, int height) {
        this.context = context.getApplicationContext();
        this.project = project;
        this.width = Math.max(2, width);
        this.height = Math.max(2, height);
    }

    @Override
    public Bitmap getBitmap(long presentationTimeUs) {
        long timeMs = presentationTimeUs / 1000;
        // Quantize animation state to 33ms steps.
        long step = timeMs / 33;
        String key = stateKey(timeMs, step);
        if (current != null && key.equals(lastKey)) {
            return current;
        }
        lastKey = key;
        Bitmap bmp = Bitmap.createBitmap(width, height,
                Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        drawClipVfx(canvas, timeMs, step);
        drawImages(canvas, timeMs);
        drawTexts(canvas, timeMs);
        drawCaption(canvas, timeMs);
        if (previous != null && previous != current) {
            previous.recycle();
        }
        previous = current;
        current = bmp;
        return current;
    }

    @Override
    public StaticOverlaySettings getOverlaySettings(
            long presentationTimeUs) {
        return new StaticOverlaySettings.Builder()
                .setBackgroundFrameAnchor(0f, 0f)
                .setOverlayFrameAnchor(0f, 0f)
                .setScale(1f, 1f)
                .build();
    }

    private String stateKey(long timeMs, long step) {
        StringBuilder sb = new StringBuilder();
        sb.append(step);
        for (Project.TextItem t : project.texts) {
            if (timeMs >= t.startMs && timeMs <= t.endMs) {
                sb.append("|T").append(t.text.hashCode());
            }
        }
        for (Project.ImageItem i : project.images) {
            if (timeMs >= i.startMs && timeMs <= i.endMs) {
                sb.append("|I").append(i.uri.hashCode());
            }
        }
        Project.Clip clip = clipAt(timeMs);
        if (clip != null) sb.append("|V").append(clip.vfx);
        Project.Caption c = captionAt(timeMs);
        if (c != null && project.captionsBurned) {
            sb.append("|C").append(c.startMs);
        }
        return sb.toString();
    }

    private Project.Clip clipAt(long timeMs) {
        long cursor = 0;
        for (Project.Clip clip : project.clips) {
            long d = clip.timelineMs();
            if (timeMs >= cursor && timeMs < cursor + d) {
                return clip;
            }
            cursor += d;
        }
        return null;
    }

    /** Vignette / film grain drawn above the frame. */
    private void drawClipVfx(Canvas canvas, long timeMs,
            long step) {
        Project.Clip clip = clipAt(timeMs);
        if (clip == null || clip.vfx == null) return;
        if ("vignette".equals(clip.vfx)) {
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            float radius = Math.max(width, height) * 0.72f;
            paint.setShader(new android.graphics.RadialGradient(
                    width / 2f, height / 2f, radius,
                    new int[]{0x00000000, 0x00000000, 0x99000000},
                    new float[]{0f, 0.62f, 1f},
                    android.graphics.Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, width, height, paint);
        } else if ("grain".equals(clip.vfx)) {
            // Deterministic pseudo-random grain per 33ms step.
            java.util.Random random =
                    new java.util.Random(step * 2654435761L);
            Paint paint = new Paint();
            int dots = Math.max(400, width * height / 2600);
            float dot = Math.max(1.2f, width / 540f);
            for (int i = 0; i < dots; i++) {
                int shade = 90 + random.nextInt(165);
                paint.setColor(android.graphics.Color.argb(
                        46, shade, shade, shade));
                float x = random.nextFloat() * width;
                float y = random.nextFloat() * height;
                canvas.drawRect(x, y, x + dot, y + dot, paint);
            }
        }
    }

    private Project.Caption captionAt(long timeMs) {
        for (Project.Caption c : project.captions) {
            if (timeMs >= c.startMs && timeMs <= c.endMs) return c;
        }
        return null;
    }

    // ------------------------------------------------ images

    private void drawImages(Canvas canvas, long timeMs) {
        for (Project.ImageItem item : project.images) {
            if (item.hidden) continue;
            if (timeMs < item.startMs || timeMs > item.endMs) continue;
            Bitmap bmp = loadImage(item.uri);
            if (bmp == null) continue;
            float alpha = item.opacity;
            float scaleMul = 1f;
            long local = timeMs - item.startMs;
            long remain = item.endMs - timeMs;
            if ("fade".equals(item.animation)) {
                alpha *= Math.min(1f, Math.min(local, remain) / 300f);
            } else if ("pop".equals(item.animation)) {
                float p = Math.min(1f, local / 280f);
                scaleMul = 0.6f + 0.4f * easeOutBack(p);
                alpha *= Math.min(1f, remain / 200f);
            }
            float w = width * item.scale * scaleMul;
            float h = w * bmp.getHeight() / (float) bmp.getWidth();
            float cx = width * item.x;
            float cy = height * item.y;
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG
                    | Paint.FILTER_BITMAP_FLAG);
            paint.setAlpha((int) (255 * clamp01(alpha)));
            canvas.save();
            canvas.rotate(item.rotation, cx, cy);
            canvas.drawBitmap(bmp, null,
                    new RectF(cx - w / 2, cy - h / 2,
                            cx + w / 2, cy + h / 2), paint);
            canvas.restore();
        }
    }

    private Bitmap loadImage(String uri) {
        if (imageCache.containsKey(uri)) return imageCache.get(uri);
        Bitmap bmp = null;
        try {
            InputStream in = context.getContentResolver()
                    .openInputStream(Uri.parse(uri));
            if (in != null) {
                BitmapFactory.Options opts =
                        new BitmapFactory.Options();
                opts.inSampleSize = 2;
                bmp = BitmapFactory.decodeStream(in, null, opts);
                in.close();
            }
        } catch (Exception ignored) {
        }
        imageCache.put(uri, bmp);
        return bmp;
    }

    // ------------------------------------------------ texts

    private void drawTexts(Canvas canvas, long timeMs) {
        for (Project.TextItem item : project.texts) {
            if (item.hidden) continue;
            if (timeMs < item.startMs || timeMs > item.endMs) continue;
            long local = timeMs - item.startMs;
            long remain = item.endMs - timeMs;
            float alpha = 1f;
            float scaleMul = 1f;
            float dy = 0f;
            String shown = item.text;
            String anim = item.animation == null
                    ? "none" : item.animation;
            switch (anim) {
                case "fade":
                    alpha = Math.min(1f,
                            Math.min(local, remain) / 350f);
                    break;
                case "pop": {
                    float p = Math.min(1f, local / 300f);
                    scaleMul = 0.5f + 0.5f * easeOutBack(p);
                    alpha = Math.min(1f, remain / 200f);
                    break;
                }
                case "bounce": {
                    float p = Math.min(1f, local / 600f);
                    dy = (float) (-Math.abs(Math.sin(p * Math.PI * 2))
                            * (1 - p) * height * 0.03f);
                    alpha = Math.min(1f, remain / 200f);
                    break;
                }
                case "slideUp": {
                    float p = Math.min(1f, local / 400f);
                    dy = (1f - easeOut(p)) * height * 0.08f;
                    alpha = Math.min(1f,
                            Math.min(local / 250f, remain / 200f));
                    break;
                }
                case "typewriter": {
                    int chars = (int) Math.min(item.text.length(),
                            local / 55 + 1);
                    shown = item.text.substring(0,
                            Math.max(0, chars));
                    alpha = Math.min(1f, remain / 200f);
                    break;
                }
                default:
                    break;
            }
            float posX = item.x;
            float posY = item.y;
            if (item.x2 >= 0 && item.y2 >= 0) {
                float span = Math.max(1,
                        item.endMs - item.startMs);
                float frac = Math.max(0f, Math.min(1f,
                        local / span));
                float eased = frac * frac * (3 - 2 * frac);
                posX = item.x + (item.x2 - item.x) * eased;
                posY = item.y + (item.y2 - item.y) * eased;
            }
            drawCenteredText(canvas, shown, width * posX,
                    height * posY + dy, height * item.size
                            * scaleMul, item.color, item.bold,
                    item.outline, item.bgEnabled ? item.bgColor : 0,
                    alpha);
        }
    }

    // ------------------------------------------------ captions

    private void drawCaption(Canvas canvas, long timeMs) {
        if (!project.captionsBurned) return;
        Project.Caption cap = captionAt(timeMs);
        if (cap == null || cap.text.isEmpty()) return;
        long local = timeMs - cap.startMs;
        long span = Math.max(1, cap.endMs - cap.startMs);
        float textSize = height * project.captionSize;
        float cx = width / 2f;
        float cy = height * project.captionY;
        String style = project.captionStyle == null
                ? "pop" : project.captionStyle;

        if ("karaoke".equals(style)) {
            drawKaraoke(canvas, cap, local, span, cx, cy, textSize);
            return;
        }
        float alpha = 1f;
        float scaleMul = 1f;
        int bg = 0;
        switch (style) {
            case "pop": {
                float p = Math.min(1f, local / 220f);
                scaleMul = 0.7f + 0.3f * easeOutBack(p);
                break;
            }
            case "fade":
                alpha = Math.min(1f,
                        Math.min(local, span - local) / 180f);
                break;
            case "box":
                bg = 0xB3000000;
                break;
            default:
                break;
        }
        drawCenteredText(canvas, cap.text, cx, cy,
                textSize * scaleMul, project.captionColor, true,
                bg == 0, bg, alpha);
    }

    /**
     * Word-by-word highlight: words already spoken take the
     * highlight color. Arabic words are drawn as one shaped line
     * per color run using measured widths from the right edge
     * (RTL) or left edge (LTR), decided by the first strong
     * character.
     */
    private void drawKaraoke(Canvas canvas, Project.Caption cap,
            long local, long span, float cx, float cy,
            float textSize) {
        String[] words = cap.text.trim().split("\\s+");
        int totalChars = 0;
        for (String w : words) totalChars += w.length() + 1;
        float progress = Math.min(1f, local / (float) span);
        int litChars = (int) (progress * totalChars);

        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        paint.setTextSize(textSize);
        paint.setTypeface(Typeface.create(Typeface.DEFAULT,
                Typeface.BOLD));
        paint.setTextAlign(Paint.Align.LEFT);

        // Wrap into lines of at most ~7 words / 90% width.
        List<String[]> lines = wrapWords(words, paint, width * 0.9f);
        float lineH = textSize * 1.35f;
        float top = cy - lineH * lines.size() / 2f;
        boolean rtl = isRtl(cap.text);
        int charAcc = 0;
        for (int li = 0; li < lines.size(); li++) {
            String[] line = lines.get(li);
            float lineWidth = 0;
            float[] widths = new float[line.length];
            for (int i = 0; i < line.length; i++) {
                widths[i] = paint.measureText(line[i] + " ");
                lineWidth += widths[i];
            }
            float x = rtl ? cx + lineWidth / 2f : cx - lineWidth / 2f;
            float baseline = top + lineH * li + textSize;
            for (int i = 0; i < line.length; i++) {
                boolean lit = charAcc + line[i].length() / 2
                        <= litChars;
                charAcc += line[i].length() + 1;
                float wx = rtl ? x - widths[i] : x;
                // Outline pass then fill pass.
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(textSize * 0.16f);
                paint.setColor(0xE6000000);
                canvas.drawText(line[i], wx, baseline, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(lit ? project.captionHighlight
                        : project.captionColor);
                canvas.drawText(line[i], wx, baseline, paint);
                x += rtl ? -widths[i] : widths[i];
            }
        }
    }

    private List<String[]> wrapWords(String[] words, TextPaint paint,
            float maxWidth) {
        List<String[]> lines = new java.util.ArrayList<>();
        List<String> cur = new java.util.ArrayList<>();
        float w = 0;
        for (String word : words) {
            float ww = paint.measureText(word + " ");
            if (!cur.isEmpty() && (w + ww > maxWidth
                    || cur.size() >= 7)) {
                lines.add(cur.toArray(new String[0]));
                cur = new java.util.ArrayList<>();
                w = 0;
            }
            cur.add(word);
            w += ww;
        }
        if (!cur.isEmpty()) lines.add(cur.toArray(new String[0]));
        return lines;
    }

    static boolean isRtl(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 0x0590 && c <= 0x08FF) return true;
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------ shared

    private void drawCenteredText(Canvas canvas, String text,
            float cx, float cy, float textSize, int color,
            boolean bold, boolean outline, int bgColor,
            float alpha) {
        if (text == null || text.isEmpty()) return;
        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        paint.setTextSize(textSize);
        paint.setTypeface(Typeface.create(Typeface.DEFAULT,
                bold ? Typeface.BOLD : Typeface.NORMAL));
        int a = (int) (255 * clamp01(alpha));
        int maxWidth = (int) (width * 0.92f);
        StaticLayout layout = StaticLayout.Builder
                .obtain(text, 0, text.length(), paint, maxWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(0, 1.15f)
                .build();
        float left = cx - layout.getWidth() / 2f;
        float top = cy - layout.getHeight() / 2f;
        if (bgColor != 0) {
            Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            int bgA = (int) (((bgColor >>> 24) & 0xFF)
                    * clamp01(alpha));
            bgPaint.setColor((bgA << 24) | (bgColor & 0x00FFFFFF));
            float padX = textSize * 0.45f;
            float padY = textSize * 0.28f;
            canvas.drawRoundRect(new RectF(left - padX, top - padY,
                    left + layout.getWidth() + padX,
                    top + layout.getHeight() + padY),
                    textSize * 0.35f, textSize * 0.35f, bgPaint);
        }
        canvas.save();
        canvas.translate(left, top);
        if (outline) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(textSize * 0.16f);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor((a << 24) | 0x000000);
            layout.draw(canvas);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor((a << 24) | (color & 0x00FFFFFF));
        layout.draw(canvas);
        canvas.restore();
    }

    static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    static float easeOut(float t) {
        t = clamp01(t);
        return 1f - (1f - t) * (1f - t);
    }

    static float easeOutBack(float t) {
        t = clamp01(t);
        float c = 1.70158f;
        float u = t - 1f;
        return 1f + (c + 1f) * u * u * u + c * u * u;
    }

    @Override
    public void release() {
        if (current != null) { current.recycle(); current = null; }
        if (previous != null) { previous.recycle(); previous = null; }
        for (Bitmap b : imageCache.values()) {
            if (b != null) b.recycle();
        }
        imageCache.clear();
    }
}
