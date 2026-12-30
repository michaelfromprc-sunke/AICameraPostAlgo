Summary:开发一个基于Android平台的后处理算法

Target：
Step1. 开发一个用于调试的相机应用
Step1.1. 相机应用默认竖屏，不支持横屏；支持 4:3 画幅选择，画面无压缩、拉伸、旋转或镜像异常
Step1.2. 相机应用支持前、后摄像头切换；拍照后点击缩略图可在系统相册中查看最近拍摄的照片
Step1.3. 在相机预览上叠加一个 ImageView，用于显示人物前景分割结果

Step2. 集成Google ML Kit机器学习套件中的各种功能
Step2.1 在预览画面的上方空白区域添加一个功能区域，后续要分别添加各种ToggleButton，用于开启/关闭各种学习套件集成的功能
Step2.2 在预览左上角用纵向 LinearLayout 叠放各功能的结果 ImageView，每项宽、高各为预览画面的 1/4。开关开启时显示对应处理结果；关闭时停止对应实时处理并隐藏该项。
Step2.3 第一个开关默认关闭，仅控制实时分割；开启时显示 Google ML Kit Selfie Segmentation 的人物前景遮罩，不单独分割脸部。拍照后仍执行静态分割，不受开关影响。

Step3. 集成条码扫描（Barcode Scanning）
Step3.1 新增条码扫描 ToggleButton 和预览区叠加控件，显示识别框与结果。
Step3.2 接入 Google ML Kit Barcode Scanning，导通 Camera2 实时预览的二维码和一维条码识别。
Step4. 集成文字识别（Text Recognition v2）
Step5. 集成人脸检测（Face Detection）
Step5.1 新增人脸检测 ToggleButton 和预览区叠加控件，控件显示人脸数量、每张人脸的关键信息、当超过2张人脸时，空间内只显示最大的两个人脸的关键信息
Step5.2 接入 Google ML Kit 人脸识别，并且预览界面需要显示人脸方形框
Step6. 集成人脸网格（Face Mesh Detection）
Step7. 集成姿态检测（Pose Detection）

Boundaries：
1、基于MTK G81平台，12nm，2*A75 + 6*A55, 2.0GHz + 1.8GHz
2、Apk使用Java开发语言，基于Camera2 API的SDK
3、不自行开发算法模型，直接使用 Google ML Kit 提供的能力
