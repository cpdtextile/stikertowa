package com.mada.ziptowasticker;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class MainActivity extends AppCompatActivity {

    private EditText etPackName;
    private CheckBox cbOutline;
    private Button btnPickZip;
    private TextView tvStatus, tvPreviewTitle;
    private ProgressBar progressBar;
    private LinearLayout llPackButtons;
    private GridLayout gridPreview;

    private static class StickerItem {
        String packId;
        String fileName;
        File file;
        String emoji = "😄";
        StickerItem(String packId, String fileName, File file) {
            this.packId = packId;
            this.fileName = fileName;
            this.file = file;
        }
    }

    private final List<String> currentPackIds = new ArrayList<>();
    private final List<StickerItem> currentItems = new ArrayList<>();

    private final ActivityResultLauncher<String[]> zipPicker = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(),
            uri -> {
                if (uri != null) processZipInBackground(uri);
            }
    );

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        etPackName = findViewById(R.id.etPackName);
        cbOutline = findViewById(R.id.cbOutline);
        btnPickZip = findViewById(R.id.btnPickZip);
        tvStatus = findViewById(R.id.tvStatus);
        tvPreviewTitle = findViewById(R.id.tvPreviewTitle);
        progressBar = findViewById(R.id.progressBar);
        llPackButtons = findViewById(R.id.llPackButtons);
        gridPreview = findViewById(R.id.gridPreview);

        btnPickZip.setOnClickListener(v -> zipPicker.launch(new String[]{"application/zip", "application/x-zip-compressed", "*/*"}));
    }

    private void processZipInBackground(Uri zipUri) {
        btnPickZip.setEnabled(false);
        progressBar.setVisibility(View.VISIBLE);
        llPackButtons.removeAllViews();
        gridPreview.removeAllViews();
        tvPreviewTitle.setVisibility(View.GONE);
        tvStatus.setText("Memproses & mengonversi gambar...");
        boolean addOutline = cbOutline.isChecked();

        new Thread(() -> {
            currentPackIds.clear();
            currentItems.clear();
            SharedPreferences prefs = getSharedPreferences("pack_prefs", MODE_PRIVATE);
            String baseName = etPackName.getText().toString().trim();
            if (baseName.isEmpty()) baseName = "Stiker Tele";
            long ts = System.currentTimeMillis();

            try {
                List<byte[]> rawImages = new ArrayList<>();
                InputStream is = getContentResolver().openInputStream(zipUri);
                ZipInputStream zis = new ZipInputStream(is);
                ZipEntry entry;
                while ((entry = zis.getNextEntry()) != null) {
                    String name = entry.getName().toLowerCase();
                    if (!entry.isDirectory() && !name.contains("__macosx") &&
                            (name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".webp"))) {
                        ByteArrayOutputStream baos = new ByteArrayOutputStream();
                        byte[] buf = new byte[4096];
                        int len;
                        while ((len = zis.read(buf)) > 0) baos.write(buf, 0, len);
                        rawImages.add(baos.toByteArray());
                    }
                    zis.closeEntry();
                }
                zis.close();

                if (rawImages.size() < 3) {
                    runOnUiThread(() -> {
                        progressBar.setVisibility(View.GONE);
                        btnPickZip.setEnabled(true);
                        tvStatus.setText("Hanya ditemukan " + rawImages.size() + " gambar. WhatsApp butuh minimal 3 stiker.");
                    });
                    return;
                }

                // Auto Split setiap 30 stiker
                int total = rawImages.size();
                int partCount = (int) Math.ceil(total / 30.0);
                SharedPreferences.Editor ed = prefs.edit();
                String existingAll = prefs.getString("all_pack_ids", "");
                List<String> allIdsList = new ArrayList<>();
                if (!existingAll.isEmpty()) {
                    for (String s : existingAll.split(",")) if (!s.isEmpty()) allIdsList.add(s);
                }

                for (int p = 0; p < partCount; p++) {
                    int start = p * 30;
                    int end = Math.min(start + 30, total);
                    String packId = "pack_" + ts + "_" + (p + 1);
                    String packName = partCount > 1 ? baseName + " Part " + (p + 1) : baseName;
                    File dir = new File(getFilesDir(), "stickers/" + packId);
                    dir.mkdirs();

                    List<String> fileNames = new ArrayList<>();
                    for (int i = start; i < end; i++) {
                        Bitmap orig = BitmapFactory.decodeByteArray(rawImages.get(i), 0, rawImages.get(i).length);
                        if (orig != null) {
                            String outName = String.format("sticker_%02d.webp", (i - start + 1));
                            File outFile = new File(dir, outName);
                            saveAsWhatsAppSticker(orig, outFile, 512, 100 * 1024, addOutline);
                            if (i == start) {
                                saveAsTrayIcon(orig, new File(dir, "tray.png"));
                            }
                            orig.recycle();
                            fileNames.add(outName);
                            currentItems.add(new StickerItem(packId, outName, outFile));
                            ed.putString("emoji_" + packId + "_" + outName, "😄");
                        }
                    }

                    if (fileNames.size() >= 3) {
                        currentPackIds.add(packId);
                        allIdsList.add(packId);
                        ed.putString("name_" + packId, packName);
                        ed.putString("files_" + packId, TextUtils.join(",", fileNames));
                        ed.putString("ver_" + packId, "1");
                    }
                }
                ed.putString("all_pack_ids", TextUtils.join(",", allIdsList));
                ed.apply();

                runOnUiThread(() -> {
                    progressBar.setVisibility(View.GONE);
                    btnPickZip.setEnabled(true);
                    tvStatus.setText("Berhasil mengonversi " + currentItems.size() + " stiker menjadi " + currentPackIds.size() + " pack!");
                    renderPackButtons(prefs);
                    renderPreviewGrid();
                });

            } catch (Exception e) {
                runOnUiThread(() -> {
                    progressBar.setVisibility(View.GONE);
                    btnPickZip.setEnabled(true);
                    tvStatus.setText("Gagal memproses ZIP: " + e.getMessage());
                });
            }
        }).start();
    }

    private void renderPackButtons(SharedPreferences prefs) {
        llPackButtons.removeAllViews();
        for (String packId : currentPackIds) {
            String packName = prefs.getString("name_" + packId, "Stiker Tele");
            Button btn = new Button(this);
            btn.setText("Tambahkan \"" + packName + "\" ke WhatsApp");
            btn.setAllCaps(false);
            btn.setTextColor(Color.WHITE);
            btn.setTypeface(null, Typeface.BOLD);
            btn.setBackgroundResource(R.drawable.btn_glass_primary);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
            lp.topMargin = dp(8);
            btn.setLayoutParams(lp);
            btn.setOnClickListener(v -> addPackToWhatsApp(packId, packName));
            llPackButtons.addView(btn);
        }
    }

    private void renderPreviewGrid() {
        gridPreview.removeAllViews();
        tvPreviewTitle.setVisibility(currentItems.isEmpty() ? View.GONE : View.VISIBLE);
        int cellSize = (getResources().getDisplayMetrics().widthPixels - dp(72)) / 4;

        for (StickerItem item : currentItems) {
            ImageView iv = new ImageView(this);
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = cellSize;
            lp.height = cellSize;
            lp.setMargins(dp(4), dp(4), dp(4), dp(4));
            iv.setLayoutParams(lp);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setBackgroundResource(R.drawable.bg_glass_input);
            iv.setPadding(dp(4), dp(4), dp(4), dp(4));

            Bitmap bmp = BitmapFactory.decodeFile(item.file.getAbsolutePath());
            if (bmp != null) iv.setImageBitmap(bmp);

            iv.setOnClickListener(v -> showEditDialog(item));
            gridPreview.addView(iv);
        }
    }

    private void showEditDialog(StickerItem item) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(12), dp(20), dp(8));

        EditText etText = new EditText(this);
        etText.setHint("Teks meme di bawah stiker (opsional)");
        box.addView(etText);

        EditText etEmoji = new EditText(this);
        etEmoji.setHint("Emoji asosiasi (contoh: 😂)");
        etEmoji.setText(item.emoji);
        box.addView(etEmoji);

        new AlertDialog.Builder(this)
                .setTitle("Edit Stiker")
                .setView(box)
                .setPositiveButton("Simpan", (d, w) -> {
                    String txt = etText.getText().toString().trim();
                    String emo = etEmoji.getText().toString().trim();
                    if (!emo.isEmpty()) {
                        item.emoji = emo;
                        getSharedPreferences("pack_prefs", MODE_PRIVATE).edit()
                                .putString("emoji_" + item.packId + "_" + item.fileName, emo)
                                .apply();
                    }
                    if (!txt.isEmpty()) {
                        try {
                            Bitmap bmp = BitmapFactory.decodeFile(item.file.getAbsolutePath()).copy(Bitmap.Config.ARGB_8888, true);
                            drawMemeText(bmp, txt.toUpperCase());
                            saveBitmapAsWebP(bmp, item.file, 100 * 1024);
                            bmp.recycle();
                            renderPreviewGrid();
                            Toast.makeText(this, "Stiker diperbarui!", Toast.LENGTH_SHORT).show();
                        } catch (Exception e) {
                            Toast.makeText(this, "Gagal edit: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton("Hapus", (d, w) -> {
                    SharedPreferences prefs = getSharedPreferences("pack_prefs", MODE_PRIVATE);
                    String csv = prefs.getString("files_" + item.packId, "");
                    List<String> list = new ArrayList<>();
                    for (String f : csv.split(",")) if (!f.isEmpty() && !f.equals(item.fileName)) list.add(f);
                    prefs.edit().putString("files_" + item.packId, TextUtils.join(",", list)).apply();
                    item.file.delete();
                    currentItems.remove(item);
                    renderPreviewGrid();
                })
                .setNeutralButton("Batal", null)
                .show();
    }

    private void drawMemeText(Bitmap bmp, String text) {
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(56f);
        p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(10f);
        p.setColor(Color.BLACK);
        c.drawText(text, bmp.getWidth() / 2f, bmp.getHeight() - 36f, p);

        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.WHITE);
        c.drawText(text, bmp.getWidth() / 2f, bmp.getHeight() - 36f, p);
    }

    private void saveAsWhatsAppSticker(Bitmap orig, File outFile, int targetSize, int maxBytes, boolean outline) throws Exception {
        Bitmap canvasBmp = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(canvasBmp);
        int pad = outline ? 18 : 0;
        int avail = targetSize - pad * 2;
        float scale = Math.min((float) avail / orig.getWidth(), (float) avail / orig.getHeight());
        int w = Math.round(orig.getWidth() * scale);
        int h = Math.round(orig.getHeight() * scale);
        Bitmap scaled = Bitmap.createScaledBitmap(orig, w, h, true);
        float left = (targetSize - w) / 2f;
        float top = (targetSize - h) / 2f;

        if (outline) {
            Paint wp = new Paint(Paint.ANTI_ALIAS_FLAG);
            wp.setColor(Color.WHITE);
            wp.setStyle(Paint.Style.FILL);
            canvas.drawRoundRect(left - 10, top - 10, left + w + 10, top + h + 10, 28, 28, wp);
        }
        canvas.drawBitmap(scaled, left, top, null);
        if (scaled != orig) scaled.recycle();

        saveBitmapAsWebP(canvasBmp, outFile, maxBytes);
        canvasBmp.recycle();
    }

    private void saveBitmapAsWebP(Bitmap bmp, File outFile, int maxBytes) throws Exception {
        Bitmap.CompressFormat format = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                ? Bitmap.CompressFormat.WEBP_LOSSY : Bitmap.CompressFormat.WEBP;
        int quality = 90;
        byte[] data;
        do {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            bmp.compress(format, quality, baos);
            data = baos.toByteArray();
            quality -= 10;
        } while (data.length > maxBytes && quality >= 20);
        try (FileOutputStream fos = new FileOutputStream(outFile)) {
            fos.write(data);
        }
    }

    private void saveAsTrayIcon(Bitmap orig, File trayFile) throws Exception {
        int size = 96;
        Bitmap canvasBmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(canvasBmp);
        float scale = Math.min((float) size / orig.getWidth(), (float) size / orig.getHeight());
        int w = Math.round(orig.getWidth() * scale);
        int h = Math.round(orig.getHeight() * scale);
        Bitmap scaled = Bitmap.createScaledBitmap(orig, w, h, true);
        canvas.drawBitmap(scaled, (size - w) / 2f, (size - h) / 2f, null);
        if (scaled != orig) scaled.recycle();
        try (FileOutputStream fos = new FileOutputStream(trayFile)) {
            canvasBmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
        }
        canvasBmp.recycle();
    }

    private void addPackToWhatsApp(String packId, String packName) {
        Intent intent = new Intent();
        intent.setAction("com.whatsapp.intent.action.ENABLE_STICKER_PACK");
        intent.putExtra("sticker_pack_id", packId);
        intent.putExtra("sticker_pack_authority", BuildConfig.CONTENT_PROVIDER_AUTHORITY);
        intent.putExtra("sticker_pack_name", packName);
        try {
            startActivityForResult(intent, 200);
        } catch (Exception e) {
            Toast.makeText(this, "WhatsApp tidak ditemukan di HP ini.", Toast.LENGTH_LONG).show();
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
