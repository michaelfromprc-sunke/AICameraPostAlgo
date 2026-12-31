package com.example.aicamerapostalgo;

import android.util.SparseBooleanArray;
import android.widget.TextView;

import com.google.android.gms.tasks.Task;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.common.PointF3D;
import com.google.mlkit.vision.common.Triangle;
import com.google.mlkit.vision.facemesh.FaceMesh;
import com.google.mlkit.vision.facemesh.FaceMeshDetection;
import com.google.mlkit.vision.facemesh.FaceMeshDetector;
import com.google.mlkit.vision.facemesh.FaceMeshDetectorOptions;
import com.google.mlkit.vision.facemesh.FaceMeshPoint;

import java.util.ArrayList;
import java.util.List;

final class PreviewFaceMeshDetector extends PreviewDetector<FaceMesh> {
    private static final int MAX_FRAME_LONG_EDGE = 800;
    // ML Kit Face Mesh uses vertex indices 0–467. Pack two indices into an edge key.
    private static final int EDGE_INDEX_STRIDE = 512;

    private final FaceMeshOverlayView overlay;
    private FaceMeshDetector detector;

    PreviewFaceMeshDetector(TextView resultView, FaceMeshOverlayView overlay) {
        // Submit the next preview update as soon as the in-flight task completes.
        super(resultView, overlay::clear, "Face mesh", R.string.face_mesh_waiting,
                R.string.face_mesh_failed, MAX_FRAME_LONG_EDGE, 0L);
        this.overlay = overlay;
    }

    @Override
    Task<List<FaceMesh>> detect(InputImage image, int requestGeneration) {
        if (detector == null) {
            detector = FaceMeshDetection.getClient(new FaceMeshDetectorOptions.Builder()
                    .setUseCase(FaceMeshDetectorOptions.FACE_MESH)
                    .build());
        }
        return detector.process(image);
    }

    @Override
    void showResults(List<FaceMesh> meshes, FrameGeometry geometry, long elapsedMs) {
        // Keep one snapshot of the SDK topology: each triangle can contribute three lines.
        List<List<Triangle<FaceMeshPoint>>> trianglesByFace = new ArrayList<>(meshes.size());
        int capacity = 0;
        for (FaceMesh mesh : meshes) {
            List<Triangle<FaceMeshPoint>> triangles = mesh.getAllTriangles();
            trianglesByFace.add(triangles);
            capacity += triangles.size() * 3 * 4;
        }
        float[] segments = new float[capacity];
        int count = 0;
        int faceCount = 0;
        int selfieHint = R.string.selfie_guide_enter;
        StringBuilder details = new StringBuilder();
        SparseBooleanArray usedEdges = new SparseBooleanArray();
        for (int i = 0; i < meshes.size(); i++) {
            List<Triangle<FaceMeshPoint>> triangles = trianglesByFace.get(i);
            if (triangles.isEmpty()) {
                continue;
            }
            faceCount++;
            FaceMesh mesh = meshes.get(i);
            List<FaceMeshPoint> vertices = mesh.getAllPoints();
            if (geometry.isFrontFacing()) {
                selfieHint = faceCount == 1
                        ? SelfieFraming.hintForFace(geometry.previewBox(mesh.getBoundingBox()), vertices)
                        : R.string.selfie_guide_one_person;
            }
            details.append('\n').append(text(R.string.face_mesh_vertices, faceCount, vertices.size()));
            usedEdges.clear();
            for (Triangle<FaceMeshPoint> triangle : triangles) {
                List<FaceMeshPoint> points = triangle.getAllPoints();
                count = addEdge(points.get(0), points.get(1), usedEdges, segments, count, geometry);
                count = addEdge(points.get(1), points.get(2), usedEdges, segments, count, geometry);
                count = addEdge(points.get(2), points.get(0), usedEdges, segments, count, geometry);
            }
        }
        overlay.setSegments(segments, count);
        String header = faceCount == 0 ? text(R.string.face_mesh_empty)
                : text(R.string.face_mesh_count, faceCount);
        StringBuilder result = new StringBuilder(header).append(details)
                .append('\n').append(text(R.string.face_mesh_time, elapsedMs));
        if (geometry.isFrontFacing()) {
            result.append('\n').append(text(selfieHint));
        }
        setResultText(result.toString());
    }

    private static int addEdge(FaceMeshPoint first, FaceMeshPoint second, SparseBooleanArray usedEdges,
            float[] segments, int offset, FrameGeometry geometry) {
        int firstIndex = first.getIndex();
        int secondIndex = second.getIndex();
        int key = Math.min(firstIndex, secondIndex) * EDGE_INDEX_STRIDE + Math.max(firstIndex, secondIndex);
        if (usedEdges.get(key)) {
            return offset;
        }
        // Shared triangle edges should be drawn once so translucent lines keep a consistent opacity.
        usedEdges.put(key, true);
        PointF3D a = first.getPosition();
        PointF3D b = second.getPosition();
        segments[offset++] = geometry.previewX(a.getX());
        segments[offset++] = geometry.previewY(a.getY());
        segments[offset++] = geometry.previewX(b.getX());
        segments[offset++] = geometry.previewY(b.getY());
        return offset;
    }

    @Override
    void closeDetector() {
        if (detector != null) {
            detector.close();
            detector = null;
        }
    }
}
