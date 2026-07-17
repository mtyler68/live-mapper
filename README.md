# Live Mapper

Java desktop app for perspective-transforming an image and previewing it fullscreen on an attached display.

## Requirements

- Java 21+
- Maven 3.8+

## Run

```bash
./mvnw -q compile exec:java
```

Or build a runnable jar:

```bash
./mvnw -q package
java -jar target/live-mapper-1.0.0-SNAPSHOT.jar
```

## Usage

1. **Open Image** — load a PNG, JPEG, GIF, or BMP file.
2. Drag the four corner **handles** to warp the image perspective.
3. The **3×3 transformation matrix** updates live (column-major order: M00, M10, M20, M01, M11, M21, M02, M12, M22).
4. **Copy Matrix** — copies those nine values as comma-separated text to the clipboard.
5. Choose a **Display** from the dropdown and click **Fullscreen Preview** to show the warped image on that screen with a black background. The preview updates live as you drag handles. Press **Esc** or click **Close Preview** to exit.
