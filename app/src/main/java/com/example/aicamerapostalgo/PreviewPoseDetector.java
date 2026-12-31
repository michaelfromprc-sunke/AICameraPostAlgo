package com.example.aicamerapostalgo;

import android.graphics.PointF;
import android.graphics.Rect;
import android.widget.TextView;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetector;
import com.google.mlkit.vision.face.FaceDetectorOptions;
import com.google.mlkit.vision.pose.Pose;
import com.google.mlkit.vision.pose.PoseDetection;
import com.google.mlkit.vision.pose.PoseDetector;
import com.google.mlkit.vision.pose.PoseLandmark;
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

final class PreviewPoseDetector extends PreviewDetector<Pose> {
    private static final int MAX_FRAME_LONG_EDGE = 640;
    private static final int LANDMARK_COUNT = 33;
    private static final float MIN_IN_FRAME_LIKELIHOOD = 0.5f;
    private static final int[] BONES = {
            PoseLandmark.LEFT_SHOULDER, PoseLandmark.RIGHT_SHOULDER,
            PoseLandmark.LEFT_SHOULDER, PoseLandmark.LEFT_HIP,
            PoseLandmark.RIGHT_SHOULDER, PoseLandmark.RIGHT_HIP,
            PoseLandmark.LEFT_HIP, PoseLandmark.RIGHT_HIP,
            PoseLandmark.LEFT_SHOULDER, PoseLandmark.LEFT_ELBOW,
            PoseLandmark.LEFT_ELBOW, PoseLandmark.LEFT_WRIST,
            PoseLandmark.RIGHT_SHOULDER, PoseLandmark.RIGHT_ELBOW,
            PoseLandmark.RIGHT_ELBOW, PoseLandmark.RIGHT_WRIST,
            PoseLandmark.LEFT_WRIST, PoseLandmark.LEFT_THUMB,
            PoseLandmark.LEFT_WRIST, PoseLandmark.LEFT_INDEX,
            PoseLandmark.LEFT_WRIST, PoseLandmark.LEFT_PINKY,
            PoseLandmark.RIGHT_WRIST, PoseLandmark.RIGHT_THUMB,
            PoseLandmark.RIGHT_WRIST, PoseLandmark.RIGHT_INDEX,
            PoseLandmark.RIGHT_WRIST, PoseLandmark.RIGHT_PINKY,
            PoseLandmark.LEFT_HIP, PoseLandmark.LEFT_KNEE,
            PoseLandmark.LEFT_KNEE, PoseLandmark.LEFT_ANKLE,
            PoseLandmark.RIGHT_HIP, PoseLandmark.RIGHT_KNEE,
            PoseLandmark.RIGHT_KNEE, PoseLandmark.RIGHT_ANKLE,
            PoseLandmark.LEFT_ANKLE, PoseLandmark.LEFT_HEEL,
            PoseLandmark.LEFT_HEEL, PoseLandmark.LEFT_FOOT_INDEX,
            PoseLandmark.LEFT_ANKLE, PoseLandmark.LEFT_FOOT_INDEX,
            PoseLandmark.RIGHT_ANKLE, PoseLandmark.RIGHT_HEEL,
            PoseLandmark.RIGHT_HEEL, PoseLandmark.RIGHT_FOOT_INDEX,
            PoseLandmark.RIGHT_ANKLE, PoseLandmark.RIGHT_FOOT_INDEX
    };

    private final PoseOverlayView overlay;
    private final boolean[] visible = new boolean[LANDMARK_COUNT];
    private final float[] landmarks = new float[2 * LANDMARK_COUNT];
    private final float[] points = new float[2 * LANDMARK_COUNT];
    private final float[] lines = new float[2 * BONES.length];
    private PoseDetector detector;
    private FaceDetector faceVerifier;

    PreviewPoseDetector(TextView resultView, PoseOverlayView overlay) {
        super(resultView, overlay::clear, "Pose detection", R.string.pose_detection_waiting,
                R.string.pose_detection_failed, MAX_FRAME_LONG_EDGE, 0L);
        this.overlay = overlay;
    }

    @Override
    Task<List<Pose>> detect(InputImage image, int requestGeneration) {
        if (detector == null) {
            detector = PoseDetection.getClient(new PoseDetectorOptions.Builder()
                    .setDetectorMode(PoseDetectorOptions.STREAM_MODE)
                    .build());
        }
        return detector.process(image).onSuccessTask(pose -> {
            if (!isCurrentPreview(requestGeneration)) {
                return Tasks.forResult(Collections.emptyList());
            }
            PoseLandmark nose = pose.getPoseLandmark(PoseLandmark.NOSE);
            if (nose == null || !(nose.getInFrameLikelihood() >= MIN_IN_FRAME_LIKELIHOOD)) {
                return Tasks.forResult(Collections.emptyList());
            }
            // In-frame likelihood is not person confidence. Verify the nose against a face
            // on this same bitmap, in the same rotated input coordinates.
            if (faceVerifier == null) {
                faceVerifier = FaceDetection.getClient(new FaceDetectorOptions.Builder()
                        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                        .build());
            }
            PointF head = nose.getPosition();
            return faceVerifier.process(image).onSuccessTask(Runnable::run, faces ->
                    Tasks.forResult(matchesFace(head, faces)
                            ? Collections.singletonList(pose) : Collections.emptyList()));
        });
    }

    private static boolean matchesFace(PointF head, List<Face> faces) {
        for (Face face : faces) {
            Rect bounds = face.getBoundingBox();
            if (head.x >= bounds.left && head.x < bounds.right
                    && head.y >= bounds.top && head.y < bounds.bottom) {
                return true;
            }
        }
        return false;
    }

    @Override
    void showResults(List<Pose> poses, FrameGeometry geometry, long elapsedMs) {
        Arrays.fill(visible, false);
        int pointFloats = 0;
        if (!poses.isEmpty()) {
            for (PoseLandmark landmark : poses.get(0).getAllPoseLandmarks()) {
                int type = landmark.getLandmarkType();
                if (type < 0 || type >= LANDMARK_COUNT || visible[type]
                        || !(landmark.getInFrameLikelihood() >= MIN_IN_FRAME_LIKELIHOOD)) {
                    continue;
                }
                PointF position = landmark.getPosition();
                float x = geometry.previewX(position.x);
                float y = geometry.previewY(position.y);
                if (!(x >= 0f && x < 1f && y >= 0f && y < 1f)) {
                    continue;
                }
                visible[type] = true;
                landmarks[2 * type] = x;
                landmarks[2 * type + 1] = y;
                points[pointFloats++] = x;
                points[pointFloats++] = y;
            }
        }
        if (pointFloats == 0) {
            overlay.clear();
            setResultText(text(R.string.pose_detection_empty, elapsedMs));
            return;
        }
        int lineFloats = collectBodyLines();
        overlay.setSkeleton(points, pointFloats, lines, lineFloats);
        setResultText(text(R.string.pose_detection_result, pointFloats / 2, LANDMARK_COUNT,
                elapsedMs));
    }

    private int collectBodyLines() {
        int lineFloats = 0;
        for (int i = 0; i < BONES.length; i += 2) {
            int start = BONES[i];
            int end = BONES[i + 1];
            if (visible[start] && visible[end]) {
                lines[lineFloats++] = landmarks[2 * start];
                lines[lineFloats++] = landmarks[2 * start + 1];
                lines[lineFloats++] = landmarks[2 * end];
                lines[lineFloats++] = landmarks[2 * end + 1];
            }
        }
        return lineFloats;
    }

    @Override
    void onPreviewReset() {
        closeDetector();
    }

    @Override
    void closeDetector() {
        if (detector != null) {
            detector.close();
            detector = null;
        }
        if (faceVerifier != null) {
            faceVerifier.close();
            faceVerifier = null;
        }
    }
}
