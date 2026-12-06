package com.snovosk.zlazy;

import android.content.Context;
import android.os.Build;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

final class PayloadManager {
    private static final String BOLVAN_CHECKSUMS = "https://github.com/bol-van/zapret/releases/latest/download/sha256sum.txt";
    private static final String FLOWSEAL_VERSION = "https://raw.githubusercontent.com/Flowseal/zapret-discord-youtube/main/.service/version.txt";
    private final Context context;
    private final File payloadDir;
    private final File sharedDir;

    PayloadManager(Context context) {
        this.context = context.getApplicationContext();
        payloadDir = new File(context.getFilesDir(), "payload");
        sharedDir = new File(context.getFilesDir(), "shared");
    }

    synchronized void provision(boolean checkUpdates) throws IOException {
        String zapretVersion = Http.text(BOLVAN_CHECKSUMS, 200000);
        String zapretTag = findZapretTag(zapretVersion);
        String flowsealVersion = Http.text(FLOWSEAL_VERSION, 100).trim();
        if (!flowsealVersion.matches("[0-9]+(\\.[0-9]+)*")) {
            throw new IOException("invalid Flowseal version");
        }
        File zapretArchive = new File(payloadDir, "zapret-" + zapretTag + ".zip");
        if (checkUpdates || !nfqwsFile().isFile()) {
            if (!zapretArchive.isFile()) {
                payloadDir.mkdirs();
                String actual = Http.download("https://github.com/bol-van/zapret/releases/download/" + zapretTag
                        + "/zapret-" + zapretTag + ".zip", zapretArchive, 20_000_000L);
                verifyChecksum(zapretVersion, "zapret-" + zapretTag + ".zip", actual);
            }
            File target = new File(payloadDir, "zapret-" + zapretTag);
            if (!target.isDirectory()) {
                extractSafe(zapretArchive, target, 250_000_000L);
            }
        }

        File flowsealArchive = new File(payloadDir, "flowseal-" + flowsealVersion + ".zip");
        if (checkUpdates || !flowsealRoot().isDirectory()) {
            if (!flowsealArchive.isFile()) {
                Http.download("https://github.com/Flowseal/zapret-discord-youtube/releases/download/" + flowsealVersion
                        + "/zapret-discord-youtube-" + flowsealVersion + ".zip", flowsealArchive, 20_000_000L);
            }
            File target = new File(payloadDir, "flowseal-" + flowsealVersion);
            if (!target.isDirectory()) {
                extractSafe(flowsealArchive, target, 250_000_000L);
            }
        }
        seedSharedLists();
        RootShell.Result chmod = RootShell.run("chmod 0700 '" + nfqwsFile().getPath() + "'", 10);
        if (!chmod.ok()) {
            throw new IOException("cannot make nfqws executable: " + chmod.stderr);
        }
    }

    File nfqwsFile() throws IOException {
        File root = zapretRoot();
        String abi = abiDirectory();
        File result = new File(root, "binaries/" + abi + "/nfqws");
        if (!result.isFile()) {
            throw new IOException("nfqws is unavailable for " + abi);
        }
        return result;
    }

    File flowsealRoot() throws IOException {
        File[] versions = payloadDir.listFiles((dir, name) -> name.startsWith("flowseal-"));
        if (versions != null) {
            java.util.Arrays.sort(versions, (a, b) -> b.getName().compareTo(a.getName()));
            for (File version : versions) {
                File[] roots = version.listFiles();
                if (roots != null) {
                    for (File root : roots) {
                        if (root.isDirectory() && new File(root, "service.bat").isFile()) {
                            return root;
                        }
                    }
                }
            }
        }
        throw new IOException("Flowseal payload is missing");
    }

    File sharedLists() {
        return new File(sharedDir, "lists");
    }

    File sharedTargets() {
        return new File(sharedDir, "utils/targets.txt");
    }

    String zapretVersion() {
        File[] versions = payloadDir.listFiles((dir, name) -> name.startsWith("zapret-v"));
        if (versions == null || versions.length == 0) {
            return "—";
        }
        java.util.Arrays.sort(versions, (a, b) -> b.getName().compareTo(a.getName()));
        return versions[0].getName().substring("zapret-".length());
    }

    private File zapretRoot() throws IOException {
        File[] versions = payloadDir.listFiles((dir, name) -> name.startsWith("zapret-v"));
        if (versions != null) {
            java.util.Arrays.sort(versions, (a, b) -> b.getName().compareTo(a.getName()));
            for (File version : versions) {
                File[] roots = version.listFiles();
                if (roots != null) {
                    for (File root : roots) {
                        if (new File(root, "binaries").isDirectory()) {
                            return root;
                        }
                    }
                }
            }
        }
        throw new IOException("zapret payload is missing");
    }

    private String abiDirectory() {
        String abi = Build.SUPPORTED_ABIS.length == 0 ? "" : Build.SUPPORTED_ABIS[0];
        switch (abi) {
            case "arm64-v8a":
                return "android-arm64";
            case "armeabi-v7a":
            case "armeabi":
                return "android-arm";
            case "x86":
                return "android-x86";
            case "x86_64":
                return "android-x86_64";
            default:
                return "unsupported-" + abi;
        }
    }

    private static String findZapretTag(String checksums) throws IOException {
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("zapret-(v[0-9.]+)\\.zip").matcher(checksums);
        if (!matcher.find()) {
            throw new IOException("cannot determine zapret release");
        }
        return matcher.group(1);
    }

    private static void verifyChecksum(String checksums, String filename, String actual) throws IOException {
        for (String line : checksums.split("\\R")) {
            String normalized = line.trim().replace('*', ' ');
            if (normalized.endsWith(" " + filename)) {
                String expected = normalized.split("\\s+")[0].toLowerCase(Locale.US);
                if (!expected.equals(actual)) {
                    throw new IOException("zapret SHA-256 mismatch");
                }
                return;
            }
        }
        throw new IOException("zapret checksum is missing");
    }

    private void seedSharedLists() throws IOException {
        File sourceLists = new File(flowsealRoot(), "lists");
        copyMissing(sourceLists, sharedLists());
        File targets = new File(flowsealRoot(), "utils/targets.txt");
        File destination = sharedTargets();
        if (targets.isFile() && !destination.isFile()) {
            copyFile(targets, destination);
        }
        File any = new File(sharedLists(), "ipset-any.txt");
        if (!any.isFile()) {
            writeText(any, "");
        }
        File none = new File(sharedLists(), "ipset-none.txt");
        if (!none.isFile()) {
            writeText(none, "203.0.113.113/32\n");
        }
    }

    private static void copyMissing(File source, File destination) throws IOException {
        if (!source.isDirectory()) {
            return;
        }
        File[] children = source.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            File target = new File(destination, child.getName());
            if (child.isDirectory()) {
                copyMissing(child, target);
            } else if (!target.exists()) {
                copyFile(child, target);
            }
        }
    }

    private static void copyFile(File source, File destination) throws IOException {
        File parent = destination.getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }
        Files.copy(source.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    private static void writeText(File file, String content) throws IOException {
        file.getParentFile().mkdirs();
        Files.write(file.toPath(), content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static void extractSafe(File archive, File destination, long maxBytes) throws IOException {
        if (destination.exists()) {
            deleteTree(destination);
        }
        destination.mkdirs();
        Path root = destination.getCanonicalFile().toPath();
        long total = 0;
        int entries = 0;
        try (ZipInputStream zip = new ZipInputStream(new FileInputStream(archive))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > 10000) {
                    throw new IOException("too many ZIP entries");
                }
                Path target = root.resolve(entry.getName()).normalize();
                if (!target.startsWith(root) || entry.getName().startsWith("/") || entry.getName().contains(":")) {
                    throw new IOException("unsafe ZIP entry");
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(target);
                    continue;
                }
                Files.createDirectories(target.getParent());
                try (FileOutputStream output = new FileOutputStream(target.toFile())) {
                    byte[] buffer = new byte[16384];
                    int read;
                    while ((read = zip.read(buffer)) >= 0) {
                        total += read;
                        if (total > maxBytes) {
                            throw new IOException("ZIP content is too large");
                        }
                        output.write(buffer, 0, read);
                    }
                }
            }
        } catch (IOException error) {
            deleteTree(destination);
            throw error;
        }
    }

    private static void deleteTree(File file) throws IOException {
        if (!file.exists()) {
            return;
        }
        Files.walkFileTree(file.toPath(), new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path path, BasicFileAttributes attrs) throws IOException {
                Files.delete(path);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path path, IOException error) throws IOException {
                Files.delete(path);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
