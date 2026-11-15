package dev.inky.client.schematic;

import dev.inky.client.InkyClient;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * The schematics folder: {@code .minecraft/schematics}, the one Litematica uses too, so files
 * already there show up and files downloaded here are there for Litematica as well.
 */
public final class SchematicLibrary {

    private SchematicLibrary() {}

    public static Path folder() {
        Path dir = FabricLoader.getInstance().getGameDir().resolve("schematics");
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            InkyClient.LOG.warn("Could not make the schematics folder {}", dir, e);
        }
        return dir;
    }

    /** Every schematic in the folder and its subfolders, newest first. */
    public static List<Path> list() {
        Path dir = folder();
        try (Stream<Path> files = Files.walk(dir, 4)) {
            return files.filter(Files::isRegularFile)
                .filter(p -> SchematicReader.supported(p.getFileName().toString()))
                .sorted(Comparator.comparingLong(SchematicLibrary::modified).reversed())
                .toList();
        } catch (IOException e) {
            InkyClient.LOG.warn("Could not list {}", dir, e);
            return List.of();
        }
    }

    private static long modified(Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }

    /** A file in the folder by (part of) its name, ignoring case; exact names win. */
    public static Path find(String name) {
        String want = name.toLowerCase(java.util.Locale.ROOT);
        Path partial = null;
        for (Path p : list()) {
            String file = p.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
            if (file.equals(want) || file.replaceFirst("\\.[^.]+$", "").equals(want)) return p;
            if (partial == null && file.contains(want)) partial = p;
        }
        return partial;
    }
}
