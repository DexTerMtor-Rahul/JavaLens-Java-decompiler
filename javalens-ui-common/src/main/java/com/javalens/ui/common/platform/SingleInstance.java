package com.javalens.ui.common.platform;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * One window for all files: a second start passes its files to the first, over a socket that only
 * this computer can reach. The port is in a small file in the JavaLens folder.
 */
public final class SingleInstance {
    private static final String HELLO = "JAVALENS-OPEN";

    private final Path portFile;

    public SingleInstance(Path portFile) {
        this.portFile = portFile;
    }

    /** Passes files to the running JavaLens. False when none is running, so this one has to start. */
    public boolean send(List<Path> files) {
        if (!Files.isRegularFile(portFile)) {
            return false;
        }
        try (Socket s = new Socket(InetAddress.getLoopbackAddress(), Integer.parseInt(Files.readString(portFile).strip()));
             PrintWriter w = new PrintWriter(s.getOutputStream(), true, StandardCharsets.UTF_8)) {
            w.println(HELLO);
            files.forEach(f -> w.println(f.toAbsolutePath()));
            w.println();
            return !w.checkError();
        } catch (IOException | IllegalArgumentException e) {
            return false; // the file was left behind by a JavaLens that was ended from outside
        }
    }

    /** Waits for other starts on a thread of its own. {@code open} gets their files, which may be none. */
    public void listen(Consumer<List<Path>> open) {
        Thread t = new Thread(() -> serve(open), "javalens-instance");
        t.setDaemon(true);
        t.start();
    }

    private void serve(Consumer<List<Path>> open) {
        try (ServerSocket server = new ServerSocket(0, 8, InetAddress.getLoopbackAddress())) {
            Files.createDirectories(portFile.toAbsolutePath().getParent());
            Files.writeString(portFile, String.valueOf(server.getLocalPort()));
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try {
                    Files.deleteIfExists(portFile);
                } catch (IOException ignored) {
                    // the next start finds nobody there and goes on
                }
            }));
            while (!server.isClosed()) {
                try (Socket s = server.accept()) {
                    s.setSoTimeout(2000);
                    BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
                    if (HELLO.equals(r.readLine())) {
                        open.accept(read(r));
                    }
                } catch (IOException ignored) {
                    // a connection that broke off
                }
            }
        } catch (IOException e) {
            // One window for all files is a convenience.
        }
    }

    private static List<Path> read(BufferedReader r) throws IOException {
        List<Path> files = new ArrayList<>();
        String line = r.readLine();
        while (line != null && !line.isEmpty()) {
            try {
                files.add(Path.of(line));
            } catch (InvalidPathException e) {
                // not a file name
            }
            line = r.readLine();
        }
        return files;
    }
}
