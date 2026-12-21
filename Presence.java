import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Java 25. Run hourly from a dedicated checkout of the server's own public repository. */
public class Presence {
    static boolean active(Path paper, String address, int port) throws IOException {
        Path dcac = paper.resolve("plugins/DCAC");
        if (!Files.isRegularFile(dcac.resolve("network/cache/directory.txt"))) return false;
        if (Files.readAllLines(dcac.resolve("module.yml")).stream()
                .anyMatch(s -> s.matches("(?i)^network:\\s*(false|off|no)\\s*(#.*)?"))) return false;
        Boolean enabled = null;
        try (var log = Files.newBufferedReader(paper.resolve("logs/latest.log"))) {
            for (String line; (line = log.readLine()) != null;) {
                if (line.contains("]: [DCAC] Enabling DCAC v")) enabled = true;
                if (line.contains("]: [DCAC] Disabling DCAC") || line.contains("]: Stopping server")) enabled = false;
            }
        }
        if (Boolean.FALSE.equals(enabled)) return false;
        // After midnight Paper may have rotated away the startup record.
        if (enabled == null && !Files.isRegularFile(dcac.resolve("training.db-wal"))) return false;
        try (var socket = new Socket()) {
            socket.connect(new InetSocketAddress(address,port),2000);
            return true;
        } catch (ConnectException | SocketTimeoutException offline) { return false; }
    }

    static String git(String... args) throws Exception {
        var command = new ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        var builder = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.INHERIT);
        builder.environment().put("GIT_TERMINAL_PROMPT","0");
        var p = builder.start();
        if (!p.waitFor(45,TimeUnit.SECONDS)) {
            p.destroyForcibly();
            throw new IOException("Git timeout");
        }
        if (p.exitValue()!=0) throw new IOException("Git failed: "+args[0]);
        return new String(p.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).strip();
    }

    static void publish(long now) throws Exception {
        Path file = Path.of("presence.txt");
        if (!Files.isDirectory(Path.of(".git")) || Files.isSymbolicLink(file)
                || !git("branch","--show-current").equals("main")
                || !git("status","--porcelain","--untracked-files=no").isEmpty())
            throw new IOException("Use a clean dedicated main checkout");
        git("fetch","origin","main");
        if (!git("rev-parse","HEAD").equals(git("rev-parse","origin/main"))) {
            if (!git("rev-parse","HEAD^").equals(git("rev-parse","origin/main"))
                    || !git("diff","--name-only","origin/main","HEAD").equals("presence.txt")
                    || !git("log","-1","--format=%s").equals("Update DCAC presence")
                    || !Files.readString(file).matches("[0-9]{10}\\s*"))
                throw new IOException("Synchronize the checkout with origin/main first");
            git("push","origin","HEAD:refs/heads/main");
        }
        if (Files.exists(file)) {
            if (git("ls-files","--","presence.txt").isEmpty()) throw new IOException("Untracked presence.txt");
            long last = Long.parseLong(Files.readString(file).strip());
            if (last<=now && now-last<21600) return;
        }
        Files.writeString(file,now+"\n");
        git("add","--","presence.txt");
        git("-c","user.name=DCAC Presence","-c","user.email=presence@users.noreply.github.com",
                "commit","-m","Update DCAC presence","--","presence.txt");
        git("push","origin","HEAD:refs/heads/main");
    }

    public static void main(String[] args) throws Exception {
        if (args.length!=3) throw new IllegalArgumentException("Presence.java <Paper folder> <local address> <port>");
        if (active(Path.of(args[0]),args[1],Integer.parseInt(args[2]))) publish(Instant.now().getEpochSecond());
        else System.out.println("DCAC Network inactive");
    }
}
