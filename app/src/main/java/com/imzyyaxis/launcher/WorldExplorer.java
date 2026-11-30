package com.imzyyaxis.launcher;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

/** Offline reader for Java Edition saves. It never writes Minecraft region/chunk data. */
final class WorldExplorer {
    private static final int MAX_REGION_FILES = 128;
    private static final int MAX_SCANNED_CHUNKS = 4096;
    private static final int MAX_CHUNK_BYTES = 8 * 1024 * 1024;
    private static final int MAX_NBT_BYTES = 16 * 1024 * 1024;
    private static final int MAX_STRUCTURES = 1200;
    private static final int MAX_BIOMES = 1400;
    private static final int MAX_HOSTILES = 500;

    private WorldExplorer() { }

    static JSONObject listWorlds(File instanceDir) {
        JSONObject result = new JSONObject();
        JSONArray worlds = new JSONArray();
        try {
            File saves = new File(InstanceAssetManager.ensureGameLayout(instanceDir), "saves");
            File[] entries = saves.listFiles();
            if (entries != null) {
                List<File> sorted = new ArrayList<>();
                for (File entry : entries) {
                    if (entry.isDirectory() && new File(entry, "level.dat").isFile()) sorted.add(entry);
                }
                Collections.sort(sorted, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
                for (File dir : sorted) {
                    JSONObject item = new JSONObject();
                    item.put("id", dir.getName());
                    item.put("folder", dir.getName());
                    item.put("lastModified", dir.lastModified());
                    item.put("bytes", directoryBytesBounded(dir, 2_000));
                    worlds.put(item);
                }
            }
            result.put("ok", true);
            result.put("worlds", worlds);
            result.put("message", worlds.length() == 0
                    ? "Belum ada save Java Edition di folder .minecraft/saves."
                    : worlds.length() + " world ditemukan.");
        } catch (JSONException | java.io.IOException exception) {
            return error("Gagal membuat daftar world: " + exception.getMessage());
        }
        return result;
    }

    static JSONObject inspectWorld(File worldDir) {
        if (worldDir == null || !worldDir.isDirectory() || !new File(worldDir, "level.dat").isFile()) {
            return error("Folder world tidak valid atau level.dat tidak ditemukan.");
        }
        JSONObject result = new JSONObject();
        JSONObject world = new JSONObject();
        JSONObject spawn = new JSONObject();
        JSONArray structures = new JSONArray();
        JSONArray biomes = new JSONArray();
        JSONArray hostiles = new JSONArray();
        JSONObject scan = new JSONObject();
        ScanState state = new ScanState();
        try {
            Map<String, Object> levelRoot = readCompressedNbt(new File(worldDir, "level.dat"));
            Map<String, Object> data = map(first(levelRoot.get("Data"), levelRoot));
            String levelName = string(data.get("LevelName"), worldDir.getName());
            int spawnX = integer(data.get("SpawnX"), 0);
            int spawnY = integer(data.get("SpawnY"), 64);
            int spawnZ = integer(data.get("SpawnZ"), 0);
            int dataVersion = integer(data.get("DataVersion"), 0);
            Map<String, Object> version = map(data.get("Version"));
            world.put("folder", worldDir.getName());
            world.put("name", levelName);
            world.put("dataVersion", dataVersion);
            world.put("gameVersion", string(version.get("Name"), "Unknown"));
            world.put("lastPlayed", number(data.get("LastPlayed"), 0L));
            world.put("seed", readWorldSeed(data));
            spawn.put("x", spawnX);
            spawn.put("y", spawnY);
            spawn.put("z", spawnZ);
            spawn.put("source", "level.dat Data.SpawnX/Y/Z");
            spawn.put("dimension", "minecraft:overworld");

            Set<String> seenStructures = new HashSet<>();
            Set<String> seenBiomes = new HashSet<>();
            Set<String> seenHostiles = new HashSet<>();
            scanDimension(worldDir, "minecraft:overworld", state, structures, biomes, hostiles,
                    seenStructures, seenBiomes, seenHostiles, spawnX, spawnY, spawnZ);
            scanDimension(new File(worldDir, "DIM-1"), "minecraft:the_nether", state, structures,
                    biomes, hostiles, seenStructures, seenBiomes, seenHostiles, spawnX, spawnY, spawnZ);
            scanDimension(new File(worldDir, "DIM1"), "minecraft:the_end", state, structures,
                    biomes, hostiles, seenStructures, seenBiomes, seenHostiles, spawnX, spawnY, spawnZ);

            int totalRegions = countDimensionRegionFiles(worldDir);
            state.truncated = state.truncated || totalRegions > MAX_REGION_FILES * 3 || state.chunks >= MAX_SCANNED_CHUNKS;
            scan.put("regionsScanned", state.regions);
            scan.put("regionsFound", totalRegions);
            scan.put("chunksScanned", state.chunks);
            scan.put("truncated", state.truncated);
            scan.put("note", "Hasil berasal dari data save yang tersimpan. Entitas yang belum tersimpan di disk atau data yang dipangkas batas scan tidak akan terlihat.");
            result.put("ok", true);
            result.put("world", world);
            result.put("spawn", spawn);
            result.put("structures", structures);
            result.put("biomes", biomes);
            result.put("hostileMobs", hostiles);
            result.put("bases", readBases(worldDir));
            result.put("scan", scan);
        } catch (Exception exception) {
            return error("World tidak dapat dibaca: " + safeMessage(exception));
        }
        return result;
    }

    static JSONObject saveBase(File worldDir, String name, double x, double y, double z, String dimension) {
        String cleanName = name == null ? "" : name.trim();
        if (cleanName.isEmpty() || cleanName.length() > 48) return error("Nama base wajib 1 sampai 48 karakter.");
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                || Math.abs(x) > 30_000_000 || Math.abs(z) > 30_000_000 || y < -2048 || y > 2048) {
            return error("Koordinat di luar batas yang didukung.");
        }
        if (worldDir == null || !new File(worldDir, "level.dat").isFile()) return error("World tidak ditemukan.");
        try {
            JSONArray bases = readBases(worldDir);
            JSONArray updated = new JSONArray();
            for (int i = 0; i < bases.length(); i++) {
                JSONObject base = bases.optJSONObject(i);
                if (base != null && !base.optString("name", "").equalsIgnoreCase(cleanName)) updated.put(base);
            }
            JSONObject base = new JSONObject();
            base.put("id", UUID.randomUUID().toString());
            base.put("name", cleanName);
            base.put("x", roundCoordinate(x));
            base.put("y", roundCoordinate(y));
            base.put("z", roundCoordinate(z));
            base.put("dimension", cleanDimension(dimension));
            base.put("updatedAt", System.currentTimeMillis());
            updated.put(base);
            writeBases(worldDir, updated);
            JSONObject result = new JSONObject();
            result.put("ok", true);
            result.put("base", base);
            result.put("bases", updated);
            result.put("message", "Base " + cleanName + " berhasil disimpan.");
            return result;
        } catch (Exception exception) {
            return error("Base gagal disimpan: " + safeMessage(exception));
        }
    }

    static JSONObject deleteBase(File worldDir, String baseId) {
        if (worldDir == null || !new File(worldDir, "level.dat").isFile()) return error("World tidak ditemukan.");
        JSONArray bases = readBases(worldDir);
        JSONArray updated = new JSONArray();
        boolean found = false;
        for (int i = 0; i < bases.length(); i++) {
            JSONObject base = bases.optJSONObject(i);
            if (base == null) continue;
            if (base.optString("id", "").equals(baseId)) found = true;
            else updated.put(base);
        }
        if (!found) return error("Base tidak ditemukan.");
        try {
            writeBases(worldDir, updated);
            JSONObject result = new JSONObject();
            result.put("ok", true);
            result.put("bases", updated);
            result.put("message", "Base berhasil dihapus.");
            return result;
        } catch (Exception exception) {
            return error("Base gagal dihapus: " + safeMessage(exception));
        }
    }

    private static JSONArray readBases(File worldDir) {
        File file = new File(worldDir, "axis-waypoints.json");
        if (!file.isFile() || file.length() > 256 * 1024) return new JSONArray();
        try (FileInputStream input = new FileInputStream(file); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int read;
            while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
            return new JSONArray(new String(output.toByteArray(), StandardCharsets.UTF_8));
        } catch (Exception ignored) {
            return new JSONArray();
        }
    }

    private static void writeBases(File worldDir, JSONArray bases) throws IOException {
        File destination = new File(worldDir, "axis-waypoints.json");
        File temporary = new File(worldDir, "axis-waypoints.json.tmp");
        byte[] bytes = bases.toString().getBytes(StandardCharsets.UTF_8);
        try (FileOutputStream output = new FileOutputStream(temporary)) {
            output.write(bytes);
            output.getFD().sync();
        }
        if (!temporary.renameTo(destination)) {
            try (FileOutputStream output = new FileOutputStream(destination)) { output.write(bytes); output.getFD().sync(); }
            if (!temporary.delete() && temporary.exists()) throw new IOException("temporary waypoint file cannot be removed");
        }
    }

    private static void scanDimension(File dimensionDir, String dimension, ScanState state,
            JSONArray structures, JSONArray biomes, JSONArray hostiles, Set<String> seenStructures,
            Set<String> seenBiomes, Set<String> seenHostiles, int spawnX, int spawnY, int spawnZ) {
        scanRegionDirectory(new File(dimensionDir, "region"), false, state, structures, biomes, hostiles,
                seenStructures, seenBiomes, seenHostiles, spawnX, spawnY, spawnZ, dimension);
        File entityDirectory = new File(dimensionDir, "entities");
        if (entityDirectory.isDirectory() && state.chunks < MAX_SCANNED_CHUNKS) {
            scanRegionDirectory(entityDirectory, true, state, structures, biomes, hostiles,
                    seenStructures, seenBiomes, seenHostiles, spawnX, spawnY, spawnZ, dimension);
        }
    }

    private static int countDimensionRegionFiles(File worldDir) {
        int total = 0;
        File[] dimensions = {worldDir, new File(worldDir, "DIM-1"), new File(worldDir, "DIM1")};
        for (File dimension : dimensions) {
            File regionDir = new File(dimension, "region");
            File[] files = regionDir.listFiles((dir, name) -> name.matches("r.-?\\d+.-?\\d+\\.mca"));
            if (files != null) total += files.length;
        }
        return total;
    }

    private static void scanRegionDirectory(File directory, boolean entityOnly, ScanState state,
            JSONArray structures, JSONArray biomes, JSONArray hostiles, Set<String> seenStructures,
            Set<String> seenBiomes, Set<String> seenHostiles, int spawnX, int spawnY, int spawnZ, String dimension) {
        File[] files = directory.listFiles((dir, name) -> name.matches("r.-?\\d+.-?\\d+\\.mca"));
        if (files == null) return;
        final int centerX = spawnX;
        final int centerZ = spawnZ;
        java.util.Arrays.sort(files, Comparator.comparingLong(file -> regionDistance(file, centerX, centerZ)));
        int limit = Math.min(files.length, MAX_REGION_FILES);
        if (files.length > limit) state.truncated = true;
        for (int i = 0; i < limit && state.chunks < MAX_SCANNED_CHUNKS; i++) {
            if (readRegion(files[i], entityOnly, state, structures, biomes, hostiles,
                    seenStructures, seenBiomes, seenHostiles, spawnY, dimension)) state.regions++;
        }
    }

    private static boolean readRegion(File region, boolean entityOnly, ScanState state,
            JSONArray structures, JSONArray biomes, JSONArray hostiles, Set<String> seenStructures,
            Set<String> seenBiomes, Set<String> seenHostiles, int spawnY, String dimension) {
        boolean opened = false;
        try (RandomAccessFile raf = new RandomAccessFile(region, "r")) {
            if (raf.length() < 8192) return false;
            opened = true;
            for (int index = 0; index < 1024 && state.chunks < MAX_SCANNED_CHUNKS; index++) {
                raf.seek(index * 4L);
                int location = raf.readInt();
                int sectorOffset = (location >>> 8) & 0xFFFFFF;
                int sectorCount = location & 0xFF;
                if (sectorOffset == 0 || sectorCount == 0) continue;
                long offset = sectorOffset * 4096L;
                if (offset < 8192 || offset + 5 > raf.length()) continue;
                raf.seek(offset);
                int length = raf.readInt();
                int compression = raf.readUnsignedByte();
                if (length < 1 || length > MAX_CHUNK_BYTES || length + 4L > sectorCount * 4096L
                        || offset + 4L + length > raf.length()) continue;
                byte[] compressed = new byte[length - 1];
                raf.readFully(compressed);
                byte[] nbtBytes = decompressChunk(compression, compressed);
                if (nbtBytes == null || nbtBytes.length == 0 || nbtBytes.length > MAX_NBT_BYTES) continue;
                Map<String, Object> root = readRootNbt(nbtBytes);
                if (root.isEmpty()) continue;
                state.chunks++;
                Map<String, Object> level = map(first(root.get("Level"), root));
                int chunkX = integer(level.get("xPos"), 0);
                int chunkZ = integer(level.get("zPos"), 0);
                if (!entityOnly) {
                    collectStructures(level, chunkX, chunkZ, spawnY, structures, seenStructures, dimension);
                    collectBiomes(level, chunkX, chunkZ, biomes, seenBiomes, dimension);
                    collectHostiles(level, chunkX, chunkZ, hostiles, seenHostiles, dimension);
                } else {
                    collectHostiles(level, chunkX, chunkZ, hostiles, seenHostiles, dimension);
                }
                if (structures.length() >= MAX_STRUCTURES && biomes.length() >= MAX_BIOMES && hostiles.length() >= MAX_HOSTILES) {
                    state.truncated = true;
                    return opened;
                }
            }
        } catch (Exception ignored) {
            return opened;
        }
        return opened;
    }

    private static long regionDistance(File file, int spawnX, int spawnZ) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.mca").matcher(file.getName());
        if (!matcher.matches()) return Long.MAX_VALUE;
        try {
            long centerX = Long.parseLong(matcher.group(1)) * 512L + 256L;
            long centerZ = Long.parseLong(matcher.group(2)) * 512L + 256L;
            long dx = centerX - spawnX;
            long dz = centerZ - spawnZ;
            return dx * dx + dz * dz;
        } catch (NumberFormatException ignored) {
            return Long.MAX_VALUE;
        }
    }

    private static byte[] decompressChunk(int compression, byte[] bytes) throws IOException {
        InputStream input;
        if (compression == 1) input = new GZIPInputStream(new ByteArrayInputStream(bytes));
        else if (compression == 2) input = new InflaterInputStream(new ByteArrayInputStream(bytes));
        else if (compression == 3) input = new ByteArrayInputStream(bytes);
        else return null;
        try (InputStream source = input; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = source.read(buffer)) != -1) {
                if (output.size() + read > MAX_NBT_BYTES) return null;
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        }
    }

    private static void collectStructures(Map<String, Object> level, int chunkX, int chunkZ, int spawnY,
            JSONArray output, Set<String> seen, String dimension) {
        Map<String, Object> data = map(level.get("structures"));
        if (data.isEmpty()) data = map(level.get("Structures"));
        Map<String, Object> starts = map(first(data.get("starts"), data.get("Starts")));
        for (Map.Entry<String, Object> entry : starts.entrySet()) {
            if (output.length() >= MAX_STRUCTURES) return;
            Map<String, Object> start = map(entry.getValue());
            Object valid = start.get("Valid");
            if (start.isEmpty() || (valid instanceof Number && ((Number) valid).intValue() == 0)) continue;
            String id = string(start.get("id"), entry.getKey());
            if (id.isEmpty() || id.equalsIgnoreCase("INVALID")) continue;
            int[] box = intArray(start.get("BB"));
            int x = box.length >= 6 ? (box[0] + box[3]) / 2 : integer(start.get("ChunkX"), chunkX) * 16 + 8;
            int y = box.length >= 6 ? (box[1] + box[4]) / 2 : spawnY;
            int z = box.length >= 6 ? (box[2] + box[5]) / 2 : integer(start.get("ChunkZ"), chunkZ) * 16 + 8;
            String unique = dimension + "|" + id + "@" + x + "," + y + "," + z;
            if (!seen.add(unique)) continue;
            JSONObject item = new JSONObject();
            try {
                item.put("id", id);
                item.put("name", prettyName(id));
                item.put("kind", "structure");
                item.put("x", x); item.put("y", y); item.put("z", z);
                item.put("source", "chunk structures.starts");
                item.put("dimension", dimension);
                output.put(item);
            } catch (JSONException ignored) { }
        }
    }

    private static void collectBiomes(Map<String, Object> level, int chunkX, int chunkZ,
            JSONArray output, Set<String> seen, String dimension) {
        Object sectionValue = first(level.get("sections"), level.get("Sections"));
        if (sectionValue instanceof List) {
            for (Object sectionValueItem : (List<?>) sectionValue) {
                Map<String, Object> section = map(sectionValueItem);
                Map<String, Object> biomeData = map(section.get("biomes"));
                Object paletteValue = first(biomeData.get("palette"), biomeData.get("Palette"));
                if (!(paletteValue instanceof List)) continue;
                int sectionY = integer(section.get("Y"), 0);
                for (Object paletteItem : (List<?>) paletteValue) {
                    String biome = paletteItem instanceof String ? (String) paletteItem
                            : string(map(paletteItem).get("Name"), "");
                    if (biome.isEmpty()) continue;
                    addBiome(output, seen, biome, chunkX * 16 + 8, sectionY * 16 + 8, chunkZ * 16 + 8, dimension);
                }
            }
        }
        Object legacy = level.get("Biomes");
        Set<Integer> legacyIds = new HashSet<>();
        if (legacy instanceof byte[]) {
            for (byte value : (byte[]) legacy) legacyIds.add(value & 0xFF);
        } else if (legacy instanceof int[]) {
            for (int value : (int[]) legacy) legacyIds.add(value);
        } else if (legacy instanceof List) {
            for (Object value : (List<?>) legacy) {
                if (value instanceof Number) legacyIds.add(((Number) value).intValue());
            }
        }
        for (Integer id : legacyIds) {
            addBiome(output, seen, legacyBiome(id), chunkX * 16 + 8, 64, chunkZ * 16 + 8, dimension);
        }
    }

    private static void addBiome(JSONArray output, Set<String> seen, String biome, int x, int y, int z, String dimension) {
        if (output.length() >= MAX_BIOMES) return;
        String unique = dimension + "|" + biome + "@" + (x >> 4) + "," + (y >> 4) + "," + (z >> 4);
        if (!seen.add(unique)) return;
        JSONObject item = new JSONObject();
        try {
            item.put("id", biome);
            item.put("name", prettyName(biome));
            item.put("kind", "biome");
            item.put("x", x); item.put("y", y); item.put("z", z);
            item.put("approximate", true);
            item.put("dimension", dimension);
            output.put(item);
        } catch (JSONException ignored) { }
    }

    private static void collectHostiles(Map<String, Object> level, int chunkX, int chunkZ,
            JSONArray output, Set<String> seen, String dimension) {
        Object value = first(level.get("Entities"), level.get("entities"));
        if (!(value instanceof List)) return;
        for (Object entityValue : (List<?>) value) {
            if (output.length() >= MAX_HOSTILES) return;
            Map<String, Object> entity = map(entityValue);
            String id = string(entity.get("id"), "").toLowerCase(Locale.ROOT);
            if (!isHostile(id)) continue;
            Object posValue = entity.get("Pos");
            if (!(posValue instanceof List) || ((List<?>) posValue).size() < 3) continue;
            List<?> pos = (List<?>) posValue;
            double x = decimal(pos.get(0), Double.NaN);
            double y = decimal(pos.get(1), Double.NaN);
            double z = decimal(pos.get(2), Double.NaN);
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) continue;
            String unique = dimension + "|" + id + "@" + Math.floor(x) + "," + Math.floor(y) + "," + Math.floor(z);
            if (!seen.add(unique)) continue;
            JSONObject item = new JSONObject();
            try {
                item.put("id", id);
                item.put("name", prettyName(id));
                item.put("kind", "hostile");
                item.put("x", roundCoordinate(x));
                item.put("y", roundCoordinate(y));
                item.put("z", roundCoordinate(z));
                item.put("dimension", dimension);
                output.put(item);
            } catch (JSONException ignored) { }
        }
    }

    private static boolean isHostile(String id) {
        String value = id.startsWith("minecraft:") ? id.substring(10) : id;
        String[] names = {"zombie", "husk", "drowned", "skeleton", "stray", "bogged", "wither_skeleton",
                "creeper", "spider", "cave_spider", "enderman", "witch", "pillager", "vindicator",
                "evoker", "ravager", "guardian", "elder_guardian", "phantom", "slime", "magma_cube",
                "blaze", "ghast", "hoglin", "zoglin", "piglin_brute", "warden", "wither", "ender_dragon",
                "breeze", "creaking", "vex", "shulker", "giant", "illusioner", "banshee", "silverfish", "endermite"};
        for (String name : names) if (value.equals(name)) return true;
        return false;
    }

    private static String legacyBiome(int id) {
        String[] known = {"ocean", "plains", "desert", "mountains", "forest", "taiga", "swamp", "river",
                "nether_wastes", "the_end", "frozen_ocean", "frozen_river", "snowy_tundra", "snowy_mountains",
                "mushroom_fields", "mushroom_field_shore", "beach", "desert_hills", "wooded_hills", "taiga_hills",
                "mountain_edge", "jungle", "jungle_hills", "jungle_edge", "deep_ocean", "stone_shore", "snowy_beach",
                "birch_forest", "birch_forest_hills", "dark_forest", "snowy_taiga", "snowy_taiga_hills", "giant_tree_taiga",
                "giant_tree_taiga_hills", "wooded_mountains", "savanna", "savanna_plateau", "badlands", "wooded_badlands_plateau",
                "badlands_plateau"};
        return "legacy-biome-" + id + (id < known.length ? " (" + known[id] + ")" : "");
    }

    private static long readWorldSeed(Map<String, Object> data) {
        Map<String, Object> settings = map(data.get("WorldGenSettings"));
        return number(settings.get("seed"), 0L);
    }

    private static Map<String, Object> readCompressedNbt(File file) throws IOException {
        try (InputStream input = new GZIPInputStream(new FileInputStream(file)); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) {
                if (output.size() + read > MAX_NBT_BYTES) throw new IOException("level.dat terlalu besar");
                output.write(buffer, 0, read);
            }
            return readRootNbt(output.toByteArray());
        }
    }

    private static Map<String, Object> readRootNbt(byte[] bytes) throws IOException {
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes))) {
            int type = input.readUnsignedByte();
            if (type != 10) throw new IOException("NBT root bukan compound");
            input.readUTF();
            Object value = readPayload(input, type, 0, new int[]{0});
            return map(value);
        }
    }

    private static Object readPayload(DataInputStream in, int type, int depth, int[] count) throws IOException {
        if (depth > 64 || ++count[0] > 750_000) throw new IOException("Batas kompleksitas NBT terlampaui");
        switch (type) {
            case 1: return in.readByte();
            case 2: return in.readShort();
            case 3: return in.readInt();
            case 4: return in.readLong();
            case 5: return in.readFloat();
            case 6: return in.readDouble();
            case 7: {
                int length = safeLength(in.readInt(), 4_000_000);
                byte[] value = new byte[length]; in.readFully(value); return value;
            }
            case 8: return in.readUTF();
            case 9: {
                int childType = in.readUnsignedByte();
                int length = safeLength(in.readInt(), 500_000);
                List<Object> values = new ArrayList<>(Math.min(length, 100_000));
                for (int i = 0; i < length; i++) values.add(readPayload(in, childType, depth + 1, count));
                return values;
            }
            case 10: {
                Map<String, Object> values = new LinkedHashMap<>();
                while (true) {
                    int childType = in.readUnsignedByte();
                    if (childType == 0) break;
                    String name = in.readUTF();
                    values.put(name, readPayload(in, childType, depth + 1, count));
                }
                return values;
            }
            case 11: {
                int length = safeLength(in.readInt(), 1_000_000);
                int[] value = new int[length]; for (int i = 0; i < length; i++) value[i] = in.readInt(); return value;
            }
            case 12: {
                int length = safeLength(in.readInt(), 1_000_000);
                long[] value = new long[length]; for (int i = 0; i < length; i++) value[i] = in.readLong(); return value;
            }
            default: throw new IOException("Jenis tag NBT tidak didukung: " + type);
        }
    }

    private static int safeLength(int length, int maximum) throws IOException {
        if (length < 0 || length > maximum) throw new IOException("Panjang tag NBT tidak valid");
        return length;
    }

    @SuppressWarnings("unchecked") private static Map<String, Object> map(Object value) {
        return value instanceof Map ? (Map<String, Object>) value : Collections.emptyMap();
    }
    private static Object first(Object first, Object second) { return first != null ? first : second; }
    private static String string(Object value, String fallback) { return value == null ? fallback : String.valueOf(value); }
    private static int integer(Object value, int fallback) { return value instanceof Number ? ((Number) value).intValue() : fallback; }
    private static long number(Object value, long fallback) { return value instanceof Number ? ((Number) value).longValue() : fallback; }
    private static double decimal(Object value, double fallback) { return value instanceof Number ? ((Number) value).doubleValue() : fallback; }
    private static int[] intArray(Object value) { return value instanceof int[] ? (int[]) value : new int[0]; }
    private static int roundCoordinate(double value) { return (int) Math.floor(value); }
    private static String cleanDimension(String value) {
        String dimension = value == null ? "minecraft:overworld" : value.trim();
        return dimension.matches("[A-Za-z0-9_.:-]{1,64}") ? dimension : "minecraft:overworld";
    }
    private static String prettyName(String id) {
        String value = id.replace("minecraft:", "").replace('_', ' ').replace(':', ' ');
        StringBuilder output = new StringBuilder();
        for (String part : value.split("\\s+")) {
            if (part.isEmpty()) continue;
            if (output.length() > 0) output.append(' ');
            output.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return output.toString();
    }
    private static long directoryBytesBounded(File directory, int maxEntries) {
        long total = 0;
        int count = 0;
        List<File> pending = new ArrayList<>(); pending.add(directory);
        while (!pending.isEmpty() && count < maxEntries) {
            File current = pending.remove(pending.size() - 1);
            File[] files = current.listFiles(); if (files == null) continue;
            for (File file : files) {
                if (++count > maxEntries) break;
                if (file.isDirectory()) pending.add(file); else total += Math.max(0, file.length());
            }
        }
        return total;
    }
    private static String safeMessage(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.trim().isEmpty() ? exception.getClass().getSimpleName() : message;
    }
    private static JSONObject error(String message) {
        JSONObject result = new JSONObject();
        try { result.put("ok", false); result.put("message", message); } catch (JSONException ignored) { }
        return result;
    }

    private static final class ScanState {
        int regions;
        int chunks;
        boolean truncated;
    }
}
