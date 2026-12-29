import java.io.*;
import java.net.URI;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Dependency-free build script: {@code java Build.java [check|test|bench|run <args>]}.
 * Runs as a source file on any JDK 11+, so keep it free of newer language features.
 */
public class Build {
    static final int MINIMUM_JDK = 24;
    private static final String JUNIT = "junit-platform-console-standalone-1.13.4.jar";
    private static final String JUNIT_URL =
            "https://repo1.maven.org/maven2/org/junit/platform/junit-platform-console-standalone/1.13.4/" + JUNIT;
    private static final String JUNIT_SHA256 = "3fdfc37e29744a9a67dd5365e81467e26fbde0b7aa204e6f8bbe79eeaa7ae892";

    public static void main(String[] args) throws Exception {
        String command = args.length == 0 ? "check" : args[0];
        if (!Arrays.asList("check", "test", "bench", "run").contains(command)) {
            System.err.println("usage: java Build.java [check|test|bench|run <args>]");
            System.exit(64);
        }
        Optional<Path> jdk = select(candidates());
        if (!jdk.isPresent()) {
            System.err.println("No JDK " + MINIMUM_JDK + "+ found (ML-KEM and ML-DSA need JEP 496/497)."
                    + " Set PQC_JDK_HOME or JAVA_HOME to one.");
            System.exit(2);
        }
        Path home = jdk.get();
        System.out.println("Using JDK " + versionOf(home) + " at " + home);
        if (command.equals("check")) return;

        Path out = Paths.get("out");
        deleteRecursively(out);
        boolean testing = command.equals("test");
        List<String> javac = new ArrayList<>(Arrays.asList(tool(home, "javac"),
                "--release", String.valueOf(MINIMUM_JDK), "-Xlint:all,-options", "-Werror", "-d", out.toString()));
        javac.addAll(sources(Paths.get("src", "main", "java")));
        if (testing) {
            javac.addAll(Arrays.asList("-cp", junit().toString(), "Build.java"));
            javac.addAll(sources(Paths.get("src", "test", "java")));
        }
        exitOnFailure(javac);

        List<String> java = new ArrayList<>(Collections.singletonList(tool(home, "java")));
        if (testing) {
            java.addAll(Arrays.asList("-jar", junit().toString(), "execute", "-cp", out.toString(),
                    "--scan-classpath", "--details=tree", "--disable-banner", "--fail-if-no-tests"));
        } else {
            java.addAll(Arrays.asList("-cp", out.toString(), "pqcdemo.Main"));
            if (command.equals("bench")) java.add("bench");
            java.addAll(Arrays.asList(args).subList(1, args.length));
        }
        exitOnFailure(java);
    }

    /** Explicit settings first, then the running JVM and the usual installation folders. */
    private static List<Path> candidates() throws IOException {
        for (String variable : new String[] {"PQC_JDK_HOME", "JAVA_HOME"}) {
            String value = System.getenv(variable);
            if (value != null && !value.isEmpty() && select(Collections.singletonList(Paths.get(value))).isPresent()) {
                return Collections.singletonList(Paths.get(value));
            }
        }
        List<Path> homes = new ArrayList<>();
        homes.add(Paths.get(System.getProperty("java.home")));
        String user = System.getProperty("user.home");
        for (String parent : new String[] {"C:\\Program Files\\Java", "C:\\Program Files\\Eclipse Adoptium",
                "C:\\Program Files\\Microsoft", "/usr/lib/jvm", "/Library/Java/JavaVirtualMachines", user + "/.jdks"}) {
            Path directory = Paths.get(parent);
            if (!Files.isDirectory(directory)) continue;
            try (Stream<Path> children = Files.list(directory)) {
                children.forEach(child -> {
                    homes.add(child);
                    homes.add(child.resolve("Contents").resolve("Home"));
                });
            }
        }
        return homes;
    }

    /** Newest full JDK (has javac) whose version is at least {@link #MINIMUM_JDK}. */
    static Optional<Path> select(List<Path> homes) {
        return homes.stream()
                .filter(home -> Files.exists(home.resolve("bin").resolve("javac"))
                        || Files.exists(home.resolve("bin").resolve("javac.exe")))
                .filter(home -> featureVersion(versionOf(home)) >= MINIMUM_JDK)
                .max(Comparator.comparingInt(home -> featureVersion(versionOf(home))));
    }

    private static String versionOf(Path home) {
        try {
            for (String line : Files.readAllLines(home.resolve("release"))) {
                if (line.startsWith("JAVA_VERSION=")) return line.substring(13).replace("\"", "");
            }
        } catch (IOException unreadable) {
            return "";
        }
        return "";
    }

    static int featureVersion(String version) {
        Matcher matcher = Pattern.compile("^(?:1\\.)?(\\d{1,4})").matcher(version);
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : 0;
    }

    private static String tool(Path home, String name) {
        return home.resolve("bin").resolve(name).toString();
    }

    private static List<String> sources(Path root) throws IOException {
        try (Stream<Path> files = Files.walk(root)) {
            List<String> result = new ArrayList<>();
            files.filter(file -> file.toString().endsWith(".java")).forEach(file -> result.add(file.toString()));
            return result;
        }
    }

    /** The only third-party artifact (tests only), pinned by SHA-256. PQC_JUNIT_JAR skips the download. */
    private static Path junit() throws Exception {
        String override = System.getenv("PQC_JUNIT_JAR");
        Path jar = override != null ? Paths.get(override) : Paths.get(".cache", JUNIT);
        if (!Files.exists(jar)) {
            Files.createDirectories(jar.toAbsolutePath().getParent());
            System.out.println("Downloading " + JUNIT_URL);
            try (InputStream in = URI.create(JUNIT_URL).toURL().openStream()) {
                Files.copy(in, jar);
            }
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(jar))) {
            hex.append(String.format("%02x", b & 0xff));
        }
        if (!hex.toString().equals(JUNIT_SHA256)) {
            throw new SecurityException("SHA-256 mismatch for " + jar);
        }
        return jar;
    }

    private static void deleteRecursively(Path root) throws IOException {
        if (!Files.exists(root)) return;
        try (Stream<Path> paths = Files.walk(root)) {
            List<Path> all = new ArrayList<>();
            paths.forEach(all::add);
            Collections.reverse(all);
            for (Path path : all) Files.delete(path);
        }
    }

    private static void exitOnFailure(List<String> command) throws IOException, InterruptedException {
        int status = new ProcessBuilder(command).inheritIO().start().waitFor();
        if (status != 0) System.exit(status);
    }
}
