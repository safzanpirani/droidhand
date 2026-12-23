package dev.droidhand;

import android.net.Credentials;
import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.os.Looper;
import android.os.SystemClock;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;

import org.json.JSONObject;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;

/**
 * droidhand on the phone. adb's shell user starts it with app_process, so nothing is installed.
 * It listens on a local socket that has no network address, and it only answers adb itself:
 * every connection is checked for the user id that opened it.
 *
 * Usage: app_process / dev.droidhand.Main SOCKET-NAME [SCREEN-IDLE-MS]
 */
public final class Main {
    static final String VERSION = "0.2.0";
    private static final long END_MS = 15 * 60_000;
    private static final int MAX_REQUEST = 1 << 20;

    private static final ReentrantLock turn = new ReentrantLock(true);
    private static volatile long lastUse = SystemClock.uptimeMillis();
    /** Told after each request, so that the idle clock starts anew. */
    private static final Object used = new Object();
    private static Screen screen;
    private static Work work;

    public static void main(String[] args) throws Exception {
        long screenIdle = args.length > 1 ? Long.parseLong(args[1]) : 30_000;
        Looper.prepareMainLooper();
        LocalServerSocket server = new LocalServerSocket(args[0]);
        ShellContext context = ShellContext.create();
        screen = new Screen(context);
        work = new Work(screen, new Apps(context));
        Thread idle = new Thread(() -> idle(screenIdle, END_MS), "idle");
        idle.setDaemon(true);
        idle.start();
        System.out.println("droidhand " + VERSION + " ready");
        System.out.flush();
        while (true) {
            LocalSocket s = server.accept();
            Credentials who = s.getPeerCredentials();
            if (who.getUid() != ShellContext.UID && who.getUid() != 0) {
                System.out.println("refused user " + who.getUid());
                s.close();
                continue;
            }
            new Thread(() -> serve(s), "client").start();
        }
    }

    /**
     * Gives the screen connection back when nobody has used it for a while, and ends some time later.
     * The next call starts droidhand again within a second or so.
     */
    private static void idle(long release, long end) {
        while (true) {
            long unused = SystemClock.uptimeMillis() - lastUse;
            synchronized (used) {
                try { used.wait(Math.max(200, (screen.connected() ? release : end) - unused)); } catch (InterruptedException e) { return; }
            }
            unused = SystemClock.uptimeMillis() - lastUse;
            if (unused < release || !turn.tryLock()) continue;
            try {
                if (SystemClock.uptimeMillis() - lastUse < release) continue;
                screen.release();
                if (unused >= end) System.exit(0);
            } finally { turn.unlock(); }
        }
    }

    /** Frames are winhand's: a little-endian length and JSON, then a length and bytes. */
    private static void serve(LocalSocket s) {
        try (LocalSocket socket = s) {
            DataInputStream in = new DataInputStream(socket.getInputStream());
            OutputStream out = socket.getOutputStream();
            while (true) {
                byte[] request = new byte[length(in)];
                in.readFully(request);
                in.readFully(new byte[length(in)]);
                boolean[] last = { false };
                byte[][] reply = answer(new String(request, StandardCharsets.UTF_8), last, () -> gone(socket));
                ByteBuffer b = ByteBuffer.allocate(8 + reply[0].length + reply[1].length).order(ByteOrder.LITTLE_ENDIAN);
                b.putInt(reply[0].length).put(reply[0]).putInt(reply[1].length).put(reply[1]);
                out.write(b.array());
                out.flush();
                if (last[0]) { screen.release(); System.exit(0); }
            }
        } catch (EOFException done) {
            // The other side has closed.
        } catch (IOException e) {
            System.out.println("connection lost: " + e.getMessage());
        }
    }

    private static int length(DataInputStream in) throws IOException {
        int n = Integer.reverseBytes(in.readInt());
        if (n < 0 || n > MAX_REQUEST) throw new IOException("a frame of " + n + " bytes");
        return n;
    }

    /** Whether the other side has closed. Then nobody learns what else is done, so nothing else is done. */
    private static boolean gone(LocalSocket s) {
        StructPollfd p = new StructPollfd();
        p.fd = s.getFileDescriptor();
        p.events = (short) OsConstants.POLLIN;
        try {
            if (Os.poll(new StructPollfd[] { p }, 0) <= 0) return false;
            return (p.revents & (OsConstants.POLLHUP | OsConstants.POLLERR)) != 0 || Os.recvfrom(p.fd, new byte[1], 0, 1, OsConstants.MSG_PEEK, null) <= 0;
        } catch (Exception e) { return true; }
    }

    private static byte[][] answer(String request, boolean[] last, BooleanSupplier gone) {
        JSONObject reply = new JSONObject();
        byte[] body = new byte[0];
        long received = SystemClock.elapsedRealtime();
        turn.lock();
        long start = System.nanoTime();
        boolean asks = false;
        try {
            JSONObject envelope = new JSONObject(request);
            JSONObject op = envelope.has("op") ? envelope.getJSONObject("op") : envelope;
            reply.put("id", envelope.optLong("id"));
            if (last[0] = op.optString("method").equals("shutdown")) reply.put("ok", true).put("result", new JSONObject());
            else {
                asks = op.optString("method").equals("ping");
                if (!asks) lastUse = SystemClock.uptimeMillis();
                long budget = Math.max(1, Math.min(600_000, envelope.optLong("deadline_ms", 600_000)));
                JSONObject result = work.run(op, received + budget, gone);
                int failed = result.optInt("failed_step");
                reply.put("ok", failed == 0);
                if (failed > 0) {
                    // A list of steps is as good as its first failure. What the others did stands in the result.
                    JSONObject why = new JSONObject(result.getJSONArray("steps").getJSONObject(failed - 1).getJSONObject("error").toString());
                    reply.put("error", why.put("step", failed).put("sent", result.getBoolean("sent")).put("retryable", !result.getBoolean("sent")));
                }
                reply.put("result", result);
                if (work.body != null) body = work.body;
                work.body = null;
            }
        } catch (Refusal e) {
            put(reply, false, e);
        } catch (Throwable e) {
            // Without the messages: a parsing exception can contain the whole request, including typed text.
            for (Throwable t = e; t != null; t = t.getCause()) {
                System.out.println("request failed: " + t.getClass().getName());
                for (int i = 0; i < Math.min(6, t.getStackTrace().length); i++) System.out.println("  at " + t.getStackTrace()[i]);
            }
            put(reply, false, new Refusal("internal", e.getClass().getSimpleName(), "look before you repeat it", true));
        } finally {
            // Asking whether droidhand is there is no use of the screen.
            if (!asks) lastUse = SystemClock.uptimeMillis();
            turn.unlock();
            synchronized (used) { used.notify(); }
        }
        try { reply.put("elapsed_ms", Math.round((System.nanoTime() - start) / 1e5) / 10.0); } catch (org.json.JSONException ignored) { }
        return new byte[][] { reply.toString().getBytes(StandardCharsets.UTF_8), body };
    }

    private static void put(JSONObject reply, boolean ok, Refusal e) {
        try { reply.put("ok", ok).put("error", Work.error(e)); reply.remove("result"); } catch (org.json.JSONException ignored) { }
    }
}
