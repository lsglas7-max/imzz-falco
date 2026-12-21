# AXIS Bedrock Hub — v1.40.0

## Scope and runtime model

AXIS manages Bedrock content and hands validated files to the official Minecraft Bedrock Android package (`com.mojang.minecraftpe`, or Preview). The Bedrock game remains a separate Android process. AXIS does not embed, modify, or claim to own the private game runtime.

## Orientation

`MainActivity` and `AxisGameSurfaceActivity` use `sensorLandscape`, allowing landscape rotation while remaining in landscape orientation. The external Minecraft app owns its own activity orientation after handoff.

## Imports

- `.mcpack`, `.mcaddon`, `.mcworld`, and `.mctemplate` containers are selected via Android Storage Access Framework.
- ZIP containers are streamed through a validator that checks safe entry paths, expansion limits, Bedrock manifest structure, and world `level.dat`/`db` layout. `.mcaddon` nested `.mcpack`/`.mcworld` files are unpacked to a temporary cache file and recursively validated (maximum 256 MiB per nested archive); temporary files are deleted after validation.
- AXIS sends the URI to the installed official game with a read grant. The handoff is recorded as `HANDED_TO_MINECRAFT`; it is **not** reported as a completed import because only Minecraft can confirm the import result.
- A regular `.zip` resource-pack candidate is staged in AXIS cache with a unique `.mcpack` filename and opened by Minecraft. If the copy exceeds 512 MiB, the source cannot be opened, or FileProvider handoff fails, AXIS deletes the partial staged file. Repeated imports do not overwrite one another.

## Quick actions

AXIS can create a behavior pack containing 12 `.mcfunction` entries. The user imports and activates that pack in the desired world, then uses the AXIS buttons to copy `/function axis/<name>` into the clipboard. The user pastes the command in Minecraft chat. The generated behavior pack uses the documented `functions/` directory and omits the leading slash from each `.mcfunction` command.

These functions are player-invoked; the buttons do not inject touches or commands into the separate Minecraft process. `/function` and `/camera` require cheats and Game Director/operator permissions. `/ability mayfly` is an Education feature and is not a universal Survival-flight command in ordinary Bedrock retail worlds. The `minecraft:free` preset is a fixed camera preset, not an analog free-look controller.

## Java shader port workshop

AXIS scans Java shader ZIP files, copies eligible image assets with their source directory structure only after checking PNG/JPEG/TGA signatures and basic dimensions, reports GLSL programs it found, and builds a Bedrock PBR/Vibrant Visuals resource-pack scaffold. Invalid image files that only use an image extension are ignored. The scaffold contains a valid manifest with the `pbr` capability, a sample color texture, a sample MER texture, and a texture-set JSON file. It requires Bedrock 1.21.120+ and hardware/platform support for Vibrant Visuals.

Java GLSL vertex/fragment/compute programs are not transpiled or executed by Bedrock. Java shader effects must be reimplemented against Bedrock's RenderDragon/Vibrant Visuals resource-pack, PBR texture-set, and keyframe JSON interfaces.

## Telemetry

AXIS can report display refresh rate (Hz), but it cannot read the separate Bedrock process' true rendered FPS through the launcher Activity API. The UI therefore displays `NOT EXPOSED` rather than using display Hz as a fake FPS counter.

## Verification boundary

Host tests cover ZIP validation, path traversal rejection, generated manifests, the 12 function files, PBR sample assets, converter output, JS syntax and static Android manifest contracts. They do not prove that Minecraft imports a pack on a physical device, that the PBR pack renders on a supported GPU, or that an imported world launches. Those require Android device testing.

## Official references used for the implementation

- Microsoft Learn, [Introduction to Functions](https://learn.microsoft.com/en-us/minecraft/creator/documents/functionsintroduction?view=minecraft-bedrock-stable): `functions/` directory layout, `.mcfunction` syntax and `/function` invocation.
- Microsoft Learn, [Camera Command](https://learn.microsoft.com/en-us/minecraft/creator/commands/commands/camera?view=minecraft-bedrock-stable): camera command permission and cheats requirement.
- Microsoft Learn, [Free Camera Preset Tutorial](https://learn.microsoft.com/en-us/minecraft/creator/documents/camerasystem/camerapresetfree?view=minecraft-bedrock-stable): the free camera uses a specified position/facing and is not a touch-controlled free-look stick.
- Microsoft Learn, [Vibrant Visuals Resource Packs](https://learn.microsoft.com/en-us/minecraft/creator/documents/vibrantvisuals/vvresourcepacks?view=minecraft-bedrock-stable) and [Texture Sets](https://learn.microsoft.com/en-us/minecraft/creator/reference/content/texturesetsreference/texturesetsintroduction?view=minecraft-bedrock-stable): `pbr` capability, minimum engine version, texture-set schema and MER channel mapping.
- Microsoft Learn, [Converting Texture Packs from Java Edition to Bedrock Edition](https://learn.microsoft.com/en-us/minecraft/creator/documents/convertingtexturepacks): Java/Bedrock differences in folders, filenames, formats, animations, JSON metadata and geometry.
