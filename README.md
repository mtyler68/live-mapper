# Live Mapper

Java desktop suite with three editors for masking, interactive perspective mapping, and batch media transforms.

## Requirements

- Java 21+ (full JDK with `jpackage` for native builds)
- Maven Wrapper included (`./mvnw`)

## Run from source

```bash
./mvnw -q compile exec:java
```

Or:

```bash
./mvnw -q package
java -jar target/live-mapper-1.2.0-DEV.jar
```

(Dependencies are copied to `target/lib/` on package.)

## Editors

The launcher opens one of three windows:

### 1. Mask Editor
- Open an image
- Create polygons with editable vertices (click to add, drag to edit, close polygon when done)
- Each polygon is **Keep Inside** (union kept interiors first) or **Remove Inside** (punch holes afterward)
- Save / load `.mask` files; **Generate Mask Image…** exports a black/white mask (white=keep)
- **Apply Mask & Save Image** writes a transparent-background image (PNG/GIF/BMP)

### 2. Perspective Editor
- Same interactive perspective tools as before: corner handles, zoom/pan view, matrix copy/save/load, fullscreen preview on a chosen display

### 3. Media Transform Editor
- Open an image or video (`mp4` / `m4v` / `mov`) and a perspective CSV
- Applies the transform using the same engine as [image-transformer](../image-transformer)
- Writes output next to the source as `name_transformed.ext`
- Matrix CSV is row-major: `M00,M01,M02,M10,M11,M12,M20,M21,M22` (or 6 affine values)

## Native executables

```bash
./scripts/package-macos.sh          # macOS .app + .dmg
scripts\package-windows.cmd         # Windows (on a Windows host)
```

See earlier packaging notes in this repo for Gatekeeper / WiX details.
