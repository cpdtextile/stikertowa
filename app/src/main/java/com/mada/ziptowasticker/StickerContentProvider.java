package com.mada.ziptowasticker;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.UriMatcher;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

public class StickerContentProvider extends ContentProvider {

    private static final int METADATA = 1;
    private static final int METADATA_SINGLE = 2;
    private static final int STICKERS = 3;
    private static final int STICKER_ASSET = 4;

    private final UriMatcher matcher = new UriMatcher(UriMatcher.NO_MATCH);

    @Override
    public boolean onCreate() {
        String auth = BuildConfig.CONTENT_PROVIDER_AUTHORITY;
        matcher.addURI(auth, "metadata", METADATA);
        matcher.addURI(auth, "metadata/*", METADATA_SINGLE);
        matcher.addURI(auth, "stickers/*", STICKERS);
        matcher.addURI(auth, "stickers_asset/*/*", STICKER_ASSET);
        return true;
    }

    @Nullable
    @Override
    public Cursor query(@NonNull Uri uri, @Nullable String[] projection, @Nullable String selection,
                        @Nullable String[] selectionArgs, @Nullable String sortOrder) {
        int code = matcher.match(uri);
        if (code == METADATA) {
            return getPackMetadataCursor(uri, null);
        } else if (code == METADATA_SINGLE) {
            return getPackMetadataCursor(uri, uri.getLastPathSegment());
        } else if (code == STICKERS) {
            return getStickersCursor(uri, uri.getLastPathSegment());
        }
        return null;
    }

    private Cursor getPackMetadataCursor(Uri uri, @Nullable String targetPackId) {
        Context ctx = getContext();
        SharedPreferences prefs = ctx.getSharedPreferences("pack_prefs", Context.MODE_PRIVATE);
        String packIdsCsv = prefs.getString("all_pack_ids", "");

        String[] cols = new String[]{
                "sticker_pack_identifier",
                "sticker_pack_name",
                "sticker_pack_publisher",
                "sticker_pack_icon",
                "android_play_store_link",
                "ios_app_download_link",
                "sticker_pack_publisher_email",
                "sticker_pack_publisher_website",
                "sticker_pack_privacy_policy_website",
                "sticker_pack_license_agreement_website",
                "image_data_version",
                "avoid_cache",
                "animated_sticker_pack"
        };
        MatrixCursor cursor = new MatrixCursor(cols);

        if (!packIdsCsv.isEmpty()) {
            for (String id : packIdsCsv.split(",")) {
                if (id.isEmpty()) continue;
                if (targetPackId != null && !id.equals(targetPackId)) continue;
                String name = prefs.getString("name_" + id, "Stiker Tele");
                cursor.addRow(new Object[]{
                        id,
                        name,
                        "ZipToWASticker",
                        "tray.png",
                        "", "", "", "", "", "",
                        prefs.getString("ver_" + id, "1"),
                        1,
                        0
                });
            }
        }
        cursor.setNotificationUri(ctx.getContentResolver(), uri);
        return cursor;
    }

    private Cursor getStickersCursor(Uri uri, String packId) {
        Context ctx = getContext();
        SharedPreferences prefs = ctx.getSharedPreferences("pack_prefs", Context.MODE_PRIVATE);
        String filesCsv = prefs.getString("files_" + packId, "");

        String[] cols = new String[]{"sticker_file_name", "sticker_emoji"};
        MatrixCursor cursor = new MatrixCursor(cols);

        if (!filesCsv.isEmpty()) {
            for (String f : filesCsv.split(",")) {
                if (f.isEmpty()) continue;
                String emoji = prefs.getString("emoji_" + packId + "_" + f, "😄");
                cursor.addRow(new Object[]{f, emoji});
            }
        }
        cursor.setNotificationUri(ctx.getContentResolver(), uri);
        return cursor;
    }

    @Nullable
    @Override
    public ParcelFileDescriptor openFile(@NonNull Uri uri, @NonNull String mode) throws FileNotFoundException {
        List<String> segments = uri.getPathSegments();
        if (segments.size() >= 3 && "stickers_asset".equals(segments.get(0))) {
            String packId = segments.get(1);
            String fileName = segments.get(2);
            File file = new File(getContext().getFilesDir(), "stickers/" + packId + "/" + fileName);
            if (!file.exists()) {
                throw new FileNotFoundException("Asset not found: " + file.getAbsolutePath());
            }
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
        }
        throw new FileNotFoundException("Invalid URI: " + uri);
    }

    @Nullable
    @Override
    public String getType(@NonNull Uri uri) {
        int code = matcher.match(uri);
        if (code == METADATA) return "vnd.android.cursor.dir/vnd." + BuildConfig.CONTENT_PROVIDER_AUTHORITY + ".metadata";
        if (code == METADATA_SINGLE) return "vnd.android.cursor.item/vnd." + BuildConfig.CONTENT_PROVIDER_AUTHORITY + ".metadata";
        if (code == STICKERS) return "vnd.android.cursor.dir/vnd." + BuildConfig.CONTENT_PROVIDER_AUTHORITY + ".stickers";
        if (code == STICKER_ASSET) return uri.toString().endsWith(".png") ? "image/png" : "image/webp";
        return null;
    }

    @Nullable @Override public Uri insert(@NonNull Uri uri, @Nullable ContentValues values) { return null; }
    @Override public int delete(@NonNull Uri uri, @Nullable String selection, @Nullable String[] selectionArgs) { return 0; }
    @Override public int update(@NonNull Uri uri, @Nullable ContentValues values, @Nullable String selection, @Nullable String[] selectionArgs) { return 0; }
}
