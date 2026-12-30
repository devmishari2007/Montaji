package com.defha.montaji;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * Hand-drawn stroke icons for the editor chrome — our own
 * artwork, drawn with Canvas paths so the app needs no icon
 * assets. Each icon lives in a 24x24 box and scales to the view.
 */
public final class Icons {
    private Icons() {}

    public static final int PLAY = 1, PAUSE = 2, PLUS = 3,
            CLOSE = 4, GEAR = 5, HELP = 6, UNDO = 7, REDO = 8,
            TRASH = 9, COPY = 10, SCISSORS = 11, KEYFRAME = 12,
            CROP = 13, TEXT = 14, MUSIC = 15, SPARKLE = 16,
            LAYERS = 17, SLIDERS = 18, FILM = 19, MIC = 20,
            IMAGE = 21, GAUGE = 22, WAND = 23, CAPTION = 24,
            RATIO = 25, TRANSITION = 26, VOLUME = 27, EYE = 28,
            EYE_OFF = 29, CHECK = 30, CHEVRON = 31, HOME = 32,
            TEMPLATE = 33, USER = 34, BACKGROUND = 35,
            WATERMARK = 36, GROUP = 37, AI = 38, LIGHT = 39,
            BRUSH = 40, HD = 41, CURVE = 42, SPLIT = 43,
            ROTATE = 44, FLIP = 45, SHARE = 46, DOWNLOAD = 47;

    public static final class IconView extends View {
        private final int icon;
        private int color;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        public IconView(Context c, int icon, int color) {
            super(c);
            this.icon = icon;
            this.color = color;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        public void setColor(int color) {
            this.color = color;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float s = Math.min(getWidth(), getHeight()) / 24f;
            canvas.translate((getWidth() - 24 * s) / 2f,
                    (getHeight() - 24 * s) / 2f);
            canvas.scale(s, s);
            paint.setColor(color);
            paint.setStrokeWidth(1.9f);
            drawIcon(canvas, paint, icon);
        }
    }

    private static Path path(float... pts) {
        Path p = new Path();
        p.moveTo(pts[0], pts[1]);
        for (int i = 2; i < pts.length; i += 2) {
            p.lineTo(pts[i], pts[i + 1]);
        }
        return p;
    }

    private static void fill(Canvas c, Paint p, Path path) {
        p.setStyle(Paint.Style.FILL);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.STROKE);
    }

    public static void drawIcon(Canvas c, Paint p, int icon) {
        switch (icon) {
            case PLAY:
                fill(c, p, path(8, 5, 19, 12, 8, 19, 8, 5));
                break;
            case PAUSE:
                p.setStrokeWidth(3.4f);
                c.drawLine(8.5f, 5, 8.5f, 19, p);
                c.drawLine(15.5f, 5, 15.5f, 19, p);
                break;
            case PLUS:
                c.drawLine(12, 5, 12, 19, p);
                c.drawLine(5, 12, 19, 12, p);
                break;
            case CLOSE:
                c.drawLine(6, 6, 18, 18, p);
                c.drawLine(18, 6, 6, 18, p);
                break;
            case CHECK:
                c.drawPath(path(5, 13, 10, 18, 19, 7), p);
                break;
            case CHEVRON:
                c.drawPath(path(6, 9, 12, 15, 18, 9), p);
                break;
            case GEAR: {
                c.drawCircle(12, 12, 3.2f, p);
                for (int i = 0; i < 8; i++) {
                    double a = i * Math.PI / 4;
                    float x1 = 12 + 5.6f * (float) Math.cos(a);
                    float y1 = 12 + 5.6f * (float) Math.sin(a);
                    float x2 = 12 + 8.2f * (float) Math.cos(a);
                    float y2 = 12 + 8.2f * (float) Math.sin(a);
                    c.drawLine(x1, y1, x2, y2, p);
                }
                break;
            }
            case HELP:
                c.drawRoundRect(new RectF(5, 4, 19, 20), 2, 2, p);
                c.drawPath(path(9.5f, 9, 10, 7, 12, 6.4f, 14, 7,
                        14.5f, 9, 12, 11.5f, 12, 13), p);
                fill(c, p, circlePath(12, 16.6f, 1.1f));
                break;
            case UNDO:
                c.drawPath(path(9, 6, 4.5f, 10.5f, 9, 15), p);
                Path undoArc = new Path();
                undoArc.moveTo(4.5f, 10.5f);
                undoArc.cubicTo(10, 8, 18, 9, 18.5f, 15);
                undoArc.cubicTo(18.8f, 19, 15, 20, 11, 20);
                c.drawPath(undoArc, p);
                break;
            case REDO:
                c.drawPath(path(15, 6, 19.5f, 10.5f, 15, 15), p);
                Path redoArc = new Path();
                redoArc.moveTo(19.5f, 10.5f);
                redoArc.cubicTo(14, 8, 6, 9, 5.5f, 15);
                redoArc.cubicTo(5.2f, 19, 9, 20, 13, 20);
                c.drawPath(redoArc, p);
                break;
            case TRASH:
                c.drawLine(4, 7, 20, 7, p);
                c.drawPath(path(6.5f, 7, 7.5f, 20, 16.5f, 20,
                        17.5f, 7), p);
                c.drawPath(path(9.5f, 7, 9.5f, 4.5f, 14.5f, 4.5f,
                        14.5f, 7), p);
                c.drawLine(10, 11, 10.3f, 16.5f, p);
                c.drawLine(14, 11, 13.7f, 16.5f, p);
                break;
            case COPY:
                c.drawRoundRect(new RectF(9, 9, 20, 20), 2, 2, p);
                c.drawPath(path(15, 9, 15, 6, 13, 4, 6, 4, 4, 6,
                        4, 15, 6, 17, 9, 17), p);
                break;
            case SCISSORS:
            case SPLIT:
                c.drawCircle(6.5f, 6.5f, 2.8f, p);
                c.drawCircle(6.5f, 17.5f, 2.8f, p);
                c.drawLine(8.8f, 8.2f, 20, 19, p);
                c.drawLine(8.8f, 15.8f, 20, 5, p);
                break;
            case KEYFRAME:
                c.drawPath(path(12, 3.5f, 20.5f, 12, 12, 20.5f,
                        3.5f, 12, 12, 3.5f), p);
                fill(c, p, circlePath(12, 12, 1.6f));
                break;
            case CROP:
                c.drawPath(path(7, 3, 7, 17, 21, 17), p);
                c.drawPath(path(3, 7, 17, 7, 17, 21), p);
                break;
            case TEXT:
                c.drawLine(5, 5.5f, 19, 5.5f, p);
                c.drawLine(12, 5.5f, 12, 19, p);
                c.drawLine(9, 19, 15, 19, p);
                break;
            case MUSIC:
                c.drawPath(path(9, 18.5f, 9, 6, 19, 4, 19, 16), p);
                c.drawCircle(6.6f, 18.5f, 2.6f, p);
                c.drawCircle(16.6f, 16, 2.6f, p);
                break;
            case SPARKLE:
            case AI: {
                Path star = new Path();
                star.moveTo(12, 3);
                star.cubicTo(13, 8, 16, 11, 21, 12);
                star.cubicTo(16, 13, 13, 16, 12, 21);
                star.cubicTo(11, 16, 8, 13, 3, 12);
                star.cubicTo(8, 11, 11, 8, 12, 3);
                c.drawPath(star, p);
                break;
            }
            case LAYERS:
                c.drawPath(path(12, 4, 21, 9, 12, 14, 3, 9, 12, 4),
                        p);
                c.drawPath(path(3.5f, 13.5f, 12, 18, 20.5f, 13.5f),
                        p);
                c.drawPath(path(3.5f, 17.5f, 12, 22, 20.5f, 17.5f),
                        p);
                break;
            case SLIDERS:
                c.drawLine(4, 7, 20, 7, p);
                c.drawLine(4, 12, 20, 12, p);
                c.drawLine(4, 17, 20, 17, p);
                fill(c, p, circlePath(15, 7, 2.2f));
                fill(c, p, circlePath(8, 12, 2.2f));
                fill(c, p, circlePath(17, 17, 2.2f));
                break;
            case FILM:
                c.drawRoundRect(new RectF(4, 5, 20, 19), 2, 2, p);
                c.drawLine(8.5f, 5, 8.5f, 19, p);
                c.drawLine(15.5f, 5, 15.5f, 19, p);
                c.drawLine(4, 9.5f, 8.5f, 9.5f, p);
                c.drawLine(4, 14.5f, 8.5f, 14.5f, p);
                c.drawLine(15.5f, 9.5f, 20, 9.5f, p);
                c.drawLine(15.5f, 14.5f, 20, 14.5f, p);
                break;
            case MIC:
                c.drawRoundRect(new RectF(9, 3, 15, 14), 3, 3, p);
                Path micArc = new Path();
                micArc.moveTo(5.5f, 11);
                micArc.cubicTo(5.5f, 17, 18.5f, 17, 18.5f, 11);
                c.drawPath(micArc, p);
                c.drawLine(12, 17.5f, 12, 21, p);
                break;
            case IMAGE:
                c.drawRoundRect(new RectF(3.5f, 5, 20.5f, 19), 2,
                        2, p);
                c.drawCircle(8.5f, 10, 1.8f, p);
                c.drawPath(path(4, 18, 10, 12.5f, 14, 16,
                        17, 13.5f, 20.5f, 17), p);
                break;
            case GAUGE: {
                Path arc = new Path();
                arc.addArc(new RectF(4, 5, 20, 21), 180, 180);
                c.drawPath(arc, p);
                c.drawLine(12, 13, 16, 8.5f, p);
                fill(c, p, circlePath(12, 13, 1.5f));
                break;
            }
            case WAND:
                c.drawLine(5, 19, 15.5f, 8.5f, p);
                c.drawPath(path(17, 3, 17.8f, 5.7f, 20.5f, 6.5f,
                        17.8f, 7.3f, 17, 10, 16.2f, 7.3f, 13.5f,
                        6.5f, 16.2f, 5.7f, 17, 3), p);
                break;
            case CAPTION:
                c.drawRoundRect(new RectF(3, 5, 21, 19), 3, 3, p);
                c.drawLine(6.5f, 11, 13, 11, p);
                c.drawLine(15.5f, 11, 17.5f, 11, p);
                c.drawLine(6.5f, 15, 10, 15, p);
                c.drawLine(12.5f, 15, 17.5f, 15, p);
                break;
            case RATIO:
                c.drawRoundRect(new RectF(3, 7, 21, 17), 2, 2, p);
                c.drawPath(path(3, 11, 7, 7), p);
                c.drawPath(path(21, 13, 17, 17), p);
                break;
            case TRANSITION:
                c.drawRoundRect(new RectF(3, 6, 13, 18), 2, 2, p);
                c.drawRoundRect(new RectF(11, 6, 21, 18), 2, 2, p);
                break;
            case VOLUME:
                c.drawPath(path(4, 10, 8, 10, 13, 5.5f, 13, 18.5f,
                        8, 14, 4, 14, 4, 10), p);
                Path wave = new Path();
                wave.moveTo(16, 9.5f);
                wave.cubicTo(18, 11, 18, 13, 16, 14.5f);
                c.drawPath(wave, p);
                Path wave2 = new Path();
                wave2.moveTo(18.5f, 7);
                wave2.cubicTo(21.5f, 10, 21.5f, 14, 18.5f, 17);
                c.drawPath(wave2, p);
                break;
            case EYE:
                Path eye = new Path();
                eye.moveTo(2.5f, 12);
                eye.cubicTo(6, 5.5f, 18, 5.5f, 21.5f, 12);
                eye.cubicTo(18, 18.5f, 6, 18.5f, 2.5f, 12);
                c.drawPath(eye, p);
                c.drawCircle(12, 12, 3, p);
                break;
            case EYE_OFF:
                c.drawPath(path(4, 4, 20, 20), p);
                Path eyeOff = new Path();
                eyeOff.moveTo(6, 7.5f);
                eyeOff.cubicTo(9, 5.8f, 15, 5.8f, 21.5f, 12);
                eyeOff.cubicTo(18, 18.5f, 6, 18.5f, 2.5f, 12);
                eyeOff.cubicTo(3.8f, 10, 5.2f, 8.6f, 6.8f, 7.6f);
                c.drawPath(eyeOff, p);
                break;
            case HOME:
                c.drawPath(path(4, 11, 12, 4, 20, 11), p);
                c.drawPath(path(6, 9.5f, 6, 20, 18, 20, 18, 9.5f),
                        p);
                break;
            case TEMPLATE:
                c.drawRoundRect(new RectF(4, 4, 20, 20), 2, 2, p);
                c.drawLine(4, 10, 20, 10, p);
                c.drawLine(10, 10, 10, 20, p);
                break;
            case USER:
                c.drawCircle(12, 8, 3.6f, p);
                Path shoulders = new Path();
                shoulders.moveTo(5, 20.5f);
                shoulders.cubicTo(6, 15.5f, 18, 15.5f, 19, 20.5f);
                c.drawPath(shoulders, p);
                break;
            case BACKGROUND:
                c.drawRoundRect(new RectF(3, 5, 21, 19), 2, 2, p);
                c.drawLine(3, 9, 21, 9, p);
                c.drawLine(3, 15, 21, 15, p);
                c.drawLine(8, 9, 8, 15, p);
                c.drawLine(16, 9, 16, 15, p);
                break;
            case WATERMARK:
                c.drawCircle(12, 12, 8.5f, p);
                c.drawPath(path(8.5f, 15.5f, 12, 8, 15.5f, 15.5f),
                        p);
                c.drawLine(10, 13, 14, 13, p);
                break;
            case GROUP:
                c.drawRoundRect(new RectF(3.5f, 3.5f, 14, 14), 2,
                        2, p);
                c.drawRoundRect(new RectF(10, 10, 20.5f, 20.5f),
                        2, 2, p);
                break;
            case LIGHT:
                c.drawCircle(12, 10, 4.5f, p);
                c.drawLine(9.5f, 17.5f, 14.5f, 17.5f, p);
                c.drawLine(10.2f, 20.5f, 13.8f, 20.5f, p);
                for (int i = 0; i < 6; i++) {
                    double a = Math.PI * (0.15 + i * 0.14);
                    float x1 = 12 + 6.8f * (float) Math.cos(a);
                    float y1 = 10 - 6.8f * (float) Math.sin(a);
                    float x2 = 12 + 8.6f * (float) Math.cos(a);
                    float y2 = 10 - 8.6f * (float) Math.sin(a);
                    c.drawLine(x1, y1, x2, y2, p);
                }
                break;
            case BRUSH:
                c.drawPath(path(15, 4, 20, 9, 11, 18, 6, 13, 15, 4),
                        p);
                c.drawPath(path(6, 13, 4, 20, 11, 18), p);
                break;
            case HD:
                c.drawRoundRect(new RectF(3, 6, 21, 18), 2.5f,
                        2.5f, p);
                c.drawPath(path(7, 9.5f, 7, 14.5f), p);
                c.drawPath(path(10.5f, 9.5f, 10.5f, 14.5f), p);
                c.drawLine(7, 12, 10.5f, 12, p);
                c.drawPath(path(13.5f, 9.5f, 15.5f, 9.5f, 17,
                        12, 15.5f, 14.5f, 13.5f, 14.5f, 13.5f,
                        9.5f), p);
                break;
            case CURVE: {
                Path curve = new Path();
                curve.moveTo(4, 18);
                curve.cubicTo(9, 18, 10, 6, 15, 6);
                curve.cubicTo(18, 6, 19, 8, 20, 8);
                c.drawPath(curve, p);
                c.drawLine(4, 21, 20, 21, p);
                break;
            }
            case ROTATE: {
                Path arc = new Path();
                arc.addArc(new RectF(5, 5, 19, 19), -60, 300);
                c.drawPath(arc, p);
                c.drawPath(path(18.5f, 3.5f, 19.2f, 8, 14.8f,
                        7.2f), p);
                break;
            }
            case FLIP:
                c.drawPath(path(12, 4, 12, 20), p);
                c.drawPath(path(9, 7, 4.5f, 12, 9, 17, 9, 7), p);
                c.drawPath(path(15, 7, 19.5f, 12, 15, 17, 15, 7),
                        p);
                break;
            case SHARE:
                c.drawPath(path(12, 15, 12, 4), p);
                c.drawPath(path(7.5f, 8, 12, 3.5f, 16.5f, 8), p);
                c.drawPath(path(5, 13, 5, 20, 19, 20, 19, 13), p);
                break;
            case DOWNLOAD:
                c.drawPath(path(12, 4, 12, 15), p);
                c.drawPath(path(7.5f, 11, 12, 15.5f, 16.5f, 11),
                        p);
                c.drawPath(path(5, 19.5f, 19, 19.5f), p);
                break;
            default:
                c.drawCircle(12, 12, 7, p);
                break;
        }
    }

    private static Path circlePath(float cx, float cy, float r) {
        Path p = new Path();
        p.addCircle(cx, cy, r, Path.Direction.CW);
        return p;
    }
}
