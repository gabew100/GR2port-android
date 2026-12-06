// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import android.app.Activity;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.provider.DocumentsContract;
import android.widget.Toast;

import java.io.IOException;
import java.io.OutputStream;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/** A single explicit export owned by the actual game Activity, not a detachable Presentation. */
final class CompanionPhotoExportFlow implements AutoCloseable {
    static final String QA_PACKAGE = "org.gr2port.android.companionqa";
    // Framework Activity request IDs (SDL's Java callback uses the native dialog's low counter).
    private static final int FIRST = 0x4d000000, LIMIT = 0x4e000000;
    private static final AtomicInteger NEXT = new AtomicInteger(FIRST);
    private static final String CANCELED = "PNG export canceled.";
    private static final String FAILED = "PNG export failed. The chosen location may contain an incomplete file.";

    interface Review {
        boolean current();
        void status(String message, boolean busy);
    }

    interface DestinationAccess {
        boolean isDocument(Activity activity, Uri destination);
        boolean canWrite(Activity activity, Uri destination);
        OutputStream open(Activity activity, Uri destination, CancellationSignal signal) throws IOException;
    }

    static final DestinationAccess ANDROID = new DestinationAccess() {
        @Override public boolean isDocument(Activity activity, Uri destination) {
            return !DocumentsContract.isTreeUri(destination)
                    && DocumentsContract.isDocumentUri(activity, destination);
        }
        @Override public boolean canWrite(Activity activity, Uri destination) {
            return activity.checkUriPermission(destination, Process.myPid(), Process.myUid(),
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED;
        }
        @Override public OutputStream open(Activity activity, Uri destination, CancellationSignal signal)
                throws IOException {
            ParcelFileDescriptor file = activity.getContentResolver().openFileDescriptor(destination, "wt", signal);
            if (file == null) throw new IOException("Destination unavailable");
            return new ParcelFileDescriptor.AutoCloseOutputStream(file);
        }
    };

    private enum Phase { PREPARING, CHOOSING, WRITING }
    private static final class Request {
        final String receipt;
        final Review review;
        Phase phase = Phase.PREPARING;
        int code;
        Future<?> work;
        CompanionPhotoExportSource stage;
        CancellationSignal destination;
        Request(String receipt, Review review) { this.receipt = receipt; this.review = review; }
    }

    private final Activity activity;
    private final BooleanSupplier foreground;
    private final DestinationAccess access;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(0, 1, 10, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1), run -> {
                Thread thread = new Thread(run, "Companion PNG export");
                thread.setDaemon(true);
                return thread;
            });
    private Request active;
    private boolean closed;

    CompanionPhotoExportFlow(Activity activity, BooleanSupplier foreground) {
        this(activity, foreground, ANDROID);
    }

    CompanionPhotoExportFlow(Activity activity, BooleanSupplier foreground, DestinationAccess access) {
        this.activity = activity;
        this.foreground = foreground;
        this.access = access;
    }

    static boolean ownsRequestCode(int code) { return code >= FIRST && code < LIMIT; }

    // The isolated build exercises DocumentsUI focus/return once Thor is available. Do not
    // expose the action in a release before that physical dual-screen acceptance.
    static boolean enabledInPackage(String packageName) { return QA_PACKAGE.equals(packageName); }

    // All state transitions occur on Android's main thread; the worker only stages/copies bytes.
    void begin(String receipt, Review review) {
        if (closed || !review.current() || !CompanionSavedPhotos.validReceipt(receipt)) return;
        if (!foreground.getAsBoolean()) {
            review.status("Return to the game to export this photo.", false);
            return;
        }
        if (active != null) {
            review.status("Finish the current PNG export first.", false);
            return;
        }
        Request request = new Request(receipt, review);
        active = request;
        review.status("Preparing original PNG.", true);
        try {
            request.work = worker.submit(() -> {
                CompanionPhotoExportSource stage = null;
                try { stage = CompanionPhotoExportSource.stage(activity.getApplicationContext(), receipt); }
                catch (IOException | RuntimeException failed) { /* Do not open a picker for unusable originals. */ }
                final CompanionPhotoExportSource result = stage;
                if (!main.post(() -> prepared(request, result))) closeStage(result);
            });
        } catch (RejectedExecutionException busy) { finish(request, "Export busy. Try again.", false); }
    }

    private void prepared(Request request, CompanionPhotoExportSource stage) {
        if (active != request || closed) { closeStage(stage); return; }
        request.work = null;
        if (!request.review.current() || !foreground.getAsBoolean()) {
            closeStage(stage);
            finish(request, CANCELED, false);
            return;
        }
        request.stage = stage;
        if (stage == null) { finish(request, "Original PNG unavailable. Reopen a saved capture.", false); return; }
        request.code = NEXT.getAndIncrement();
        if (!ownsRequestCode(request.code)) { finish(request, "Restart the game to export more photos.", false); return; }
        Intent picker = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("image/png")
                .putExtra(Intent.EXTRA_TITLE, request.receipt)
                .putExtra(Intent.EXTRA_LOCAL_ONLY, true); // Picker hint; never choose a location for the player.
        request.phase = Phase.CHOOSING;
        request.review.status("Choose where to save the PNG on the game screen.", true);
        try {
            // Start from GameActivity, so the picker belongs to the game screen. Do not focus
            // the Presentation or manually alter the game's SDL focus/pause state.
            activity.startActivityForResult(picker, request.code);
        } catch (RuntimeException noPicker) { finish(request, "Android's file picker is unavailable.", false); }
    }

    void onHostPaused() {
        if (active != null && active.phase == Phase.PREPARING) finish(active, CANCELED, false);
        // A pause after the picker has started is expected; its host must keep this exact request.
    }

    void onResult(int code, int resultCode, Intent data) {
        Request request = active;
        if (closed || request == null || request.phase != Phase.CHOOSING || code != request.code) return;
        if (activity.isFinishing() || activity.isDestroyed()) { finish(request, CANCELED, false); return; }
        if (resultCode != Activity.RESULT_OK) { finish(request, CANCELED, true); return; }
        Uri destination = null;
        try { destination = selectedDocument(data); }
        catch (RuntimeException malformedResult) { /* Ignore an unreadable result. */ }
        if (destination == null) { finish(request, "No writable PNG document was selected.", true); return; }
        request.phase = Phase.WRITING; // Consumes the result before even scheduling a provider write.
        CancellationSignal signal = new CancellationSignal();
        request.destination = signal;
        CompanionPhotoExportSource stage = request.stage;
        final Uri chosen = destination;
        if (request.review.current()) request.review.status("Saving original PNG.", true);
        try {
            request.work = worker.submit(() -> {
                String message;
                try {
                    signal.throwIfCanceled();
                    if (!access.isDocument(activity, chosen) || !access.canWrite(activity, chosen))
                        message = "No writable PNG document was selected.";
                    else {
                        try (OutputStream output = access.open(activity, chosen, signal)) {
                            stage.writeTo(output);
                            output.flush();
                        }
                        message = "Original PNG saved.";
                    }
                } catch (IOException | RuntimeException failed) { message = FAILED; }
                final String status = message;
                main.post(() -> {
                    if (!closed && active == request) {
                        request.work = null;
                        request.destination = null;
                        finish(request, status, true);
                    }
                });
            });
        } catch (RejectedExecutionException busy) { finish(request, FAILED, true); }
    }

    private static Uri selectedDocument(Intent data) {
        if (data == null || (data.getFlags() & Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == 0) return null;
        Uri uri = data.getData();
        if (uri == null || !ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())
                || uri.getAuthority() == null || uri.getAuthority().isEmpty()) return null;
        ClipData clip = data.getClipData();
        if (clip != null && (clip.getItemCount() != 1 || !uri.equals(clip.getItemAt(0).getUri()))) return null;
        return uri;
    }

    private void finish(Request request, String message, boolean reportWithoutReview) {
        if (active != request) return;
        active = null;
        if (request.work != null) {
            request.work.cancel(true);
            if (request.work instanceof Runnable) worker.remove((Runnable) request.work);
        }
        if (request.destination != null) {
            try { request.destination.cancel(); }
            catch (RuntimeException ignored) { /* Closing our stage still retires the request. */ }
        }
        closeStage(request.stage);
        if (closed) return;
        if (request.review.current()) request.review.status(message, false);
        else if (reportWithoutReview && !activity.isFinishing())
            Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
    }

    private static void closeStage(CompanionPhotoExportSource stage) {
        try { if (stage != null) stage.close(); }
        catch (IOException ignored) { }
    }

    @Override public void close() {
        closed = true;
        if (active != null) finish(active, CANCELED, false);
        worker.shutdownNow();
    }
}
