package dev.inky.client.core;

import dev.inky.client.InkyClient;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Saving files so that nothing is ever lost to a crash or a file that will not read.
 *
 * <p>{@code Files.writeString} empties the file before writing, so a crash or power cut in between
 * left an empty or half-written file. The next launch could not read it, started from nothing, and
 * the first save wrote that nothing over the file: every waypoint, friend or setting gone.
 * {@link #writeString} writes a temporary file beside it and swaps it in with one rename, so the
 * file on disk is always a complete old or new version. {@link #keepBroken} keeps a copy of a
 * file that could not be read before anything can save over it.
 */
public final class SafeFiles {

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private SafeFiles() {}

    /** Writes the text in full, or leaves the old file as it was. */
    public static void writeString(Path file, String text) throws IOException {
        Path dir = file.toAbsolutePath().getParent();
        if (dir != null) Files.createDirectories(dir);
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, text);
        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * Keeps a copy of a file that could not be read, as {@code <name>.broken-<date>}, and says so.
     * Call it before carrying on without the file's contents, since the next save replaces it.
     */
    public static void keepBroken(Path file, Exception cause) {
        if (!Files.isRegularFile(file)) return;
        Path copy = file.resolveSibling(file.getFileName() + ".broken-" + LocalDateTime.now().format(STAMP));
        try {
            Files.copy(file, copy, StandardCopyOption.REPLACE_EXISTING);
            InkyClient.LOG.error("Could not read {}; kept a copy as {}", file.getFileName(), copy.getFileName(), cause);
            InkyClient.NOTIFICATIONS.push("Could not read " + file.getFileName() + ": a copy is kept as " + copy.getFileName(), false);
        } catch (IOException e) {
            InkyClient.LOG.error("Could not read {}, nor keep a copy of it", file.getFileName(), cause);
        }
    }
}
