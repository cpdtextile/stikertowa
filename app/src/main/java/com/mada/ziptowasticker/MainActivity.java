package com.mada.ziptowasticker;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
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

    public static final String PACK_ID = "tele_pack_1";
    public static final String PACK_PUBLISHER = "ZipToWASticker";

    private EditText etPackName;
    private Button btnPickZip, btnAddToWA;
    private TextView tvStatus;
    private ProgressBar progressBar;

    private final ActivityResultLauncher<String[]> zipPicker = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(),
            uri -> {
                if (uri != null) {
                    processZipInBackground(uri);
                }
            }
    );

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        etPackName = findViewById(R.id.etPackName);
        btnPickZip = findViewById(R.id.btnPickZip);
        btnAddToWA = findViewById(R.id.btnAddToWA);
        tvStatus = findViewById(R.id.tvStatus);
        progressBar = findViewById(R.id.progressBar);

        btnPickZip.setOnClickListener(v -> zipPicker.launch(new String[]{"application/zip", "application/x-zip-compressed", "*/*"}));
        btnAddToWA.setOnClickListener(v -> addPackToWhatsApp());
    }

    private void processZipInBackground(Uri zipUri) {
        btnPickZip.setEnabled(false);
        btnAddToWA.setEnabled(false);
        btnAddToWA.setAlpha(0.5f);
        progressBar.setVisibility(View.VISIBLE);
        tvStatus.setText("Memproses & mengonversi gambar...");

        new Thread(() -> {
            List<String> convertedFiles = new ArrayList<>();
            try {
                File stickerDir = new File(getFilesDir(), "stickers/" + PACK_ID);
                if (stickerDir.exists()) {
                    File[] old = stickerDir.listFiles();
                    if (old != null) for (File f : old) f.delete();
                } else {
                    stickerDir.mkdirs();
                }

                InputStream is = getContentResolver().openInputStream(zipUri);
                ZipInputStream zis = new ZipInputStream(is);
                ZipEntry entry;
                int count = 0;

                while ((entry = zis.getNextEntry()) != null && count < 30) {
                    String name = entry.getName().toLowerCase();
                    if (!entry.isDirectory() && !name.contains("__macosx") &&
                            (name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".webp"))) {
                        Bitmap orig = BitmapFactory.decodeStream(zis);
                        if (orig != null) {
                            count++;
                            String outName = String.format("sticker_%02d.webp", count);
                            File outFile = new File(stickerDir, outName);
                            saveAsWhatsAppSticker(orig, outFile, 512, 100 * 1024);
                            convertedFiles.add(outName);

                            // Save tray icon from first image (96x96 PNG)
                            if (count == 1) {
                                File trayFile = new File(stickerDir, "tray.png");
                                saveAsTrayIcon(orig, trayFile);
                            }
                            orig.recycle();
                        }
                    }
                    zis.closeEntry();
                }
                zis.close();

                // Save metadata for ContentProvider
                String packName = etPackName.getText().toString().trim();
                if (packName.isEmpty()) packName = "Stiker Tele";
                getSharedPreferences("pack_prefs", MODE_PRIVATE)
                        .edit()
                        .putString("pack_name", packName)
                        .putInt("sticker_count", count)
                        .apply();

                final int finalCount = count;
                runOnUiThread(() -> {
                    progressBar.setVisibility(View.GONE);
                    btnPickZip.setEnabled(true);
                    if (finalCount >= 3) {
                        tvStatus.setText("Berhasil mengonversi " + finalCount + " stiker (512x512 WebP)! Siap ditambah ke WhatsApp.");
                        btnAddToWA.setEnabled(true);
                        btnAddToWA.setAlpha(1.0f);
                    } else {
                        tvStatus.setText("Hanya ditemukan " + finalCount + " gambar. WhatsApp butuh minimal 3 stiker per pack.");
                        btnAddToWA.setEnabled(false);
                        btnAddToWA.setAlpha(0.5f);
                    }
                });

            } catch (Exception e) {
                runOnUiThread(() -> {
                    progressBar.setVisibility(View.GONE);
                    btnPickZip.setEnabled(true);
                    btnAddToWA.setEnabled(false);
                    btnAddToWA.setAlpha(0.5f);
                    tvStatus.setText("Gagal memproses ZIP: " + e.getMessage());
                });
            }
        }).start();
    }

    private void saveAsWhatsAppSticker(Bitmap orig, File outFile, int targetSize, int maxBytes) throws Exception {
        Bitmap canvasBmp = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(canvasBmp);
        float scale = Math.min((float) targetSize / orig.getWidth(), (float) targetSize / orig.getHeight());
        int w = Math.round(orig.getWidth() * scale);
        int h = Math.round(orig.getHeight() * scale);
        Bitmap scaled = Bitmap.createScaledBitmap(orig, w, h, true);
        canvas.drawBitmap(scaled, (targetSize - w) / 2f, (targetSize - h) / 2f, null);
        if (scaled != orig) {
            scaled.recycle();
        }

        Bitmap.CompressFormat format = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                ? Bitmap.CompressFormat.WEBP_LOSSY
                : Bitmap.CompressFormat.WEBP;

        int quality = 90;
        byte[] data;
        do {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            canvasBmp.compress(format, quality, baos);
            data = baos.toByteArray();
            quality -= 10;
        } while (data.length > maxBytes && quality >= 20);

        try (FileOutputStream fos = new FileOutputStream(outFile)) {
            fos.write(data);
        }
        canvasBmp.recycle();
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
        if (scaled != orig) {
            scaled.recycle();
        }

        try (FileOutputStream fos = new FileOutputStream(trayFile)) {
            canvasBmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
        }
        canvasBmp.recycle();
    }

    private void addPackToWhatsApp() {
        String packName = etPackName.getText().toString().trim();
        if (packName.isEmpty()) packName = "Stiker Tele";
        getSharedPreferences("pack_prefs", MODE_PRIVATE).edit().putString("pack_name", packName).apply();

        Intent intent = new Intent();
        intent.setAction("com.whatsapp.intent.action.ENABLE_STICKER_PACK");
        intent.putExtra("sticker_pack_id", PACK_ID);
        intent.putExtra("sticker_pack_authority", BuildConfig.CONTENT_PROVIDER_AUTHORITY);
        intent.putExtra("sticker_pack_name", packName);

        try {
            startActivityForResult(intent, 200);
        } catch (Exception e) {
            Toast.makeText(this, "WhatsApp tidak ditemukan di HP ini.", Toast.LENGTH_LONG).show();
        }
    }
}
