package com.example.aicamerapostalgo;

import android.graphics.RectF;

import com.google.mlkit.vision.common.PointF3D;
import com.google.mlkit.vision.facemesh.FaceMeshPoint;

import java.util.List;

/** Heuristics for a single face, using only the existing mesh result. */
final class SelfieFraming {
    private static final float MIN_FACE_HEIGHT = 0.24f;
    private static final float MAX_FACE_HEIGHT = 0.64f;
    private static final float MAX_FACE_WIDTH = 0.72f;
    private static final float CENTER_TOLERANCE_X = 0.17f;
    private static final float CENTER_TOLERANCE_Y = 0.20f;
    private static final float EDGE_MARGIN = 0.035f;

    // Canonical 468-point topology: the nose tip and the two outside eye corners.
    private static final int NOSE_TIP = 1;
    private static final int EYE_CORNER_A = 33;
    private static final int EYE_CORNER_B = 263;
    private static final float MAX_EYE_LINE_SLOPE = 0.27f; // About 15 degrees of roll.
    private static final float MAX_NOSE_OFFSET = 0.20f; // Fraction of the eye-corner span.

    private SelfieFraming() {}

    static int hintForFace(RectF bounds, List<FaceMeshPoint> points) {
        if (bounds.height() > MAX_FACE_HEIGHT || bounds.width() > MAX_FACE_WIDTH) {
            return R.string.selfie_guide_farther;
        }
        if (Math.abs(bounds.centerX() - 0.5f) > CENTER_TOLERANCE_X
                || Math.abs(bounds.centerY() - 0.5f) > CENTER_TOLERANCE_Y
                || bounds.left < EDGE_MARGIN || bounds.top < EDGE_MARGIN
                || bounds.right > 1f - EDGE_MARGIN || bounds.bottom > 1f - EDGE_MARGIN) {
            return R.string.selfie_guide_center;
        }
        if (bounds.height() < MIN_FACE_HEIGHT) {
            return R.string.selfie_guide_closer;
        }
        return facesCamera(points) ? R.string.selfie_guide_ready : R.string.selfie_guide_face_camera;
    }

    private static boolean facesCamera(List<FaceMeshPoint> points) {
        PointF3D nose = null;
        PointF3D eyeA = null;
        PointF3D eyeB = null;
        for (FaceMeshPoint point : points) {
            switch (point.getIndex()) {
                case NOSE_TIP: nose = point.getPosition(); break;
                case EYE_CORNER_A: eyeA = point.getPosition(); break;
                case EYE_CORNER_B: eyeB = point.getPosition(); break;
                default: break;
            }
            if (nose != null && eyeA != null && eyeB != null) {
                break;
            }
        }
        if (nose == null || eyeA == null || eyeB == null) {
            return false;
        }

        // Work in SDK image pixels so the preview aspect ratio cannot skew the angles.
        float dx = eyeB.getX() - eyeA.getX();
        float dy = eyeB.getY() - eyeA.getY();
        if (Math.abs(dx) < 1f || Math.abs(dy) > Math.abs(dx) * MAX_EYE_LINE_SLOPE) {
            return false;
        }
        float noseX = nose.getX() - (eyeA.getX() + eyeB.getX()) / 2f;
        float noseY = nose.getY() - (eyeA.getY() + eyeB.getY()) / 2f;
        // Project the nose offset onto the eye line; a large asymmetry suggests a side turn.
        return Math.abs(noseX * dx + noseY * dy) <= MAX_NOSE_OFFSET * (dx * dx + dy * dy);
    }
}
