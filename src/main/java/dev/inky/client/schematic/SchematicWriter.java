package dev.inky.client.schematic;

import net.minecraft.SharedConstants;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.level.block.state.BlockState;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Saves a schematic as a Sponge {@code .schem}, version 3: the format WorldEdit, FAWE, schemat.io and
 * Litematica all open, so a build saved here goes anywhere. Blocks only: the items in a chest and
 * the like are not known to the client, so they are not in the file.
 */
public final class SchematicWriter {

    private SchematicWriter() {}

    public static void write(Schematic s, Path file) throws IOException {
        int w = s.sizeX(), h = s.sizeY(), l = s.sizeZ();
        if (w > 65535 || h > 65535 || l > 65535) throw new IOException("Too big for a .schem: " + w + "x" + h + "x" + l);

        // The palette as written: only entries actually used, air first.
        BlockState[] palette = s.palette();
        int[] written = new int[palette.length];
        java.util.Arrays.fill(written, -1);
        CompoundTag paletteTag = new CompoundTag();
        int next = 0;
        written[0] = next++;
        paletteTag.putInt(BlockStateParser.serialize(palette[0]), 0);

        // Blocks x fastest, then z, then y, each palette id a varint.
        ByteArrayOutputStream data = new ByteArrayOutputStream(Math.max(16, (int) Math.min(Integer.MAX_VALUE - 8, (long) w * h * l)));
        for (int y = 0; y < h; y++) {
            for (int z = 0; z < l; z++) {
                for (int x = 0; x < w; x++) {
                    int id = s.paletteIndex(x, y, z);
                    if (written[id] < 0) {
                        written[id] = next++;
                        paletteTag.putInt(BlockStateParser.serialize(palette[id]), written[id]);
                    }
                    int v = written[id];
                    while ((v & ~0x7F) != 0) {
                        data.write((v & 0x7F) | 0x80);
                        v >>>= 7;
                    }
                    data.write(v);
                }
            }
        }

        CompoundTag blocks = new CompoundTag();
        blocks.put("Palette", paletteTag);
        blocks.putByteArray("Data", data.toByteArray());
        blocks.put("BlockEntities", new ListTag());

        CompoundTag schematic = new CompoundTag();
        schematic.putInt("Version", 3);
        schematic.putInt("DataVersion", SharedConstants.getCurrentVersion().dataVersion().version());
        schematic.putShort("Width", (short) w);
        schematic.putShort("Height", (short) h);
        schematic.putShort("Length", (short) l);
        schematic.putIntArray("Offset", new int[] {0, 0, 0});
        CompoundTag metadata = new CompoundTag();
        metadata.putString("Name", s.name());
        metadata.putLong("Date", System.currentTimeMillis());
        schematic.put("Metadata", metadata);
        schematic.put("Blocks", blocks);

        CompoundTag root = new CompoundTag();
        root.put("Schematic", schematic);
        Files.createDirectories(file.toAbsolutePath().getParent());
        Path temp = file.resolveSibling(file.getFileName() + ".part");
        NbtIo.writeCompressed(root, temp);
        Files.move(temp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }
}
