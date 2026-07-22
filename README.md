# Live Mapper

Java desktop app for perspective-transforming an image and previewing it fullscreen on an attached display.

## Requirements

- Java 21+ (full JDK with `jpackage` for native builds)
- Maven Wrapper included (`./mvnw`)

## Run from source

```bash
./mvnw -q compile exec:java
```

Or build a runnable jar:

```bash
./mvnw -q package
java -jar target/live-mapper-1.1.0.jar
```

## Native executables

Packages are created with JDK `jpackage` and bundle a Java runtime — no separate JRE install needed on the target machine.

`jpackage` can only build for the OS it runs on. Use the scripts below on each platform, or the GitHub Actions workflow (`.github/workflows/native-packages.yml`) to produce both.

### macOS

```bash
chmod +x scripts/package-macos.sh
./scripts/package-macos.sh
```

Output in `target/dist/`:

- `Live Mapper.app` — double-click or `open "target/dist/Live Mapper.app"`
- `Live Mapper-1.1.0.dmg` — disk image for distribution

### Windows

On a Windows machine with JDK 21+ (and [WiX Toolset](https://wixtoolset.org/) for the installer):

```bat
scripts\package-windows.cmd
```

Output in `target\dist\`:

- `Live Mapper\Live Mapper.exe` — runnable app image
- `Live Mapper-1.1.0.exe` — installer (when WiX is available)

Without WiX, the script falls back to the app-image only:

```bat
mvnw.cmd -q clean verify -Pnative-win-app
```

One-time open (quickest)
Right-click Live Mapper.app → Open
Click Open in the dialog
Or clear the quarantine flag:

xattr -cr "target/dist/Live Mapper.app"
open "target/dist/Live Mapper.app"
Same for the DMG after mounting:

xattr -cr "/Volumes/Live Mapper/Live Mapper.app"

## Usage

1. **Open Image** — load a PNG, JPEG, GIF, or BMP file.
2. Drag the four corner **handles** to warp the image perspective.
3. **Zoom** the transformation view with the scroll wheel, **Zoom +/−**, or **Fit View** (middle-drag or Alt-drag to pan). View zoom does not change the matrix or fullscreen preview.
4. The **3×3 transformation matrix** updates live. **Copy Matrix** uses row-major CSV order: M00, M01, M02, M10, M11, M12, M20, M21, M22.
5. **Copy Matrix** / **Save Matrix…** / **Load Matrix…** — copy, save, or load the nine values as comma-separated text (row-major).
6. Choose a **Display** from the dropdown and click **Fullscreen Preview** to show the warped image on that screen with a black background. The preview updates live as you drag handles. Press **Esc** or click **Close Preview** to exit.
