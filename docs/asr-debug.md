# 听译调试（音频 → 文字）

> 实时翻译的第一步：把视频音轨解成 WAV、按静音切句、逐句识别，结果只写日志。
> 入口藏在播放器「更多」菜单里，由 `AppFeatures.ASR_DEBUG_ENABLED` 控制，正式字幕上线前删除。

## 1. 准备模型

模型不进 APK（SenseVoice int8 约 237MB），放在应用专属外部目录，无需存储权限：

```bash
adb shell mkdir -p /sdcard/Android/data/app.amisles.hanime/files/models/sensevoice

adb push docs/models/sensevoice/model.int8.onnx \
  /sdcard/Android/data/app.amisles.hanime/files/models/sensevoice/model.int8.onnx
adb push docs/models/sensevoice/tokens.txt \
  /sdcard/Android/data/app.amisles.hanime/files/models/sensevoice/tokens.txt
adb push docs/models/silero_vad.onnx \
  /sdcard/Android/data/app.amisles.hanime/files/models/silero_vad.onnx
```

模型缺失时不会崩，只会在日志里列出缺哪个文件、该放到哪。

## 2. sherpa-onnx AAR

`docs/models/sherpa-onnx-2.0.3.aar` 不属于仓库内容。构建脚本读的是本地托管的 Maven 坐标：

```bash
mkdir -p maven/com/k2fsa/sherpa/sherpa-onnx/2.0.3
cp docs/models/sherpa-onnx-2.0.3.aar maven/com/k2fsa/sherpa/sherpa-onnx/2.0.3/
```

缺这个 AAR 时 `:data` 会编译 `src/stub` 下的占位实现（听译直接返回「模型缺失」），
其余功能与 CI 不受影响。

## 3. 触发

1. 打开任意视频详情页（**建议先下载该视频**：有本地成品文件时直接读本地，不占流量、不受防盗链影响）。
2. 播放器「更多」菜单 →「听译测试（导出 WAV）」。
3. 底部提示「听译测试已开始」，完成后提示段落数。

只处理前 **300 秒**（`DetailViewModel.ASR_DEBUG_MAX_SECONDS`），够听分句效果又不至于每次都等整集。

## 4. 看结果

日志（debug 包）：

```bash
adb logcat -s ASR:I
# 或读应用日志文件
adb shell run-as app.amisles.hanime cat files/hanime_app.log
```

片段格式：

```
[ASR] 开始听译：本地文件 /storage/.../xxx.mp4｜标题=...｜上限=300s
[ASR] 解码完成：44100Hz 2ch → 16000Hz 单声道，300.0s（已按上限截断）
[ASR] WAV 已保存：Download/Hanime/asr/asr_xxx_20261130_113000.wav（9.4 MB）
[ASR] VAD 切出 42 段
[ASR] #01 00:00.320-00:02.480 (2.16s) ja こんにちは…
```

WAV 在公共下载目录，直接拉出来听：

```bash
adb pull /sdcard/Download/Hanime/asr/
```

## 5. 已知限制

- 只支持渐进式媒体（本地 mp4 / 站点直链）；HLS 清单解不了，日志会直接说明。
- 同时只跑一条流水线（模型常驻内存数百 MB）。
- 打断点：`SherpaVadSegmenter` 的 `minSilenceDuration`（0.35s）与 `maxSpeechDuration`（8s）决定分句粒度。
