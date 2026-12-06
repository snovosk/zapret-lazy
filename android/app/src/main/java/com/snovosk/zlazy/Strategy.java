package com.snovosk.zlazy;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

final class Strategy {
    final String name;
    final String arguments;
    final String tcpPorts;
    final String udpPorts;

    private Strategy(String name, String arguments, String tcpPorts, String udpPorts) {
        this.name = name;
        this.arguments = arguments;
        this.tcpPorts = tcpPorts;
        this.udpPorts = udpPorts;
    }

    String displayName() {
        String base = name.endsWith(".bat") ? name.substring(0, name.length() - 4) : name;
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("^general\\s*\\((.+)\\)$").matcher(base);
        return matcher.matches() ? matcher.group(1) : base.equals("general") ? "base" : base;
    }

    static List<Strategy> load(File flowsealRoot, File lists, String gameMode, String ipsetMode, boolean ipsetSupported) throws IOException {
        if (ipsetMode.equals("loaded") && !ipsetSupported) {
            throw new IOException("IPSet is not supported by this kernel");
        }
        File[] files = flowsealRoot.listFiles((dir, name) -> name.startsWith("general") && name.endsWith(".bat"));
        if (files == null) {
            throw new IOException("no strategies found");
        }
        java.util.Arrays.sort(files, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        List<Strategy> result = new ArrayList<>();
        for (File file : files) {
            result.add(parse(file, new File(flowsealRoot, "bin"), lists, gameMode, ipsetMode, ipsetSupported));
        }
        return result;
    }

    private static Strategy parse(File file, File bin, File lists, String gameMode, String ipsetMode, boolean ipsetSupported) throws IOException {
        String script = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        String joined = script.replace("^", "").replace("\r", "").replace("\n", " ");
        java.util.regex.Matcher start = java.util.regex.Pattern.compile("winws\\.exe\"?\\s+").matcher(joined);
        if (!start.find()) {
            throw new IOException("cannot parse " + file.getName());
        }
        String arguments = joined.substring(start.end());
        arguments = arguments.replace("%GameFilterTCP%", gamePorts(gameMode, true));
        arguments = arguments.replace("%GameFilterUDP%", gamePorts(gameMode, false));
        arguments = arguments.replace("%BIN%", bin.getAbsolutePath());
        arguments = arguments.replace("%LISTS%", lists.getAbsolutePath());

        String tcp = firstOption(arguments, "--wf-tcp=", "80,443");
        String udp = firstOption(arguments, "--wf-udp=", "443");
        arguments = arguments.replaceAll("--wf-(tcp|udp)=[^ ]+", "");

        if (!ipsetSupported) {
            arguments = arguments.replaceAll("--ipset(-exclude)?=(\"[^\"]*\"|[^ ]+)", "");
        } else {
            String ipsetFile = ipsetMode.equals("loaded") ? "ipset-all.txt" : ipsetMode.equals("none") ? "ipset-none.txt" : "ipset-any.txt";
            arguments = arguments.replaceAll("--ipset=(\"[^\"]*\"|[^ ]+)", "--ipset=" + new File(lists, ipsetFile).getAbsolutePath());
        }
        arguments = arguments.replaceAll("\\s+", " ").trim();
        return new Strategy(file.getName(), arguments, tcp, udp);
    }

    private static String firstOption(String arguments, String option, String fallback) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(option) + "([^ ]+)").matcher(arguments);
        return matcher.find() ? matcher.group(1) : fallback;
    }

    private static String gamePorts(String mode, boolean tcp) {
        if (mode.equals("disabled")) {
            return "12";
        }
        if (mode.equals("all")) {
            return "1024-65535";
        }
        if (tcp && mode.equals("tcp")) {
            return "1024-65535";
        }
        if (!tcp && mode.equals("udp")) {
            return "1024-65535";
        }
        return "12";
    }

    static List<String> displayNames(List<Strategy> strategies, List<String> greenNames) {
        List<String> result = new ArrayList<>();
        for (Strategy strategy : strategies) {
            if (greenNames.contains(strategy.name)) {
                result.add(strategy.displayName());
            }
        }
        return Collections.unmodifiableList(result);
    }
}
