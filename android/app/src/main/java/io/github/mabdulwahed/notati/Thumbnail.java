package io.github.mabdulwahed.notati;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.util.Base64;
import java.io.ByteArrayOutputStream;

/** A small square picture for a link's card. */
final class Thumbnail {

    private static final int SIDE = 216; // 72dp on a dense screen

    private Thumbnail() {}

    /** The middle of the picture as a data: address, or null when Android can't read it. */
    static String of(byte[] picture) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(picture, 0, picture.length, options);
        int shortest = Math.min(options.outWidth, options.outHeight);
        if (shortest <= 0) return null;
        options.inJustDecodeBounds = false;
        options.inSampleSize = Math.max(1, Integer.highestOneBit(shortest / SIDE)); // never the whole of a large picture in memory
        Bitmap full = BitmapFactory.decodeByteArray(picture, 0, picture.length, options);
        if (full == null) return null;
        int side = Math.min(full.getWidth(), full.getHeight());
        int x = (full.getWidth() - side) / 2;
        int y = (full.getHeight() - side) / 2;
        Bitmap small = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(small);
        canvas.drawColor(Color.WHITE); // JPEG has no transparency
        canvas.drawBitmap(full, new Rect(x, y, x + side, y + side), new Rect(0, 0, SIDE, SIDE), new Paint(Paint.FILTER_BITMAP_FLAG));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        small.compress(Bitmap.CompressFormat.JPEG, 80, out);
        full.recycle();
        small.recycle();
        return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
    }
}
