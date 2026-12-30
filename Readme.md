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


Boundaries：
1、基于MTK G81平台，12nm，2*A75 + 6*A55, 2.0GHz + 1.8GHz
2、Apk使用Java开发语言，基于Camera2 API的SDK
3、不自行开发算法模型，直接使用 Google ML Kit 提供的能力
