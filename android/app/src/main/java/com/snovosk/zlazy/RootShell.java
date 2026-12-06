package com.snovosk.zlazy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

final class RootShell {
    static final class Result {
        final int code;
        final String stdout;
        final String stderr;

        Result(int code, String stdout, String stderr) {
            this.code = code;
            this.stdout = stdout;
            this.stderr = stderr;
        }

        boolean ok() {
            return code == 0;
        }
    }

    private RootShell() {
    }

    static boolean available() {
        Result result = run("id -u", 5);
        return result.ok() && result.stdout.trim().equals("0");
    }

    static Result run(String script) {
        return run(script, 30);
    }

    static Result run(String script, int timeoutSeconds) {
        Process process = null;
        try {
            process = new ProcessBuilder("su", "-c", script).start();
            StreamReader stdout = new StreamReader(process.getInputStream());
            StreamReader stderr = new StreamReader(process.getErrorStream());
            Thread outThread = new Thread(stdout, "zlazy-root-out");
            Thread errThread = new Thread(stderr, "zlazy-root-err");
            outThread.start();
            errThread.start();
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroy();
                return new Result(124, "", "root command timed out");
            }
            outThread.join(1000);
            errThread.join(1000);
            return new Result(process.exitValue(), stdout.text(), stderr.text());
        } catch (Exception error) {
            return new Result(1, "", error.toString());
        } finally {
            if (process != null) {
                process.destroy();
            }
        }
    }

    private static final class StreamReader implements Runnable {
        private final InputStream input;
        private final ByteArrayOutputStream output = new ByteArrayOutputStream();

        StreamReader(InputStream input) {
            this.input = input;
        }

        @Override
        public void run() {
            byte[] buffer = new byte[4096];
            try {
                int read;
                while ((read = input.read(buffer)) >= 0) {
                    output.write(buffer, 0, read);
                }
            } catch (IOException ignored) {
            }
        }

        String text() {
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
