package com.snovosk.zlazy;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.IBinder;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

public final class EngineService extends Service {
    public static final String ACTION_RETEST = "retest";
    public static final String ACTION_SWITCH = "switch";
    public static final String ACTION_OPTION = "option";
    public static final String ACTION_STOP = "stop";
    public static final String ACTION_START = "start";
    private static final String CHANNEL = "engine";
    private static final int NOTIFICATION_ID = 42;
    private static final long DAY_MS = 24L * 60 * 60 * 1000;

    private final LinkedBlockingQueue<Intent> commands = new LinkedBlockingQueue<>();
    private volatile boolean running = true;
    private volatile boolean paused = false;
    private ExecutorService worker;
    private SharedPreferences preferences;
    private PayloadManager payload;
    private FirewallManager firewall;
    private List<Strategy> strategies = new ArrayList<>();
    private List<String> targets = new ArrayList<>();
    private Strategy active;
    private long lastPayloadCheck;
    private String lastMessage = "Starting";

    @Override
    public void onCreate() {
        super.onCreate();
        preferences = getSharedPreferences("config", MODE_PRIVATE);
        payload = new PayloadManager(this);
        createNotification();
        startForeground(NOTIFICATION_ID, notification(lastMessage));
        worker = Executors.newSingleThreadExecutor();
        worker.submit(this::loop);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.getAction() != null) {
            commands.offer(intent);
        }
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        running = false;
        commands.offer(new Intent(ACTION_STOP));
        if (worker != null) {
            worker.shutdownNow();
        }
        if (firewall != null) {
            firewall.stop();
        }
        super.onDestroy();
    }

    private void loop() {
        try {
            if (!RootShell.available()) {
                throw new IOException("Root access is required. Grant zlazy root in the root manager.");
            }
            updateStatus("update", "Downloading official payload", null, 0, 0);
            payload.provision(true);
            firewall = new FirewallManager(payload.nfqwsFile());
            FirewallManager.installBootHook();
            new SelfUpdater(this).check();
            lastPayloadCheck = System.currentTimeMillis();
            reloadStrategies();
            runTests();
            while (running && preferences.getBoolean("enabled", true)) {
                handleCommands();
                if (hasVpn()) {
                    if (!paused) {
                        paused = true;
                        firewall.stop();
                        updateStatus("paused", "VPN active - zlazy paused", null, 0, 0);
                    }
                    Thread.sleep(1000);
                    continue;
                }
                if (paused) {
                    paused = false;
                    runTests();
                }
                if (active != null && !firewall.isRunning()) {
                    firewall.start(active);
                    updateStatus("monitoring", "Active: " + active.name, active, 0, 0);
                }
                long now = System.currentTimeMillis();
                if (now - lastPayloadCheck >= DAY_MS) {
                    updateStatus("update", "Checking for updates", active, 0, 0);
                    payload.provision(true);
                    new SelfUpdater(this).check();
                    lastPayloadCheck = now;
                    reloadStrategies();
                }
                if (scheduledTestDue(now)) {
                    runTests();
                }
                updateNetworkStatus();
                Thread.sleep(1000);
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        } catch (Exception error) {
            lastMessage = error.getMessage() == null ? error.toString() : error.getMessage();
            updateStatus("error", lastMessage, active, 0, 0);
            if (running && preferences.getBoolean("enabled", true)) {
                try {
                    Thread.sleep(30000);
                    if (running) {
                        worker.submit(this::loop);
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        } finally {
            if (firewall != null) {
                firewall.stop();
            }
        }
    }

    private void handleCommands() throws IOException, InterruptedException {
        Intent command;
        while ((command = commands.poll()) != null) {
            switch (command.getAction()) {
                case ACTION_STOP:
                    preferences.edit().putBoolean("enabled", false).apply();
                    running = false;
                    if (firewall != null) {
                        firewall.stop();
                    }
                    stopForeground(true);
                    stopSelf();
                    return;
                case ACTION_START:
                    preferences.edit().putBoolean("enabled", true).apply();
                    return;
                case ACTION_RETEST:
                    runTests();
                    return;
                case ACTION_SWITCH:
                    String name = command.getStringExtra("name");
                    if (greenNames().contains(name)) {
                        for (Strategy strategy : strategies) {
                            if (strategy.name.equals(name)) {
                                startActive(strategy);
                                return;
                            }
                        }
                    }
                    break;
                case ACTION_OPTION:
                    String option = command.getStringExtra("option");
                    String value = command.getStringExtra("value");
                    if (validOption(option, value)) {
                        preferences.edit().putString(option, value).apply();
                        reloadStrategies();
                        if (active != null) {
                            for (Strategy strategy : strategies) {
                                if (strategy.name.equals(active.name)) {
                                    startActive(strategy);
                                    break;
                                }
                            }
                        }
                    }
                    return;
                default:
                    break;
            }
        }
    }

    private boolean validOption(String option, String value) {
        if (option.equals("gameFilterMode")) {
            return value.equals("disabled") || value.equals("all") || value.equals("tcp") || value.equals("udp");
        }
        if (option.equals("ipsetMode")) {
            return value.equals("none") || value.equals("any") || value.equals("loaded");
        }
        if (option.equals("testSchedule")) {
            return value.equals("onboot") || value.equals("every3days") || value.equals("weekly") || value.equals("monthly");
        }
        return false;
    }

    private void reloadStrategies() throws IOException {
        boolean ipsetSupported = firewall != null && firewall.ipsetSupported();
        strategies = Strategy.load(payload.flowsealRoot(), payload.sharedLists(),
                preferences.getString("gameFilterMode", "all"), preferences.getString("ipsetMode", "any"), ipsetSupported);
        targets = Probe.targets(payload.sharedTargets());
    }

    private void runTests() throws IOException, InterruptedException {
        if (strategies.isEmpty()) {
            reloadStrategies();
        }
        updateStatus("testing", "Checking baseline", null, 0, strategies.size());
        Probe.Result baseline = Probe.check(targets);
        if (baseline.green) {
            firewall.stop();
            active = null;
            preferences.edit().remove("activeStrategy").putLong("lastTestAt", System.currentTimeMillis())
                    .putStringSet("greenStrategies", new HashSet<>()).apply();
            updateStatus("monitoring", "Network unrestricted - bypass not required", null, 0, 0);
            return;
        }

        List<Strategy> ordered = new ArrayList<>(strategies);
        String remembered = preferences.getString("activeStrategy", "");
        ordered.sort((a, b) -> {
            if (a.name.equals(remembered)) return -1;
            if (b.name.equals(remembered)) return 1;
            return a.name.compareToIgnoreCase(b.name);
        });
        Set<String> green = new HashSet<>();
        Strategy best = null;
        Strategy selected = null;
        int bestScore = 0;
        int index = 0;
        for (Strategy strategy : ordered) {
            if (!running || hasVpn()) {
                throw new InterruptedException("test interrupted");
            }
            index++;
            updateStatus("testing", "Testing " + index + "/" + ordered.size() + " - " + strategy.name, null, index, ordered.size());
            try {
                firewall.validate(strategy);
                firewall.start(strategy);
                Probe.Result result = Probe.check(targets);
                if (result.score > bestScore) {
                    best = strategy;
                    bestScore = result.score;
                }
                if (result.green) {
                    green.add(strategy.name);
                    if (selected == null) {
                        selected = strategy;
                    }
                    if (strategy.name.equals(remembered)) {
                        break;
                    }
                }
            } catch (Exception ignored) {
            } finally {
                firewall.stop();
            }
        }
        Strategy chosen = selected != null ? selected : best;
        if (chosen == null) {
            throw new IOException("No working strategy");
        }
        startActive(chosen);
        finishTests(green);
    }

    private void finishTests(Set<String> green) {
        preferences.edit().putStringSet("greenStrategies", green)
                .putLong("lastTestAt", System.currentTimeMillis()).apply();
    }

    private void startActive(Strategy strategy) throws IOException {
        firewall.start(strategy);
        active = strategy;
        preferences.edit().putString("activeStrategy", strategy.name).apply();
        updateStatus("monitoring", "Active: " + strategy.name, strategy, 0, 0);
    }

    private boolean scheduledTestDue(long now) {
        long last = preferences.getLong("lastTestAt", 0);
        if (last == 0) {
            return true;
        }
        long window;
        switch (preferences.getString("testSchedule", "onboot")) {
            case "every3days":
                window = 72L * 60 * 60 * 1000;
                break;
            case "weekly":
                window = 168L * 60 * 60 * 1000;
                break;
            case "monthly":
                window = 720L * 60 * 60 * 1000;
                break;
            default:
                return false;
        }
        return now - last >= window;
    }

    private Set<String> greenNames() {
        return preferences.getStringSet("greenStrategies", new HashSet<>());
    }

    private boolean hasVpn() {
        ConnectivityManager manager = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        Network network = manager.getActiveNetwork();
        if (network == null) {
            return false;
        }
        NetworkCapabilities capabilities = manager.getNetworkCapabilities(network);
        return capabilities != null && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
    }

    private void updateNetworkStatus() {
        if (System.currentTimeMillis() % 10000 > 1500) {
            return;
        }
        try {
            JSONArray samples = new JSONArray();
            boolean up = false;
            for (String host : new String[]{"1.1.1.1", "8.8.8.8"}) {
                RootShell.Result ping = RootShell.run("ping -c 1 -W 1 " + host, 3);
                JSONObject sample = new JSONObject();
                sample.put("target", host);
                java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("time=([0-9.]+)").matcher(ping.stdout);
                if (matcher.find()) {
                    sample.put("ms", Double.parseDouble(matcher.group(1)));
                    up = true;
                } else {
                    sample.put("ms", JSONObject.NULL);
                }
                samples.put(sample);
            }
            JSONObject status = readStatus();
            JSONObject network = new JSONObject();
            network.put("up", up);
            network.put("samples", samples);
            status.put("network", network);
            writeStatus(status);
        } catch (Exception ignored) {
        }
    }

    private void updateStatus(String phase, String message, Strategy current, int index, int total) {
        lastMessage = message;
        try {
            JSONObject status = new JSONObject();
            status.put("updatedAt", System.currentTimeMillis());
            status.put("phase", phase);
            status.put("message", message);
            status.put("activeStrategy", current == null ? JSONObject.NULL : current.name);
            status.put("serviceState", current == null ? "none" : "running");
            status.put("payloadVersion", payload.zapretVersion());
            status.put("appVersion", BuildConfig.VERSION_NAME);
            status.put("gameFilterMode", preferences.getString("gameFilterMode", "all"));
            status.put("ipsetMode", preferences.getString("ipsetMode", "any"));
            status.put("testSchedule", preferences.getString("testSchedule", "onboot"));
            status.put("greenStrategies", new JSONArray(new ArrayList<>(greenNames())));
            JSONObject progress = new JSONObject();
            progress.put("index", index);
            progress.put("total", total);
            status.put("progress", progress);
            writeStatus(status);
            NotificationManager manager = getSystemService(NotificationManager.class);
            manager.notify(NOTIFICATION_ID, notification(message));
        } catch (Exception ignored) {
        }
    }

    private JSONObject readStatus() throws Exception {
        File file = new File(getFilesDir(), "status.json");
        if (!file.isFile()) {
            return new JSONObject();
        }
        return new JSONObject(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
    }

    private void writeStatus(JSONObject status) throws IOException {
        File target = new File(getFilesDir(), "status.json");
        File temporary = new File(getFilesDir(), "status.tmp");
        Files.write(temporary.toPath(), status.toString().getBytes(StandardCharsets.UTF_8));
        if (!temporary.renameTo(target)) {
            throw new IOException("cannot write status");
        }
    }

    private void createNotification() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "zlazy engine", NotificationManager.IMPORTANCE_LOW));
    }

    private Notification notification(String text) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pending = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setContentTitle("zlazy")
                .setContentText(text)
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentIntent(pending)
                .setOngoing(true)
                .build();
    }
}
