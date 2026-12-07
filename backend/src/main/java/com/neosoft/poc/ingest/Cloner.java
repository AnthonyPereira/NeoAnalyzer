package com.neosoft.poc.ingest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.transport.CredentialsProvider;
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Clonage JGit (E1-03). Le jeton n'est jamais logué. */
@Component
public class Cloner {
    public static final int MAX_SIZE_KB = 51200;

    private final String token;

    public Cloner(@Value("${GITHUB_TOKEN:}") String token) {
        this.token = token == null ? "" : token.trim();
    }

    public static void ensureSize(Integer sizeKb) {
        if (sizeKb != null && sizeKb > MAX_SIZE_KB) {
            throw new IllegalStateException("Dépôt trop volumineux (> 50 Mo)");
        }
    }

    /** SHA distant de la branche (ou de HEAD si branch est null). */
    public String remoteSha(String url, String branch) throws Exception {
        String wanted = branch == null || branch.isBlank() ? "HEAD" : "refs/heads/" + branch;
        var cmd = Git.lsRemoteRepository().setRemote(url).setTimeout(60);
        CredentialsProvider cp = credentials(url);
        if (cp != null) {
            cmd.setCredentialsProvider(cp);
        }
        for (Ref ref : cmd.call()) {
            if (ref.getName().equals(wanted) && ref.getObjectId() != null) {
                return ref.getObjectId().name();
            }
        }
        throw new IllegalStateException("Branche introuvable sur le dépôt distant : " + wanted);
    }

    /** Clone dans dir (recréé) et renvoie le SHA réel du HEAD cloné. */
    public String clone(String url, String branch, Path dir, boolean shallow) throws Exception {
        deleteRecursively(dir);
        Files.createDirectories(dir.getParent());
        var cmd = Git.cloneRepository().setURI(url).setDirectory(dir.toFile()).setTimeout(60);
        if (branch != null && !branch.isBlank()) {
            cmd.setBranch("refs/heads/" + branch).setBranchesToClone(List.of("refs/heads/" + branch));
        }
        if (shallow) {
            cmd.setDepth(1);
        }
        CredentialsProvider cp = credentials(url);
        if (cp != null) {
            cmd.setCredentialsProvider(cp);
        }
        try (Git git = cmd.call()) {
            return git.getRepository().resolve("HEAD").name();
        }
    }

    private CredentialsProvider credentials(String url) {
        if (token.isEmpty() || !url.startsWith("https://github.com/")) {
            return null;
        }
        return new UsernamePasswordCredentialsProvider("x-access-token", token);
    }

    public static void deleteRecursively(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> s = Files.walk(dir)) {
            for (Path p : (Iterable<Path>) s.sorted(Comparator.reverseOrder())::iterator) {
                p.toFile().setWritable(true);
                Files.delete(p);
            }
        }
    }
}
