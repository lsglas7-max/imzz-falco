package com.imzyyaxis.launcher;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Builds a small Bedrock behavior pack with 12 opt-in, player-invoked quick-action functions. */
public final class BedrockQuickActionsPackGenerator {
    public static final class Action {
        public final String id;
        public final String title;
        public final String description;
        public final String command;
        Action(String id, String title, String description, String command) {
            this.id = id; this.title = title; this.description = description; this.command = command;
        }
    }

    public static final Action[] ACTIONS = {
            new Action("first_person", "First person", "Set camera to first person", "camera @s set minecraft:first_person"),
            new Action("third_person", "Third person", "Set camera behind player", "camera @s set minecraft:third_person"),
            new Action("third_person_front", "Front camera", "Set camera facing the player", "camera @s set minecraft:third_person_front"),
            new Action("free_camera", "Free camera preset", "Fixed camera position; not an analog free-look controller", "camera @s set minecraft:free pos ~ ~2 ~ facing @s"),
            new Action("reset_camera", "Reset camera", "Clear camera preset and return to normal camera", "camera @s clear"),
            new Action("flight_on", "Enable mayfly (Education)", "Requires Minecraft Education or Education features enabled in Bedrock; not available in every retail world", "ability @s mayfly true"),
            new Action("flight_off", "Disable mayfly (Education)", "Requires the Education ability command to be available", "ability @s mayfly false"),
            new Action("coordinates_on", "Show coordinates", "Enable coordinate display", "gamerule showcoordinates true"),
            new Action("night_vision", "Night vision", "Apply night vision for a long duration", "effect @s night_vision 999999 0 true"),
            new Action("set_day", "Set day", "Set world time to day", "time set day"),
            new Action("clear_weather", "Clear weather", "Set clear weather", "weather clear"),
            new Action("set_spawn", "Set spawn", "Set the invoking player's spawn point", "spawnpoint @s")
    };

    private BedrockQuickActionsPackGenerator() { }

    public static File create(File directory) throws IOException {
        if (!directory.exists() && !directory.mkdirs()) throw new IOException("Tidak dapat membuat folder ekspor Bedrock.");
        File output = new File(directory, "AXIS-Bedrock-12-Quick-Actions.mcpack");
        UUID header = UUID.randomUUID();
        UUID module = UUID.randomUUID();
        String manifest = "{\n" +
                "  \"format_version\": 2,\n" +
                "  \"header\": {\"name\": \"AXIS Bedrock Quick Actions\", \"description\": \"Twelve player-invoked camera, flight and world utility functions. Some functions require cheats/Game Director permission.\", \"uuid\": \"" + header + "\", \"version\": [1,0,0], \"min_engine_version\": [1,20,0]},\n" +
                "  \"modules\": [{\"type\": \"data\", \"uuid\": \"" + module + "\", \"version\": [1,0,0]}]\n" +
                "}\n";
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(output)))) {
            put(zip, "manifest.json", manifest);
            put(zip, "README.txt", "AXIS BEDROCK QUICK ACTIONS\n\nImport this pack, then activate it in the target world's Behavior Packs list. Enable cheats and grant the required Game Director/operator permission where applicable. Use /function axis/<action> in the in-game chat. Multiplayer servers may reject actions without permission.\n\nIMPORTANT: /ability mayfly is an Education feature. It works in Minecraft Education or Bedrock with Education features enabled; it is not a universal Survival-flight switch for ordinary Bedrock worlds. The free camera function starts a fixed-position camera preset, not an analog free-look controller. /camera and /function require cheats and Game Director permission.\n");
            for (Action action : ACTIONS) put(zip, "functions/axis/" + action.id + ".mcfunction", "# " + action.title + " - " + action.description + "\n" + action.command + "\n");
        } catch (IOException exception) {
            //noinspection ResultOfMethodCallIgnored
            output.delete();
            throw exception;
        }
        return output;
    }

    private static void put(ZipOutputStream zip, String name, String text) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(text.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
