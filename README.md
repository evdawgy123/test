# ScreenCast: video screens for Paper 26.3

Screens built from maps in invisible glow item frames, with audio through OpenAudioMc.
It's server-side only, so players don't need mods.

## Install
1. Download the jar from this branch's latest **Actions** run (Artifacts → ScreenCast).
2. Put it in `plugins/` and restart. OpenAudioMc is optional, but without it videos are silent.

## Use
- **Make a screen:** stand facing a wall, look at the block where the screen's **top-left** corner goes, then run
  `/screen create tv 4 3`. It grows to the right and downward. Each tile is one block (one map).
- **Play a link:** `/screen play tv https://www.dropbox.com/s/.../movie.mp4?dl=0`
  - Use a direct link to the video file (Dropbox, Google Drive, your own hosting, etc.). The first play
    downloads and converts it, then it's cached so replays start instantly.
  - The audio streams from the same link through OpenAudioMc.
- **Play an uploaded file:** upload `movie.mp4` to `plugins/ScreenCast/videos/` (Shockbyte → Files), then
  `/screen play tv file:movie.mp4 files:movie-audio.mp3`
  - Files don't have a web link for audio, so upload the sound to https://account.openaudiomc.net/my-files
    and pass it as the last argument (or leave it off for silent video).
- `/screen resize tv 6 4`, `/screen stop tv`, `/screen remove tv`, `/screen list`, `/screen files`

## Tips
- Bandwidth is (changed tiles) × fps. A 4x3 screen at 8 fps is comfortable; 10x6 is heavy for home internet.
- Audio fades in within `audio-radius` blocks, and is louder when you're closer.
- `config.yml`: `fps`, `dithering`, `loop`, max size, audio radius.
