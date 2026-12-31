package com.example.aicamerapostalgo;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureFailure;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.media.ThumbnailUtils;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;
import android.util.Size;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ToggleButton;

import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class MainActivity extends Activity {
    private static final String TAG = "MainActivity";
    private static final String STATE_LATEST_PHOTO_URI = "latest_photo_uri";
    private static final int SEGMENTATION_FRAME_LONG_EDGE = 320;
    private static final int EFFECT_SIZE_DIVISOR = 4;
    private static final int PHOTO_THUMBNAIL_SIZE = 160;

    private FrameLayout previewContainer;
    private TextureView preview;
    private View previewEffectsScroll;
    private LinearLayout previewEffects;
    private ImageView maskView;
    private ImageButton latestPhoto;
    private Uri latestPhotoUri;
    private TextView performance;
    private ImageButton captureButton;
    private ImageButton switchButton;

    private boolean previewReady;
    // 实时分割只在主线程启停；版本号用于丢弃关闭、切摄或暂停前提交的结果。
    private boolean liveSegmentationEnabled;
    private int liveSegmentationGeneration;
    private boolean liveInferenceRunning;
    private boolean awaitingLiveMask;
    private long liveFramesSubmitted;
    private String photoStatus;

    private CameraDevice camera;
    private CameraCaptureSession session;
    private ImageReader imageReader;
    private HandlerThread cameraThread;
    private Handler cameraHandler;

    private String cameraId;
    private int lensFacing = CameraCharacteristics.LENS_FACING_BACK;
    private int sensorOrientation;
    private Size previewSize;
    private Size photoSize;

    private volatile boolean cameraStarting;
    private boolean photoPending;
    private volatile boolean activityResumed;
    private int pendingPhotoRotation;

    private SegmentationProcessor liveSegmentation;
    private SegmentationProcessor photoSegmentation;
    private final List<PreviewDetector<?>> previewDetectors = new ArrayList<>();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_main);

        previewContainer = findViewById(R.id.preview_container);
        preview = findViewById(R.id.camera_preview);
        previewEffectsScroll = findViewById(R.id.preview_effects_scroll);
        previewEffects = findViewById(R.id.preview_effects);
        maskView = findViewById(R.id.mask_preview);
        performance = findViewById(R.id.performance_text);
        captureButton = findViewById(R.id.capture_button);
        switchButton = findViewById(R.id.switch_camera);
        latestPhoto = findViewById(R.id.latest_photo);
        ToggleButton segmentationToggle = findViewById(R.id.live_segmentation_toggle);
        segmentationToggle.setOnCheckedChangeListener(
                (button, checked) -> setLiveSegmentationEnabled(checked));
        setLiveSegmentationEnabled(segmentationToggle.isChecked());
        addPreviewDetector(R.id.barcode_scan_toggle, new PreviewBarcodeScanner(
                findViewById(R.id.barcode_result), findViewById(R.id.barcode_overlay)));
        addPreviewDetector(R.id.face_detection_toggle, new PreviewFaceDetector(
                findViewById(R.id.face_result), findViewById(R.id.face_overlay)));
        addPreviewDetector(R.id.face_mesh_toggle, new PreviewFaceMeshDetector(
                findViewById(R.id.face_mesh_result), findViewById(R.id.face_mesh_overlay)));
        addPreviewDetector(R.id.pose_detection_toggle, new PreviewPoseDetector(
                findViewById(R.id.pose_detection_result), findViewById(R.id.pose_overlay)));

        View root = (View) previewContainer.getParent();
        root.addOnLayoutChangeListener((view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> fitPreviewCanvas());

        captureButton.setOnClickListener(view -> capturePhoto());
        switchButton.setOnClickListener(view -> switchCamera());
        latestPhoto.setOnClickListener(view -> openLatestPhoto());
        if (state != null) {
            String savedPhotoUri = state.getString(STATE_LATEST_PHOTO_URI);
            if (savedPhotoUri != null) {
                latestPhotoUri = Uri.parse(savedPhotoUri);
                restorePhotoThumbnail(latestPhotoUri);
            }
        }
        preview.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
                if (activityResumed) {
                    openCamera(texture);
                }
            }

            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {
                // TextureView 在尺寸变化时会将默认 buffer 改为 View 的大小。
                setPreviewBufferSize(texture);
                resetPreviewDetections();
            }

            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
                clearLiveMask();
                closeCamera();
                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(SurfaceTexture texture) {
                processPreviewFrame();
            }
        });

        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, 10);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (latestPhotoUri != null) {
            state.putString(STATE_LATEST_PHOTO_URI, latestPhotoUri.toString());
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        activityResumed = true;
        latestPhoto.setEnabled(!photoPending && latestPhoto.getDrawable() != null);
        if (camera == null && !cameraStarting && preview.isAvailable()
                && checkSelfPermission(Manifest.permission.CAMERA)
                        == PackageManager.PERMISSION_GRANTED) {
            openCamera(preview.getSurfaceTexture());
        }
    }

    @Override
    protected void onPause() {
        activityResumed = false;
        super.onPause();
        closeCamera();
        cameraStarting = false;
        photoPending = false;
        clearLiveMask();
        captureButton.setEnabled(false);
        switchButton.setEnabled(false);
    }

    private void addPreviewDetector(int toggleId, PreviewDetector<?> detector) {
        previewDetectors.add(detector);
        ToggleButton toggle = findViewById(toggleId);
        toggle.setOnCheckedChangeListener((button, checked) -> detector.setEnabled(checked));
        detector.setEnabled(toggle.isChecked());
    }

    private void resetPreviewDetections() {
        for (PreviewDetector<?> detector : previewDetectors) {
            detector.resetPreview();
        }
    }

    private void closeCamera() {
        previewReady = false;
        resetPreviewDetections();
        if (session != null) {
            session.close();
            session = null;
        }
        if (camera != null) {
            camera.close();
            camera = null;
        }
        if (imageReader != null) {
            imageReader.close();
            imageReader = null;
        }
    }

    private void handleCameraLoss(CameraDevice device, String message) {
        device.close();
        runOnUiThread(() -> {
            if (!activityResumed || (camera != device && (camera != null || !cameraStarting))) {
                return;
            }
            closeCamera();
            cameraStarting = false;
            photoPending = false;
            latestPhoto.setEnabled(latestPhoto.getDrawable() != null);
            clearLiveMask();
            captureButton.setEnabled(false);
            switchButton.setEnabled(false);
            performance.setText(message);
        });
    }

    private void postStatus(String text) {
        runOnUiThread(() -> performance.setText(text));
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == 10
                && results.length > 0
                && results[0] == PackageManager.PERMISSION_GRANTED
                && preview.isAvailable()) {
            openCamera(preview.getSurfaceTexture());
        } else {
            performance.setText("需要相机权限");
        }
    }

    private void startCameraThread() {
        if (cameraThread != null) {
            return;
        }

        cameraThread = new HandlerThread("camera2-worker");
        cameraThread.start();
        cameraHandler = new Handler(cameraThread.getLooper());
    }

    // 必须在 UI 线程调用（会读写 View / SurfaceTexture 的默认 buffer size）。
    private void openCamera(SurfaceTexture texture) {
        if (cameraStarting || camera != null || texture == null) {
            return;
        }
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            postStatus("需要相机权限");
            return;
        }

        cameraStarting = true;
        startCameraThread();
        try {
            CameraManager manager = (CameraManager) getSystemService(CAMERA_SERVICE);
            cameraId = null;
            for (String id : manager.getCameraIdList()) {
                Integer facing = manager.getCameraCharacteristics(id)
                        .get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == lensFacing) {
                    cameraId = id;
                    break;
                }
            }
            if (cameraId == null) {
                throw new IllegalStateException("所选摄像头不可用");
            }

            CameraCharacteristics characteristics = manager.getCameraCharacteristics(cameraId);
            sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION);
            StreamConfigurationMap map = characteristics.get(
                    CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            photoSize = largestFourThree(map.getOutputSizes(android.graphics.ImageFormat.JPEG));
            previewSize = choosePreview(map.getOutputSizes(SurfaceTexture.class));
            setPreviewBufferSize(texture);
            fitPreviewCanvas();

            if (imageReader != null) {
                imageReader.close();
            }
            imageReader = ImageReader.newInstance(
                    photoSize.getWidth(), photoSize.getHeight(),
                    android.graphics.ImageFormat.JPEG, 2);
            imageReader.setOnImageAvailableListener(reader -> {
                Image image = reader.acquireLatestImage();
                if (image != null) {
                    onPhotoAvailable(image);
                }
            }, cameraHandler);

            postStatus("正在打开" + (lensFacing == CameraCharacteristics.LENS_FACING_FRONT
                    ? "前摄" : "后摄"));
            manager.openCamera(cameraId, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice device) {
                    if (!activityResumed) {
                        device.close();
                        cameraStarting = false;
                        return;
                    }
                    camera = device;
                    createSession(texture);
                }

                @Override
                public void onDisconnected(CameraDevice device) {
                    handleCameraLoss(device, "相机连接断开");
                }

                @Override
                public void onError(CameraDevice device, int error) {
                    handleCameraLoss(device, "Camera2 错误 " + error);
                }
            }, cameraHandler);
        } catch (Exception error) {
            cameraStarting = false;
            postStatus("打开相机失败：" + error.getMessage());
        }
    }

    private Size largestFourThree(Size[] sizes) {
        Size best = null;
        for (Size size : sizes) {
            boolean isFourThree = Math.abs(size.getWidth() / (float) size.getHeight() - 4f / 3f) < 0.03f;
            boolean isLarger = best == null
                    || size.getWidth() * size.getHeight() > best.getWidth() * best.getHeight();
            if (isFourThree && isLarger) {
                best = size;
            }
        }
        return best == null ? sizes[0] : best;
    }

    private Size screenSize() {
        if (Build.VERSION.SDK_INT >= 30) {
            Rect bounds = getWindowManager().getMaximumWindowMetrics().getBounds();
            return new Size(bounds.width(), bounds.height());
        }
        Point point = new Point();
        getWindowManager().getDefaultDisplay().getRealSize(point);
        return new Size(point.x, point.y);
    }

    private boolean isFourThree(Size size) {
        return Math.abs(size.getWidth() / (float) size.getHeight() - 4f / 3f) <= 0.01f;
    }

    private Size choosePreview(Size[] sizes) {
        // 预览流按传感器方向横向输出（如 960x720）：size.width 映射到屏幕高度方向，
        // size.height（短边）映射到屏幕宽度方向。从小到大挑短边不超过屏幕宽度、且
        // 最接近屏幕宽度的 4:3 尺寸（720 -> 960x720）。
        Size screen = screenSize();
        Log.d(TAG, "屏幕尺寸 " + screen);
        int screenWidth = screen.getWidth();
        int screenHeight = screen.getHeight();

        Size best = null;
        Size smallest = null;
        Size closest = null;
        float closestDiff = Float.MAX_VALUE;
        for (Size size : sizes) {
            float diff = Math.abs(size.getWidth() / (float) size.getHeight() - 4f / 3f);
            if (diff < closestDiff) {
                closestDiff = diff;
                closest = size;
            }
            if (!isFourThree(size)) {
                continue;
            }
            int shortEdge = Math.min(size.getWidth(), size.getHeight());
            int longEdge = Math.max(size.getWidth(), size.getHeight());
            if (smallest == null
                    || shortEdge < Math.min(smallest.getWidth(), smallest.getHeight())) {
                smallest = size;
            }
            if (shortEdge <= screenWidth && longEdge <= screenHeight
                    && (best == null
                    || shortEdge > Math.min(best.getWidth(), best.getHeight()))) {
                best = size;
            }
        }
        if (best != null) {
            return best;
        }
        return smallest != null ? smallest : closest;
    }

    private void createSession(SurfaceTexture texture) {
        try {
            Surface surface = new Surface(texture);
            CaptureRequest.Builder request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            request.addTarget(surface);
            camera.createCaptureSession(Arrays.asList(surface, imageReader.getSurface()),
                    new CameraCaptureSession.StateCallback() {
                        @Override
                        public void onConfigured(CameraCaptureSession configured) {
                            session = configured;
                            try {
                                request.set(CaptureRequest.CONTROL_AF_MODE,
                                        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
                                configured.setRepeatingRequest(request.build(), null, cameraHandler);
                                cameraStarting = false;
                                runOnUiThread(() -> {
                                    if (!activityResumed || session != configured) {
                                        return;
                                    }
                                    previewReady = true;
                                    showPreviewStatus();
                                    captureButton.setEnabled(!photoPending);
                                    switchButton.setEnabled(!photoPending);
                                });
                            } catch (Exception error) {
                                cameraStarting = false;
                                postStatus("启动预览失败：" + error.getMessage());
                            }
                        }

                        @Override
                        public void onConfigureFailed(CameraCaptureSession failed) {
                            cameraStarting = false;
                            postStatus("相机配流失败");
                        }
                    }, cameraHandler);
        } catch (Exception error) {
            cameraStarting = false;
            postStatus("创建预览失败：" + error.getMessage());
        }
    }

    private void setPreviewBufferSize(SurfaceTexture texture) {
        if (previewSize != null) {
            texture.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
        }
    }

    private Size orientedPreviewSize(int clockwiseRotation) {
        return clockwiseRotation % 180 == 0 ? previewSize
                : new Size(previewSize.getHeight(), previewSize.getWidth());
    }

    private void fitPreviewCanvas() {
        View root = (View) previewContainer.getParent();
        int rootWidth = root.getWidth();
        int rootHeight = root.getHeight();
        if (previewSize == null || rootWidth == 0 || rootHeight == 0) {
            return;
        }

        // TextureView 已应用相机 buffer 自带的传感器方向（以及前摄镜像）。
        // 这里只补偿屏幕旋转，并用转正后的帧宽高比布局，而不是直接套用 buffer 宽高比。
        int displayRotation = displayRotationDegrees();
        preview.setRotation(-displayRotation);
        Size displaySize = orientedPreviewSize(jpegRotation(displayRotation));
        double scale = Math.min(rootWidth / (double) displaySize.getWidth(),
                rootHeight / (double) displaySize.getHeight());
        int width = Math.max(1, (int) Math.round(displaySize.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(displaySize.getHeight() * scale));
        boolean displaySwapsAxes = displayRotation % 180 != 0;
        setFrameSize(previewContainer, width, height);
        setFrameSize(preview, displaySwapsAxes ? height : width,
                displaySwapsAxes ? width : height);
        int effectWidth = Math.max(1, width / EFFECT_SIZE_DIVISOR);
        int effectHeight = Math.max(1, height / EFFECT_SIZE_DIVISOR);
        // FrameLayout caps the wrap-content ScrollView at the preview height minus its margin.
        setFrameSize(previewEffectsScroll, effectWidth, ViewGroup.LayoutParams.WRAP_CONTENT);
        ViewGroup.MarginLayoutParams effectsParams =
                (ViewGroup.MarginLayoutParams) previewEffectsScroll.getLayoutParams();
        // Keep four quarter-height cards visible without scrolling whenever they fit.
        int topMargin = Math.min(effectsParams.getMarginStart(),
                height - EFFECT_SIZE_DIVISOR * (height / EFFECT_SIZE_DIVISOR));
        if (effectsParams.topMargin != topMargin) {
            effectsParams.topMargin = topMargin;
            previewEffectsScroll.setLayoutParams(effectsParams);
        }
        for (int i = 0; i < previewEffects.getChildCount(); i++) {
            setFrameSize(previewEffects.getChildAt(i), effectWidth, effectHeight);
        }
    }

    private void setFrameSize(View view, int width, int height) {
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params.width != width || params.height != height) {
            params.width = width;
            params.height = height;
            view.setLayoutParams(params);
        }
    }

    private int displayRotationDegrees() {
        int rotation = getWindowManager().getDefaultDisplay().getRotation();
        return rotation == Surface.ROTATION_90 ? 90
                : rotation == Surface.ROTATION_180 ? 180
                : rotation == Surface.ROTATION_270 ? 270 : 0;
    }

    private int jpegRotation(int displayRotation) {
        return lensFacing == CameraCharacteristics.LENS_FACING_FRONT
                ? (sensorOrientation + displayRotation) % 360
                : (sensorOrientation - displayRotation + 360) % 360;
    }

    private void setLiveSegmentationEnabled(boolean enabled) {
        liveSegmentationEnabled = enabled;
        clearLiveMask();
        Log.i(TAG, "Live segmentation " + (enabled ? "on" : "off")
                + ", submitted frames=" + liveFramesSubmitted);
        if (previewReady && !photoPending) {
            showPreviewStatus();
        }
    }

    private void clearLiveMask() {
        liveSegmentationGeneration++;
        awaitingLiveMask = true;
        maskView.setImageDrawable(null);
        maskView.setVisibility(View.GONE);
    }

    private void showPreviewStatus() {
        int status = liveSegmentationEnabled ? R.string.live_segmentation_on
                : R.string.live_segmentation_off;
        showPerformance(getString(status) + " | " + previewSize + " | 照片 " + photoSize);
    }

    private void showPerformance(String text) {
        performance.setText(photoStatus == null ? text : text + "\n" + photoStatus);
    }

    private boolean canProcessPreview() {
        return activityResumed && previewReady && !photoPending;
    }

    private boolean canProcessLiveFrame() {
        return liveSegmentationEnabled && canProcessPreview();
    }

    private void processPreviewFrame() {
        if (!canProcessPreview()) {
            return;
        }
        int frameRotation = (360 + (int) preview.getRotation()) % 360;
        boolean frontFacing = lensFacing == CameraCharacteristics.LENS_FACING_FRONT;
        for (PreviewDetector<?> detector : previewDetectors) {
            detector.onPreviewFrame(preview, frameRotation, frontFacing);
        }
        processLiveSegmentation(frameRotation);
    }

    private void processLiveSegmentation(int frameRotation) {
        if (!liveSegmentationEnabled || liveInferenceRunning) {
            return;
        }

        long started = SystemClock.elapsedRealtimeNanos();
        // getBitmap 已包含传感器方向，但不包含 View 的 rotation 属性。
        Size frameSize = orientedPreviewSize(sensorOrientation);
        double scale = SEGMENTATION_FRAME_LONG_EDGE
                / (double) Math.max(frameSize.getWidth(), frameSize.getHeight());
        Bitmap frame = preview.getBitmap(
                Math.max(1, (int) Math.round(frameSize.getWidth() * scale)),
                Math.max(1, (int) Math.round(frameSize.getHeight() * scale)));
        long bitmapMs = (SystemClock.elapsedRealtimeNanos() - started) / 1_000_000L;
        if (frame == null) {
            return;
        }

        if (liveSegmentation == null) {
            liveSegmentation = new SegmentationProcessor(SelfieSegmenterOptions.STREAM_MODE);
        }
        int generation = liveSegmentationGeneration;
        liveInferenceRunning = true;
        liveFramesSubmitted++;
        liveSegmentation.process(frame, frameRotation, new SegmentationProcessor.Callback() {
            @Override
            public void onMask(Bitmap bitmap, int width, int height, long elapsed) {
                frame.recycle();
                runOnUiThread(() -> {
                    liveInferenceRunning = false;
                    if (generation != liveSegmentationGeneration || !canProcessLiveFrame()) {
                        bitmap.recycle();
                        return;
                    }
                    maskView.setImageBitmap(bitmap);
                    maskView.setVisibility(View.VISIBLE);
                    if (awaitingLiveMask) {
                        Log.i(TAG, "Live segmentation first mask: " + width + "x" + height);
                        awaitingLiveMask = false;
                    }
                    showPerformance("取帧 " + bitmapMs + " ms  分割 " + elapsed + " ms");
                });
            }

            @Override
            public void onError(Exception error) {
                frame.recycle();
                runOnUiThread(() -> {
                    liveInferenceRunning = false;
                    if (generation == liveSegmentationGeneration && canProcessLiveFrame()) {
                        showPerformance("实时分割失败：" + error.getMessage());
                    }
                });
            }
        });
    }

    private void capturePhoto() {
        if (!previewReady || camera == null || session == null || photoPending) {
            return;
        }

        photoPending = true;
        pendingPhotoRotation = jpegRotation(displayRotationDegrees());
        captureButton.setEnabled(false);
        switchButton.setEnabled(false);
        latestPhoto.setEnabled(false);
        clearLiveMask();
        resetPreviewDetections();
        try {
            CaptureRequest.Builder request = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            request.addTarget(imageReader.getSurface());
            request.set(CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            request.set(CaptureRequest.JPEG_ORIENTATION, 0);
            session.capture(request.build(), new CameraCaptureSession.CaptureCallback() {
                @Override
                public void onCaptureFailed(CameraCaptureSession currentSession,
                        CaptureRequest failedRequest, CaptureFailure failure) {
                    finishPhoto("拍照失败");
                }
            }, cameraHandler);
            performance.setText("正在拍照并分割…");
        } catch (Exception error) {
            finishPhoto("拍照失败：" + error.getMessage());
        }
    }

    private void finishPhoto(String status) {
        runOnUiThread(() -> {
            photoPending = false;
            photoStatus = status;
            latestPhoto.setEnabled(latestPhoto.getDrawable() != null);
            if (activityResumed && previewReady) {
                showPreviewStatus();
                captureButton.setEnabled(true);
                switchButton.setEnabled(true);
            }
        });
    }

    private void onPhotoAvailable(Image image) {
        try {
            ByteBuffer buffer = image.getPlanes()[0].getBuffer();
            byte[] jpeg = new byte[buffer.remaining()];
            buffer.get(jpeg);
            image.close();
            PhotoStore.save(this, jpeg, pendingPhotoRotation,
                    lensFacing == CameraCharacteristics.LENS_FACING_FRONT, new PhotoStore.Callback() {
                        @Override
                        public void onSaved(Uri uri, Bitmap upright) {
                            runOnUiThread(() -> segmentCapturedPhoto(uri, upright));
                        }

                        @Override
                        public void onError(Exception error) {
                            finishPhoto("保存照片失败：" + error.getMessage());
                        }
                    });
        } catch (Exception error) {
            image.close();
            finishPhoto("读取照片失败：" + error.getMessage());
        }
    }

    private void openLatestPhoto() {
        if (latestPhotoUri == null || photoPending) {
            return;
        }
        Intent viewPhoto = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(latestPhotoUri, "image/jpeg")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(viewPhoto);
        } catch (ActivityNotFoundException | SecurityException error) {
            Toast.makeText(this, R.string.open_photo_unavailable, Toast.LENGTH_SHORT).show();
        }
    }

    private void restorePhotoThumbnail(Uri uri) {
        startCameraThread();
        cameraHandler.post(() -> {
            Bitmap thumbnail;
            try {
                thumbnail = PhotoStore.loadThumbnail(this, uri, PHOTO_THUMBNAIL_SIZE);
            } catch (IOException | IllegalArgumentException | SecurityException error) {
                Log.w(TAG, "Could not restore the last photo thumbnail", error);
                return;
            }
            runOnUiThread(() -> {
                if (isDestroyed() || !uri.equals(latestPhotoUri)) {
                    thumbnail.recycle();
                    return;
                }
                showPhotoThumbnail(uri, thumbnail);
            });
        });
    }

    private void showPhotoThumbnail(Uri uri, Bitmap thumbnail) {
        latestPhotoUri = uri;
        latestPhoto.setImageBitmap(thumbnail);
        latestPhoto.setEnabled(!photoPending);
    }

    private void segmentCapturedPhoto(Uri uri, Bitmap photo) {
        if (isDestroyed()) {
            photo.recycle();
            return;
        }

        Bitmap thumbnail = ThumbnailUtils.extractThumbnail(
                photo, PHOTO_THUMBNAIL_SIZE, PHOTO_THUMBNAIL_SIZE);
        showPhotoThumbnail(uri, thumbnail);

        // 静态分割不读取实时开关，也不使用预览流的时序状态或遮罩窗口。
        if (photoSegmentation == null) {
            photoSegmentation = new SegmentationProcessor(SelfieSegmenterOptions.SINGLE_IMAGE_MODE);
        }
        photoSegmentation.process(photo, new SegmentationProcessor.Callback() {
            @Override
            public void onMask(Bitmap bitmap, int width, int height, long elapsed) {
                Log.i(TAG, "Photo segmentation complete: " + width + "x" + height
                        + " in " + elapsed + " ms");
                bitmap.recycle();
                finishPhoto("照片已保存 | " + photo.getWidth() + "×" + photo.getHeight()
                        + " | 静态分割 " + elapsed + " ms");
            }

            @Override
            public void onError(Exception error) {
                finishPhoto("照片已保存，分割失败：" + error.getMessage());
            }
        });
    }

    private void switchCamera() {
        if (!previewReady || cameraStarting || camera == null || photoPending) {
            return;
        }

        cameraStarting = true;
        captureButton.setEnabled(false);
        switchButton.setEnabled(false);
        clearLiveMask();
        lensFacing = lensFacing == CameraCharacteristics.LENS_FACING_BACK
                ? CameraCharacteristics.LENS_FACING_FRONT : CameraCharacteristics.LENS_FACING_BACK;
        closeCamera();
        cameraHandler.postDelayed(() -> {
            cameraStarting = false;
            // openCamera 会读写 View/SurfaceTexture，必须在 UI 线程调用
            runOnUiThread(() -> {
                if (activityResumed && preview.isAvailable()) {
                    openCamera(preview.getSurfaceTexture());
                }
            });
        }, 500);
    }

    @Override
    protected void onDestroy() {
        closeCamera();
        for (PreviewDetector<?> detector : previewDetectors) {
            detector.close();
        }
        if (cameraThread != null) {
            cameraThread.quitSafely();
        }
        if (liveSegmentation != null) {
            liveSegmentation.close();
        }
        if (photoSegmentation != null) {
            photoSegmentation.close();
        }
        super.onDestroy();
    }
}
