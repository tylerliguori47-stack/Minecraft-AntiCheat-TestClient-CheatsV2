package elite;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;

/** Append-only staff observations, independent of automated evidence. */
public final class StaffNotes {
    private final Path directory;
    public record Page(long total, List<String> lines) {}
    public StaffNotes(Path directory) { this.directory = directory; }
    private Path file(UUID id) { return directory.resolve(id + ".txt"); }
    public void add(UUID id, String player, String author, String note) throws IOException {
        if (note.isBlank() || note.length() > 300 || note.codePoints().anyMatch(c -> Character.isISOControl(c) || c == 167 || Character.getType(c) == Character.FORMAT))
            throw new IllegalArgumentException("Use 1-300 plain-text characters, without formatting or control codes.");
        Files.createDirectories(directory);
        String line = Instant.now() + " | " + safe(author) + " | " + safe(player) + " | " + note.strip();
        Files.writeString(file(id), line + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }
    private static String safe(String s) { return s.replaceAll("[\\p{Cntrl}\\p{Cf}§|]", "_"); }
    public Page recent(UUID id, int limit) throws IOException {
        Deque<String> lines = new ArrayDeque<>(); long total = 0;
        try (BufferedReader reader = Files.newBufferedReader(file(id), StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                total++;
                if (lines.size() == limit) lines.removeFirst();
                lines.addLast(line);
            }
        } catch (NoSuchFileException missing) { return new Page(0, List.of()); }
        List<String> newest = new ArrayList<>(lines); Collections.reverse(newest);
        return new Page(total, List.copyOf(newest));
    }
}
