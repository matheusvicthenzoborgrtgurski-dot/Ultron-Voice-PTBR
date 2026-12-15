package com.ultron.voiceptbr;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Downloads and safely installs the small Brazilian Portuguese Vosk model. */
public final class VoskModelInstaller {
    private static final String MODEL_URL =
            "https://alphacephei.com/vosk/models/vosk-model-small-pt-0.3.zip";
    private static final String MODEL_FOLDER = "vosk-model-small-pt-0.3";

    public interface Callback {
        void onComplete(File modelDirectory);
        void onError(Exception error);
    }

    private VoskModelInstaller() { }

    public static File getModelDirectory(Context context) {
        return new File(context.getFilesDir(), MODEL_FOLDER);
    }

    public static void install(Context context, Callback callback) {
        final Context appContext = context.getApplicationContext();
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            HttpURLConnection connection = null;
            File archive = new File(appContext.getCacheDir(), MODEL_FOLDER + ".zip.part");
            File staging = new File(appContext.getFilesDir(), ".vosk-model-installing");
            try {
                File installed = getModelDirectory(appContext);
                if (isValidModel(installed)) {
                    main.post(() -> callback.onComplete(installed));
                    return;
                }

                deleteRecursively(staging);
                if (!staging.mkdirs() && !staging.isDirectory()) {
                    throw new IOException("Não consegui criar a pasta temporária.");
                }

                connection = (HttpURLConnection) new URL(MODEL_URL).openConnection();
                connection.setConnectTimeout(20000);
                connection.setReadTimeout(120000);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestProperty("User-Agent", "Ultron-Voice-PTBR/1.0");
                int code = connection.getResponseCode();
                if (code < 200 || code >= 300) {
                    throw new IOException("Download respondeu HTTP " + code);
                }

                try (InputStream in = new BufferedInputStream(connection.getInputStream());
                     FileOutputStream out = new FileOutputStream(archive)) {
                    byte[] buffer = new byte[8192];
                    int count;
                    while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
                    out.getFD().sync();
                }

                unzipSafely(archive, staging);
                File extracted = new File(staging, MODEL_FOLDER);
                if (!isValidModel(extracted)) {
                    throw new IOException("O modelo baixado está incompleto ou inválido.");
                }

                deleteRecursively(installed);
                if (!extracted.renameTo(installed)) {
                    copyRecursively(extracted, installed);
                }
                if (!isValidModel(installed)) {
                    throw new IOException("Não foi possível finalizar a instalação do modelo.");
                }

                deleteRecursively(staging);
                // The archive is no longer needed after a successful installation.
                //noinspection ResultOfMethodCallIgnored
                archive.delete();
                main.post(() -> callback.onComplete(installed));
            } catch (Exception e) {
                deleteRecursively(staging);
                //noinspection ResultOfMethodCallIgnored
                archive.delete();
                main.post(() -> callback.onError(e));
            } finally {
                if (connection != null) connection.disconnect();
            }
        }, "vosk-model-installer").start();
    }

    private static void unzipSafely(File archive, File destination) throws IOException {
        String root = destination.getCanonicalPath() + File.separator;
        try (ZipInputStream zip = new ZipInputStream(
                new BufferedInputStream(new FileInputStream(archive)))) {
            ZipEntry entry;
            byte[] buffer = new byte[8192];
            while ((entry = zip.getNextEntry()) != null) {
                File output = new File(destination, entry.getName());
                String canonical = output.getCanonicalPath();
                if (!canonical.startsWith(root)) {
                    throw new IOException("Arquivo compactado contém caminho inválido.");
                }
                if (entry.isDirectory()) {
                    if (!output.mkdirs() && !output.isDirectory()) {
                        throw new IOException("Não consegui criar uma pasta do modelo.");
                    }
                } else {
                    File parent = output.getParentFile();
                    if (parent != null && !parent.mkdirs() && !parent.isDirectory()) {
                        throw new IOException("Não consegui preparar a pasta do modelo.");
                    }
                    try (BufferedOutputStream out =
                                 new BufferedOutputStream(new FileOutputStream(output))) {
                        int count;
                        while ((count = zip.read(buffer)) != -1) out.write(buffer, 0, count);
                    }
                }
                zip.closeEntry();
            }
        }
    }

    private static boolean isValidModel(File directory) {
        if (directory == null || !directory.isDirectory()) return false;

        // Modern Vosk model layout.
        boolean modern = new File(directory, "conf/model.conf").isFile()
                && new File(directory, "am/final.mdl").isFile();

        // Legacy layout used by vosk-model-small-pt-0.3:
        // final.mdl, mfcc.conf, HCLr.fst and Gr.fst in the model root.
        boolean legacy = new File(directory, "final.mdl").isFile()
                && new File(directory, "mfcc.conf").isFile()
                && new File(directory, "HCLr.fst").isFile()
                && new File(directory, "Gr.fst").isFile();

        return modern || legacy;
    }

    private static void copyRecursively(File source, File target) throws IOException {
        if (source.isDirectory()) {
            if (!target.mkdirs() && !target.isDirectory()) {
                throw new IOException("Não consegui criar a pasta final do modelo.");
            }
            File[] children = source.listFiles();
            if (children == null) throw new IOException("Não consegui ler os arquivos do modelo.");
            for (File child : children) {
                copyRecursively(child, new File(target, child.getName()));
            }
        } else {
            try (InputStream in = new FileInputStream(source);
                 FileOutputStream out = new FileOutputStream(target)) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
            }
        }
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) deleteRecursively(child);
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }
}
