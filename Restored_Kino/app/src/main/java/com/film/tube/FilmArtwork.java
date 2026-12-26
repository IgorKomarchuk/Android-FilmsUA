package com.film.tube;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/** An original night landscape for missing artwork. The same title keeps the same palette. */
final class FilmArtwork extends Drawable {
    private static final int[][] PALETTES = {
        {0xff172044, 0xff8065b4, 0xffff947a, 0xffffd9a5, 0xff442957},
        {0xff062337, 0xff146674, 0xff72caba, 0xffe4fff3, 0xff124053},
        {0xff151532, 0xff5e428e, 0xffcc76af, 0xffffefdb, 0xff35234f},
        {0xff451839, 0xffae4056, 0xffffb26d, 0xffffefbc, 0xff622642},
        {0xff0f2035, 0xff345689, 0xffa1c2ee, 0xfff2f8ff, 0xff1d3452}
    };
    private final int seed;
    private final int[] palette;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    FilmArtwork(String key) {
        seed = HomeContent.artSeed(key);
        palette = PALETTES[seed % PALETTES.length];
    }

    @Override public void draw(Canvas canvas) {
        float w = getBounds().width(), h = getBounds().height();
        if (w <= 0 || h <= 0) return;
        int saved = canvas.save();
        canvas.translate(getBounds().left, getBounds().top);
        paint.setShader(new LinearGradient(0,0,0,h, new int[]{palette[0],palette[1],palette[2],palette[0]},
                new float[]{0f, .38f, .69f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(0,0,w,h,paint);
        paint.setShader(null);
        paint.setColor(0x9affffff);
        for (int i=1; i<=26; i++) {
            canvas.drawCircle(((seed % 97 + 37*i) % 97)/97f*w,
                    ((seed % 43 + i*i*13) % 43)/100f*h, Math.max(.8f,h/450f), paint);
        }
        paint.setColor(palette[3]);
        float cx = w*(w>h ? .73f : .38f + (seed%36)/100f);
        float cy = h*.34f;
        float radius = Math.min(w,h)*.15f;
        int scene = seed % 5;
        if (scene == 4) {
            canvas.save();
            canvas.rotate(-22, cx, cy);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(radius * .10f);
            canvas.drawOval(cx - radius*1.9f,cy - radius*.36f,cx+radius*1.9f,cy+radius*.36f,paint);
            paint.setStyle(Paint.Style.FILL);
            canvas.restore();
        }
        canvas.drawCircle(cx,cy,radius,paint);
        if (scene == 0 || scene == 1) {
            for (int layer=0; layer<3; layer++) {
                float block=w/(layer==0 ? 16f : 10f);
                for (int i=0;i*block < w;i++) {
                    float top=h*(.37f + layer*.15f + ((seed % 19 + 13*i + layer*3) % 19)/80f);
                    paint.setColor(layer==0 ? palette[4] : layer==1 ? 0xff191c32 : 0xff0d1020);
                    canvas.drawRect(i*block,top,(i+1)*block+1,h,paint);
                    paint.setColor(0x99ffe8ad);
                    for (int floor=0;floor<5;floor++) {
                        if ((i+floor*2+seed%7)%3==0) continue;
                        float y=top+(floor+1)*h*.03f;
                        canvas.drawRect((i+.2f)*block,y,(i+.34f)*block,y+h*.01f,paint);
                    }
                }
            }
            canvas.restoreToCount(saved);
            return;
        }
        for (int layer=0; layer<3; layer++) {
            paint.setColor(layer==0 ? palette[4] : layer==1 ? 0xff191c32 : 0xff0d1020);
            path.reset();
            path.moveTo(0,h);
            for (int i=0; i<=16; i++) {
                double ridge=.49 + layer*.15 + .10*Math.sin(i*.57+seed*.021+layer*1.84)
                        + .046*Math.sin(i*2.2+layer*2+seed);
                path.lineTo(w*i/16f,h*(float)ridge);
            }
            path.lineTo(w,h);
            path.close();
            canvas.drawPath(path,paint);
        }
        canvas.restoreToCount(saved);
    }

    @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
}
