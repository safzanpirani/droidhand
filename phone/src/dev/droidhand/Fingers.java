package dev.droidhand;

import android.os.SystemClock;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;

import java.io.BufferedReader;
import java.io.FileDescriptor;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

/**
 * Notices the person's own touches. They come from the touch panels' device files; what droidhand
 * injects never passes through them. It only learns when a panel was touched, not where.
 */
final class Fingers {
    private static List<String> panels;
    private final List<StructPollfd> open = new ArrayList<>();
    private volatile long last = -1;
    private volatile boolean stop;
    private volatile String broken;

    /** The panels are open when this returns, so that no touch after it is missed. */
    Fingers() {
        try {
            if (panels == null) panels = find();
            if (panels.isEmpty()) throw new IOException("no touch panel was found");
            for (String panel : panels) {
                StructPollfd p = new StructPollfd();
                p.fd = Os.open(panel, OsConstants.O_RDONLY | OsConstants.O_NONBLOCK, 0);
                p.events = (short) OsConstants.POLLIN;
                open.add(p);
            }
        } catch (Exception e) {
            panels = null;
            broken(e);
            shut();
            return;
        }
        Thread thread = new Thread(this::watch, "fingers");
        thread.setDaemon(true);
        thread.start();
    }

    /** Uptime of the latest touch, or -1. */
    long last() { return last; }
    /** Why touches are not noticed, or null. */
    String broken() { return broken; }
    void close() { stop = true; }

    private void broken(Exception e) {
        broken = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        System.out.println("touches are not watched: " + broken);
    }

    private void watch() {
        StructPollfd[] all = open.toArray(new StructPollfd[0]);
        byte[] buffer = new byte[24 * 64];
        try {
            while (!stop) {
                if (Os.poll(all, 1000) <= 0) continue;
                for (StructPollfd p : all) {
                    if (p.revents == 0) continue;
                    FileDescriptor fd = p.fd;
                    if ((p.revents & OsConstants.POLLIN) == 0 || Os.read(fd, buffer, 0, buffer.length) <= 0) throw new IOException("a touch panel has gone");
                    last = SystemClock.uptimeMillis();
                }
            }
        } catch (Exception e) {
            if (!stop) broken(e);
        } finally {
            shut();
        }
    }

    private void shut() {
        for (StructPollfd p : open) try { Os.close(p.fd); } catch (Exception ignored) { }
    }

    /** The devices that report finger positions. `getevent -pl` lists them all and what each reports. */
    private static List<String> find() throws Exception {
        Process p = new ProcessBuilder("getevent", "-pl").redirectErrorStream(true).start();
        String device = "";
        List<String> found = new ArrayList<>();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            for (String line; (line = in.readLine()) != null; ) {
                if (line.startsWith("add device")) device = line.substring(line.lastIndexOf(' ') + 1);
                else if (line.contains("ABS_MT_POSITION_X") && !found.contains(device)) found.add(device);
            }
        }
        return found;
    }
}
