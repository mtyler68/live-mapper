package com.livemapper.transformer;

import static org.bytedeco.ffmpeg.global.avcodec.AV_CODEC_ID_AAC;
import static org.bytedeco.ffmpeg.global.avcodec.AV_CODEC_ID_H264;
import static org.bytedeco.ffmpeg.global.avutil.AV_LOG_ERROR;
import static org.bytedeco.ffmpeg.global.avutil.AV_PIX_FMT_YUV420P;
import static org.bytedeco.ffmpeg.global.avutil.av_log_set_level;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.FFmpegFrameRecorder;
import org.bytedeco.javacv.Frame;
import org.bytedeco.javacv.Java2DFrameConverter;

/**
 * Applies a 3×3 perspective transformation to every video frame of an MP4 (or similar)
 * container and writes {@code <stem>_transformed.<ext>}, preserving audio when present.
 */
public final class VideoTransformer {

    private VideoTransformer() {
    }

    public static Path transform(
            Path inputPath, double[] matrix, int tileSize, long maxOutputPixels) throws IOException {
        return transform(inputPath, matrix, tileSize, maxOutputPixels, null);
    }

    public static Path transform(
            Path inputPath,
            double[] matrix,
            int tileSize,
            long maxOutputPixels,
            Path outputPath) throws IOException {
        PerspectiveTransform transform = PerspectiveTransform.fromMatrix(matrix);
        if (maxOutputPixels < 1) {
            throw new IllegalArgumentException("maxOutputPixels must be >= 1");
        }

        long startedNanos = System.nanoTime();
        int effectiveTileSize = Math.max(64, tileSize);
        Path absoluteInput = inputPath.toAbsolutePath().normalize();
        if (!Files.isRegularFile(absoluteInput)) {
            throw new IOException("Input video not found: " + absoluteInput);
        }

        Path resolvedOutput = outputPath != null
                ? outputPath.toAbsolutePath().normalize()
                : MediaFiles.outputPathFor(absoluteInput);

        av_log_set_level(AV_LOG_ERROR);

        ConsoleLog.info("Opening video: %s", absoluteInput);
        FFmpegFrameGrabber grabber = new FFmpegFrameGrabber(absoluteInput.toFile());
        Java2DFrameConverter converter = new Java2DFrameConverter();
        try {
            grabber.start();

            int sourceWidth = grabber.getImageWidth();
            int sourceHeight = grabber.getImageHeight();
            if (sourceWidth <= 0 || sourceHeight <= 0) {
                throw new IOException("Video has no video stream: " + absoluteInput);
            }

            ImageTransformer.OutputSize outputSize =
                    ImageTransformer.outputSize(sourceWidth, sourceHeight, transform, maxOutputPixels);
            int recordWidth = outputSize.width();
            int recordHeight = outputSize.height();

            double frameRate = grabber.getFrameRate() > 0 ? grabber.getFrameRate() : 30.0;
            int audioChannels = Math.max(0, grabber.getAudioChannels());
            int lengthInFrames = Math.max(0, grabber.getLengthInVideoFrames());

            ConsoleLog.info(
                    "Loaded %dx%d video @ %.3f fps (%s video frame%s%s)",
                    sourceWidth,
                    sourceHeight,
                    frameRate,
                    lengthInFrames > 0 ? Integer.toString(lengthInFrames) : "unknown",
                    lengthInFrames == 1 ? "" : "s",
                    audioChannels > 0 ? ", with audio" : "");
            ConsoleLog.info("Applying perspective matrix [%s]", transform.formatCoefficients());
            ConsoleLog.info("Output frame size %dx%d (same as input)", recordWidth, recordHeight);
            ConsoleLog.info("Writing MP4 video: %s", resolvedOutput);

            FFmpegFrameRecorder recorder =
                    createRecorder(resolvedOutput, grabber, recordWidth, recordHeight, frameRate, audioChannels);
            try {
                recorder.start();

                int videoFrames = 0;
                int progressStep = lengthInFrames > 0 ? Math.max(1, lengthInFrames / 10) : 30;
                Frame frame;
                while ((frame = grabber.grab()) != null) {
                    if (frame.image != null) {
                        BufferedImage source = converter.convert(frame);
                        if (source == null) {
                            continue;
                        }
                        BufferedImage transformed = ImageTransformer.apply(
                                source, transform, effectiveTileSize, maxOutputPixels, false);
                        Frame outFrame = converter.convert(transformed);
                        if (outFrame != null) {
                            try {
                                outFrame.timestamp = frame.timestamp;
                                recorder.record(outFrame);
                            } finally {
                                outFrame.close();
                            }
                        }
                        videoFrames++;
                        if (videoFrames == 1
                                || videoFrames % progressStep == 0
                                || (lengthInFrames > 0 && videoFrames == lengthInFrames)) {
                            if (lengthInFrames > 0) {
                                ConsoleLog.info(
                                        "Progress: %d/%d frames (%d%%)",
                                        videoFrames,
                                        lengthInFrames,
                                        Math.min(100, videoFrames * 100 / lengthInFrames));
                            } else {
                                ConsoleLog.info("Progress: %d frames", videoFrames);
                            }
                        }
                    } else if (frame.samples != null && audioChannels > 0) {
                        recorder.record(frame);
                    }
                }

                if (videoFrames == 0) {
                    throw new IOException("No video frames decoded from: " + absoluteInput);
                }
                ConsoleLog.info("Encoded %d video frame%s", videoFrames, videoFrames == 1 ? "" : "s");
            } finally {
                recorder.stop();
                recorder.release();
            }
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("Failed to transform video: " + e.getMessage(), e);
        } finally {
            try {
                grabber.stop();
            } catch (Exception ignored) {
                // best-effort cleanup
            }
            try {
                grabber.release();
            } catch (Exception ignored) {
                // best-effort cleanup
            }
            converter.close();
        }

        double seconds = (System.nanoTime() - startedNanos) / 1_000_000_000.0;
        ConsoleLog.info("Done in %.2fs -> %s", seconds, resolvedOutput);
        return resolvedOutput;
    }

    private static FFmpegFrameRecorder createRecorder(
            Path outputPath,
            FFmpegFrameGrabber grabber,
            int width,
            int height,
            double frameRate,
            int audioChannels) {
        FFmpegFrameRecorder recorder = new FFmpegFrameRecorder(outputPath.toFile(), width, height, audioChannels);
        recorder.setFormat("mp4");
        recorder.setFrameRate(frameRate);
        recorder.setPixelFormat(AV_PIX_FMT_YUV420P);
        recorder.setVideoCodec(AV_CODEC_ID_H264);
        recorder.setVideoOption("preset", "veryfast");
        recorder.setVideoOption("crf", "23");
        recorder.setVideoBitrate(Math.max(1_000_000, grabber.getVideoBitrate()));

        if (audioChannels > 0) {
            int sampleRate = grabber.getSampleRate() > 0 ? grabber.getSampleRate() : 44_100;
            recorder.setSampleRate(sampleRate);
            recorder.setAudioChannels(audioChannels);
            recorder.setAudioCodec(AV_CODEC_ID_AAC);
            int audioBitrate = grabber.getAudioBitrate();
            recorder.setAudioBitrate(audioBitrate > 0 ? audioBitrate : 128_000);
        }
        return recorder;
    }
}
