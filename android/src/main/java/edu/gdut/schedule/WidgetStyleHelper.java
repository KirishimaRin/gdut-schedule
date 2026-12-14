package edu.gdut.schedule;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.view.View;
import android.widget.RemoteViews;

import java.io.File;

final class WidgetStyleHelper {
    static final String WIDGET_BG_FILENAME = "widget_bg.jpg";
    static final String WIDGET_BG_SOURCE_FILENAME = "widget_bg_source.jpg";
    static final String WIDGET_BG_DRAFT_FILENAME = "widget_bg_draft.jpg";

    private WidgetStyleHelper() {}

    static File widgetBgFile(Context context) {
        return new File(context.getApplicationContext().getFilesDir(), WIDGET_BG_FILENAME);
    }

    static File widgetBgSourceFile(Context context) {
        return new File(context.getApplicationContext().getFilesDir(), WIDGET_BG_SOURCE_FILENAME);
    }

    static File widgetBgDraftFile(Context context) {
        return new File(context.getApplicationContext().getFilesDir(), WIDGET_BG_DRAFT_FILENAME);
    }

    static void applyWidgetBackground(
        Context context,
        RemoteViews views,
        int rootId,
        int bgImageId,
        int scrimId
    ) {
        if (context == null || views == null) return;
        int bgOpacity = WidgetDataStore.getWidgetBgOpacity(context);
        File bgFile = widgetBgFile(context);
        boolean hasImage = WidgetDataStore.isWidgetBgEnabled(context) && bgFile.exists();

        if (hasImage) {
            Bitmap bitmap = decodeRoundedBitmap(bgFile);
            if (bitmap != null) {
                views.setViewVisibility(bgImageId, View.VISIBLE);
                views.setImageViewBitmap(bgImageId, bitmap);
                views.setInt(bgImageId, "setImageAlpha", 255);
                int veilAlpha = Math.round((bgOpacity * 0.42f) * 2.55f);
                views.setViewVisibility(scrimId, veilAlpha > 0 ? View.VISIBLE : View.GONE);
                views.setInt(scrimId, "setImageAlpha", veilAlpha);
                return;
            }
        }

        views.setViewVisibility(bgImageId, View.GONE);
        int cardAlpha = Math.round(bgOpacity * 2.55f);
        views.setViewVisibility(scrimId, cardAlpha > 0 ? View.VISIBLE : View.GONE);
        views.setInt(scrimId, "setImageAlpha", cardAlpha);
    }

    static void applyRowBackground(Context context, RemoteViews views, int rowBgImageId) {
        if (context == null || views == null) return;
        int opacity = WidgetDataStore.getWidgetBgOpacity(context);
        int alpha = Math.round(opacity * 2.55f);
        views.setViewVisibility(rowBgImageId, alpha > 0 ? View.VISIBLE : View.GONE);
        views.setInt(rowBgImageId, "setImageAlpha", alpha);
    }

    static void applyBottomFade(Context context, RemoteViews views, int fadeImageId) {
        if (context == null || views == null) return;
        int opacity = WidgetDataStore.getWidgetBgOpacity(context);
        boolean hasImage =
            WidgetDataStore.isWidgetBgEnabled(context) && widgetBgFile(context).exists();
        int fadeAlpha = hasImage
            ? Math.max(100, Math.round((opacity * 0.6f) * 2.55f))
            : Math.round(opacity * 2.55f);
        views.setViewVisibility(fadeImageId, fadeAlpha > 0 ? View.VISIBLE : View.GONE);
        views.setInt(fadeImageId, "setImageAlpha", fadeAlpha);
    }

    static void applyStaticRowOpacity(Context context, RemoteViews views, int viewId) {
        if (context == null || views == null) return;
        int opacity = WidgetDataStore.getWidgetBgOpacity(context);
        boolean hasImage =
            WidgetDataStore.isWidgetBgEnabled(context) && widgetBgFile(context).exists();
        if (!hasImage && opacity >= 95) {
            return;
        }
        if (opacity <= 0) {
            views.setInt(viewId, "setBackgroundColor", android.graphics.Color.TRANSPARENT);
            return;
        }
        boolean isNight =
            (context.getResources().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        views.setInt(
            viewId,
            "setBackgroundColor",
            android.graphics.Color.argb(
                Math.round(opacity * 2.55f),
                isNight ? 43 : 228,
                isNight ? 52 : 237,
                isNight ? 68 : 250
            )
        );
    }

    private static Bitmap decodeRoundedBitmap(File file) {
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            int maxDim = Math.max(opts.outWidth, opts.outHeight);
            int sample = 1;
            while (maxDim / sample > 400) {
                sample *= 2;
            }
            BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
            decodeOpts.inSampleSize = sample;
            Bitmap raw = BitmapFactory.decodeFile(file.getAbsolutePath(), decodeOpts);
            if (raw == null) return null;
            try {
                int w = raw.getWidth();
                int h = raw.getHeight();
                Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(out);
                Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                float radius = Math.min(w, h) * 0.11f;
                canvas.drawRoundRect(new RectF(0, 0, w, h), radius, radius, paint);
                paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
                canvas.drawBitmap(raw, 0, 0, paint);
                return out;
            } finally {
                raw.recycle();
            }
        } catch (Exception ignored) {
            return null;
        }
    }
}
