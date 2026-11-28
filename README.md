# VRPuppet — Paper 26.3 plugin

Non-VR players see Vivecraft VR players as a full skinned player model: the head follows the
headset, the arms reach to the controllers, the legs walk, and held items and a name tag are shown.
It's server-side only. Nobody installs a mod. Players just accept the server resource pack.

## What you need on the server
1. **Paper 26.3**
2. **Vivecraft-Spigot-Extension** (Modrinth/CurseForge). It's what receives the VR tracking data.
3. **VRPuppet.jar** (build it, see below)
4. **The resource pack** `resourcepack/VRPuppet-pack.zip`, sent to players automatically:
   - Upload the zip somewhere that gives a direct download link (e.g. https://mc-packs.net : drag the zip in, it gives you a URL + SHA-1).
   - In `server.properties`:
     ```
     resource-pack=<the direct URL>
     resource-pack-sha1=492a1f54519455312dfdf0d6d02ae2e460810959
     require-resource-pack=false
     ```
     (That SHA-1 matches this exact zip. If you change the zip, use the new hash mc-packs.net shows.)

## Build the plugin (one time)
Easiest: **IntelliJ IDEA Community** (free).
1. File → Open → pick this `vr-puppet` folder → Trust project.
2. Wait for the Gradle sync to finish. It downloads Java 25 and the Paper API by itself.
3. Gradle panel (elephant icon, right side) → VRPuppet → Tasks → build → double-click **build**.
4. The plugin is at `build/libs/VRPuppet-0.1.0.jar`. Upload it to the server's `plugins` folder and restart.

If the build fails, send Claude the red error lines. This was written without access to the Paper 26.3
jar, so a small API fix or two is possible.

## Test without a headset
`/vrpuppet test` spawns a copy of you 3 blocks ahead, facing you, using the same code path as VR players:
- its head copies where you look (look up/down/left/right),
- its right arm points where you look,
- its left arm waves.

Run it again to remove it. `/vrpuppet` (no args) shows who's detected as VR. `/vrpuppet reload` reloads config.

## Tuning (config.yml, then /vrpuppet reload)
- `head-roll-degrees: 180` fixes the upside-down head seen in testing. Set 0 if the head ends up upside down.
- `model-yaw-degrees`: set 180 if the whole body faces backwards.
- `neck-height`, `shoulder-offset`, `hip-offset`: proportions if parts look gapped or overlapping.
- `show-held-items`, `show-name-tag`.

## Known limits
- Non-VR players don't see the real VR player, so the VR player is also removed from their **tab list**
  (that's how Minecraft hides players). The floating name tag replaces the normal one.
- Armor isn't drawn on the model yet. Only the skin and held items are.
- The underside of limbs uses the side skin texture (a 26.3 workaround in the shader).
- VR players see each other through Vivecraft as normal, never the puppet.

Credits: skin rendering uses Stable Player Display by bradleyq (CC0), ported to 26.3.
