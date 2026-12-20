import java.nio.file.*;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Java 25. Run from a dedicated checkout of the partner's public repository. */
public class Publish {
    static int git(String... args) throws Exception {
        var command = new ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        var process = new ProcessBuilder(command).inheritIO();
        process.environment().put("GIT_TERMINAL_PROMPT","0");
        return process.start().waitFor();
    }

    static void check(boolean ok) {
        if (!ok) throw new IllegalStateException("Check signed model, clean checkout, branch and Git permissions");
    }

    static String verified(Path network, String pinned) throws Exception {
        Path source = network.resolve("model.txt");
        check(Files.size(source)<16384);
        String packet = Files.readString(source);
        String[] parts = packet.stripTrailing().split("\n",2);
        check(parts.length==2 && parts[1].matches("dcac-model-v1 [0-9]{1,18} [-0-9.,]+ [-A-Za-z0-9+/=]+"));
        var key = KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(pinned)));
        var verifier = Signature.getInstance("Ed25519");
        verifier.initVerify(key);
        verifier.update(parts[1].getBytes(UTF_8));
        check(verifier.verify(Base64.getDecoder().decode(parts[0])));
        return parts[0]+"\n"+parts[1]+"\n";
    }

    public static void main(String[] args) throws Exception {
        if (args.length!=2) throw new IllegalArgumentException("java Publish.java <network-folder> <public-key-base64>");
        String packet = verified(Path.of(args[0]),args[1]);
        Path target = Path.of("model.txt");
        check(Files.isDirectory(Path.of(".git")) && !Files.isSymbolicLink(target));
        check(git("symbolic-ref","--quiet","HEAD")==0);
        var branch = new ProcessBuilder("git","branch","--show-current").start();
        check(new String(branch.getInputStream().readAllBytes(),UTF_8).strip().equals("main") && branch.waitFor()==0);
        check(git("diff","--cached","--quiet")==0 && git("diff","--quiet")==0);
        if (!Files.exists(target) || !Files.readString(target).equals(packet)) {
            Files.writeString(target,packet);
            check(git("add","--","model.txt")==0);
            check(git("commit","-m","Update signed DCAC model","--","model.txt")==0);
        }
        check(git("push","origin","HEAD:refs/heads/main")==0);
    }
}
