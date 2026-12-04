![UI Preview](images/ruhama-r1.0.jpg)

# Ruhama Fabric 1.21.11

Client-only port of Ruhama for **Minecraft Java Edition 1.21.11**. Fabric port by **keplerqq**.

Install Fabric Loader and Fabric API for 1.21.11, then put the Ruhama JAR in your `mods` folder. Press **Right Shift** to open ClickGUI from the title screen or in-game. Left-click toggles a module, right-click opens its settings, middle-click sets its keybind, and dragging a panel header moves it.

- `/peek` previews a held book, map, or shulker box when Peek is enabled.
- `/invsorter` saves the current hotbar layout for InvSorter.
- `/stashfinder <x> <z>` sets a reference point for the local exploration log.

Settings are stored in `config/ruhama/`. Compatible settings, binds, layouts, and hotbar data from `bleach/ruhama/` are imported on first launch without enabling old modules. Legacy packet exploits and the in-game account switcher aren't included.

Build with Java 21: `.\gradlew.bat build` on Windows or `./gradlew build` on macOS/Linux. The remapped JAR is in `build/libs/`.
