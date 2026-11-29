package com.cundong.smartappupdates.consumer;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.os.Bundle;
import com.cundong.utils.PatchUtils;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;

public final class PatchSmoke extends Instrumentation {
    private String expected;

    @Override
    public void onCreate(Bundle args) {
        super.onCreate(args);
        expected = args.getString("expectedSha256");
        start();
    }

    @Override
    public void onStart() {
        Bundle result = new Bundle();
        File work = null;
        int status = Activity.RESULT_CANCELED;
        try {
            if (expected == null || !expected.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("Pass an independently computed SHA-256");
            }
            Context context = getTargetContext();
            work = new File(context.getCacheDir(), "patch-smoke");
            if (!work.mkdir()) throw new IOException("Cannot make smoke-test directory");
            File old = copyAsset(context, work, "old.apk");
            File patch = copyAsset(context, work, "update.patch");
            File rebuilt = new File(work, "rebuilt.apk");
            int rc = PatchUtils.patch(old.getAbsolutePath(), rebuilt.getAbsolutePath(), patch.getAbsolutePath());
            if (rc != PatchUtils.SUCCESS) throw new IOException("PatchUtils returned " + rc);
            String actual = sha256(rebuilt);
            if (!expected.equals(actual)) throw new IOException("Unexpected target SHA-256: " + actual);
            result.putString("stream", "\nSMARTAPPUPDATES RELEASE AAR SHA256 OK " + actual + "\n");
            status = Activity.RESULT_OK;
        } catch (Exception | LinkageError failure) {
            result.putString("stream", "\n" + android.util.Log.getStackTraceString(failure) + "\n");
        } finally {
            if (work != null && work.isDirectory()) {
                File[] children = work.listFiles();
                if (children != null) for (File child : children) child.delete();
                work.delete();
            }
            finish(status, result);
        }
    }

    private static File copyAsset(Context context, File directory, String name) throws IOException {
        File file = new File(directory, name);
        try (InputStream in = context.getAssets().open(name);
                FileOutputStream out = new FileOutputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            for (int count; (count = in.read(buffer)) != -1;) out.write(buffer, 0, count);
        }
        return file;
    }

    private static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            for (int count; (count = in.read(buffer)) != -1;) digest.update(buffer, 0, count);
        }
        StringBuilder result = new StringBuilder(64);
        for (byte value : digest.digest()) {
            result.append(Character.forDigit((value & 0xff) >>> 4, 16));
            result.append(Character.forDigit(value & 15, 16));
        }
        return result.toString();
    }
}
