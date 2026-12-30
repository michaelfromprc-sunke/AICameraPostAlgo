package com.example.aicamerapostalgo;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ThumbnailUtils;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.util.Size;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

final class PhotoStore {
    interface Callback {
        void onSaved(Uri uri, Bitmap upright);
        void onError(Exception error);
    }

    static Bitmap loadThumbnail(Context context, Uri uri, int size) throws IOException {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return context.getContentResolver().loadThumbnail(uri, new Size(size, size), null);
        }

        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            BitmapFactory.decodeStream(input, null, options);
        }
        options.inJustDecodeBounds = false;
        options.inSampleSize = 1;
        while (Math.min(options.outWidth, options.outHeight) / options.inSampleSize >= 2 * size) {
            options.inSampleSize *= 2;
        }
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            Bitmap sampled = BitmapFactory.decodeStream(input, null, options);
            if (sampled == null) {
                throw new IOException("Could not decode the saved photo");
            }
            return ThumbnailUtils.extractThumbnail(sampled, size, size,
                    ThumbnailUtils.OPTIONS_RECYCLE_INPUT);
        }
    }

    static void save(Context context, byte[] jpeg, int rotation, boolean mirror, Callback callback) {
        try {
            Bitmap decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
            Matrix transform = new Matrix();
            transform.postRotate(rotation);
            if (mirror) {
                transform.postScale(-1, 1, decoded.getWidth() / 2f, decoded.getHeight() / 2f);
            }

            Bitmap upright = Bitmap.createBitmap(decoded, 0, 0, decoded.getWidth(), decoded.getHeight(), transform, true);
            if (upright != decoded) {
                decoded.recycle();
            }

            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME, "IMG_" + System.currentTimeMillis() + ".jpg");
            values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            if (Build.VERSION.SDK_INT >= 29) {
                values.put(MediaStore.Images.Media.RELATIVE_PATH, "DCIM/Camera");
                values.put(MediaStore.Images.Media.IS_PENDING, 1);
            }

            Uri uri = context.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (uri == null) {
                throw new IllegalStateException("无法创建照片记录");
            }
            try (OutputStream output = context.getContentResolver().openOutputStream(uri)) {
                if (output == null) {
                    throw new IllegalStateException("无法写入照片");
                }
                upright.compress(Bitmap.CompressFormat.JPEG, 95, output);
            }

            if (Build.VERSION.SDK_INT >= 29) {
                values.clear();
                values.put(MediaStore.Images.Media.IS_PENDING, 0);
                context.getContentResolver().update(uri, values, null, null);
            }
            callback.onSaved(uri, upright);
        } catch (Exception error) {
            callback.onError(error);
        }
    }
}
