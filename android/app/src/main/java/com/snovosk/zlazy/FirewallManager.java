package com.snovosk.zlazy;

import java.io.File;
import java.io.IOException;

final class FirewallManager {
    private final File nfqws;
    private final File pidFile;
    private Strategy active;

    FirewallManager(File payload) {
        nfqws = payload;
        pidFile = new File(payload.getParentFile().getParentFile(), "nfqws.pid");
    }

    boolean ipsetSupported() {
        return RootShell.run("command -v ipset >/dev/null 2>&1 && ipset list -n >/dev/null 2>&1", 10).ok();
    }

    void validate(Strategy strategy) throws IOException {
        String command = quote(nfqws.getAbsolutePath()) + " " + strategy.arguments + " --dry-run";
        RootShell.Result result = RootShell.run(command, 20);
        if (!result.ok()) {
            throw new IOException(strategy.name + ": unsupported arguments: " + result.stderr);
        }
    }

    synchronized void start(Strategy strategy) throws IOException {
        stop();
        String command = quote(nfqws.getAbsolutePath()) + " " + strategy.arguments
                + " --uid 1 --qnum=200 --daemon --pidfile=" + quote(pidFile.getAbsolutePath());
        RootShell.Result started = RootShell.run(command, 25);
        if (!started.ok()) {
            throw new IOException("nfqws start failed: " + started.stderr);
        }
        try {
            apply(strategy, true);
            active = strategy;
        } catch (IOException error) {
            apply(strategy, false);
            stopProcess();
            throw error;
        }
    }

    synchronized void stop() {
        if (active != null) {
            try {
                apply(active, false);
            } catch (IOException ignored) {
            }
            active = null;
        }
        cleanupRules();
        stopProcess();
    }

    private void cleanupRules() {
        RootShell.Result result = RootShell.run("iptables -t mangle -S OUTPUT", 10);
        if (!result.ok()) {
            return;
        }
        for (String line : result.stdout.split("\\R")) {
            if (line.startsWith("-A OUTPUT") && line.contains("--queue-num 200")) {
                RootShell.run("iptables -t mangle -D OUTPUT" + line.substring("-A OUTPUT".length()), 5);
            }
        }
    }

    boolean isRunning() {
        RootShell.Result result = RootShell.run("test -f '" + pidFile.getAbsolutePath()
                + "' && kill -0 $(cat '" + pidFile.getAbsolutePath() + "') >/dev/null 2>&1", 5);
        return result.ok();
    }

    private void stopProcess() {
        RootShell.run("if test -f '" + pidFile.getAbsolutePath() + "'; then kill $(cat '"
                + pidFile.getAbsolutePath() + "') >/dev/null 2>&1 || true; rm -f '"
                + pidFile.getAbsolutePath() + "'; fi", 10);
    }

    private void apply(Strategy strategy, boolean add) throws IOException {
        if (!strategy.tcpPorts.matches("[0-9,\\-]+") || !strategy.udpPorts.matches("[0-9,\\-]+")) {
            throw new IOException("invalid port filter");
        }
        String tcp = rule("tcp", strategy.tcpPorts, add);
        RootShell.Result tcpResult = RootShell.run(tcp, 20);
        if (!tcpResult.ok()) {
            throw new IOException("TCP firewall setup failed: " + tcpResult.stderr);
        }
        String udp = rule("udp", strategy.udpPorts, add);
        RootShell.Result udpResult = RootShell.run(udp, 20);
        if (!udpResult.ok()) {
            if (add) {
                RootShell.run(rule("tcp", strategy.tcpPorts, false), 10);
            }
            throw new IOException("UDP firewall setup failed: " + udpResult.stderr);
        }
    }

    private String rule(String protocol, String ports, boolean add) {
        String spec = " -p " + protocol + " -m multiport --dports " + ports
                + " -m connbytes --connbytes-dir=original --connbytes-mode=packets --connbytes 1:6"
                + " -m mark ! --mark 0x40000000/0x40000000 -j NFQUEUE --queue-num 200 --queue-bypass";
        if (add) {
            return "iptables -t mangle -C OUTPUT" + spec + " >/dev/null 2>&1 || iptables -t mangle -A OUTPUT" + spec;
        }
        return "while iptables -t mangle -C OUTPUT" + spec + " >/dev/null 2>&1; do iptables -t mangle -D OUTPUT" + spec + "; done";
    }

    static void installBootHook() {
        String script = "#!/system/bin/sh\n"
                + "am startservice -n com.snovosk.zlazy/.EngineService >/dev/null 2>&1 &\n";
        String encoded = android.util.Base64.encodeToString(script.getBytes(java.nio.charset.StandardCharsets.UTF_8), android.util.Base64.NO_WRAP);
        RootShell.run("mkdir -p /data/adb/service.d; echo '" + encoded + "' | base64 -d > /data/adb/service.d/zlazy.sh; chmod 0755 /data/adb/service.d/zlazy.sh", 10);
    }

    private static String quote(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }
}
