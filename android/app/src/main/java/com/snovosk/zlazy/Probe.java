package com.snovosk.zlazy;

import java.io.File;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

final class Probe {
    static final class Result {
        final int score;
        final int total;
        final boolean green;

        Result(int score, int total) {
            this.score = score;
            this.total = total;
            this.green = total > 0 && score == total;
        }
    }

    private Probe() {
    }

    static List<String> targets(File file) throws IOException {
        List<String> result = new ArrayList<>();
        for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
            java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("=\\s*\"(https://[^\"]+)\"").matcher(line);
            if (matcher.find()) {
                result.add(matcher.group(1));
            }
        }
        if (result.isEmpty()) {
            throw new IOException("no HTTP targets");
        }
        return result;
    }

    static Result check(List<String> targets) {
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(4, targets.size()));
        try {
            List<Future<Boolean>> results = pool.invokeAll(tasks(targets));
            int score = 0;
            for (Future<Boolean> result : results) {
                try {
                    if (result.get()) {
                        score++;
                    }
                } catch (Exception ignored) {
                }
            }
            return new Result(score, targets.size());
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return new Result(0, targets.size());
        } finally {
            pool.shutdownNow();
        }
    }

    private static List<Callable<Boolean>> tasks(List<String> targets) {
        List<Callable<Boolean>> result = new ArrayList<>();
        for (String target : targets) {
            result.add(() -> reachable(target));
        }
        return result;
    }

    private static boolean reachable(String target) {
        for (String method : new String[]{"HEAD", "GET"}) {
            HttpURLConnection connection = null;
            try {
                URL url = new URL(target);
                if (!"https".equalsIgnoreCase(url.getProtocol())) {
                    return false;
                }
                connection = (HttpURLConnection) url.openConnection();
                connection.setConnectTimeout(5000);
                connection.setReadTimeout(5000);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestMethod(method);
                connection.setRequestProperty("User-Agent", "zlazy-android-probe");
                int code = connection.getResponseCode();
                return code >= 100 && code < 600;
            } catch (IOException ignored) {
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        }
        return false;
    }
}
