# BlockPhone (NeoForge 1.21.1)

## Build
1. Install JDK 21.
2. Download https://github.com/NeoForgeMDKs/MDK-1.21.1-ModDevGradle
3. In that folder, delete `src`, then copy in this project's `src`, `build.gradle`,
   `settings.gradle` and `gradle.properties` (replace the existing files).
4. Run `gradlew build` (Windows) or `./gradlew build` (Mac/Linux).
5. Put `build/libs/blockphone-1.0.0.jar` in `mods` on the server AND every client,
   along with Simple Voice Chat.

## Controls
- Right-click the phone, or press P while carrying it
- Y answer, H hang up / cancel camera
- Camera: left click takes the photo, right click switches front/back camera
- Recipe: iron around a glass pane, redstone in the bottom middle

## Blink
Opens on the camera. Flip picks front or back, then add a filter, caption and timer.
Send to several friends and/or My Story (lasts 24 hours). Chat tab has messages, new
snaps and streaks (both of you snap on the same day, counted in UTC days).

## Limits
- Blink and Blockgram are in-game only, not the real Snapchat or Instagram.
- FaceCall video is low resolution, about 2 frames per second.
