package com.example.aicamerapostalgo;

import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.RectF;
import android.widget.TextView;

import com.google.android.gms.tasks.Task;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetector;
import com.google.mlkit.vision.face.FaceDetectorOptions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class PreviewFaceDetector extends PreviewDetector<Face> {
    private static final long DETECTION_INTERVAL_MS = 250;
    private static final int MAX_FRAME_LONG_EDGE = 800;
    private static final int MAX_DETAILED_FACES = 2;

    private final DetectionOverlayView overlay;
    private FaceDetector detector;

    PreviewFaceDetector(TextView resultView, DetectionOverlayView overlay) {
        super(resultView, overlay::clear, "Face detection", R.string.face_detection_waiting,
                R.string.face_detection_failed, MAX_FRAME_LONG_EDGE, DETECTION_INTERVAL_MS);
        this.overlay = overlay;
        overlay.setOutlineColor(Color.rgb(255, 205, 66));
    }

    @Override
    Task<List<Face>> detect(InputImage image, int requestGeneration) {
        if (detector == null) {
            detector = FaceDetection.getClient(new FaceDetectorOptions.Builder()
                    .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                    .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                    .build());
        }
        return detector.process(image);
    }

    @Override
    void showResults(List<Face> faces, FrameGeometry geometry, long elapsedMs) {
        List<RectF> boxes = new ArrayList<>(faces.size());
        for (Face face : faces) {
            boxes.add(geometry.previewBox(face.getBoundingBox()));
        }

        List<Face> ranked = new ArrayList<>(faces);
        Collections.sort(ranked, (first, second) -> Long.compare(boxArea(second), boxArea(first)));
        StringBuilder details = new StringBuilder(text(R.string.face_detection_count, faces.size()));
        for (int i = 0; i < Math.min(ranked.size(), MAX_DETAILED_FACES); i++) {
            Face face = ranked.get(i);
            Rect bounds = face.getBoundingBox();
            details.append('\n').append(text(R.string.face_detection_size, i + 1,
                    bounds.width(), bounds.height()));
            details.append('\n').append(text(R.string.face_detection_smile,
                    probability(face.getSmilingProbability())));
            details.append('\n').append(text(R.string.face_detection_eyes,
                    probability(face.getLeftEyeOpenProbability()),
                    probability(face.getRightEyeOpenProbability())));
        }
        overlay.setBoxes(boxes);
        setResultText(details.toString());
    }

    private static long boxArea(Face face) {
        Rect bounds = face.getBoundingBox();
        return (long) bounds.width() * bounds.height();
    }

    private static String probability(Float value) {
        return value == null ? "—" : Math.round(value * 100) + "%";
    }

    @Override
    void closeDetector() {
        if (detector != null) {
            detector.close();
            detector = null;
        }
    }
}
