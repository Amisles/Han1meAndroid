# 听译 + 翻译调试（音频 → 文字 → 中文）

> 实时翻译的前两步：视频音轨解成 WAV、按静音切句、逐句识别，再把每句送去翻译。
> 结果只写日志。入口藏在播放器「更多」菜单里，由 `AppFeatures.ASR_DEBUG_ENABLED` 控制。

## 1. 准备听译模型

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

## 2. 准备翻译模型（JimakuMT-ja-zh-70m 的 ONNX 导出）

`best_model/` 导出成 encoder + decoder 两个 ONNX（见 `docs/models.md`），量化后合计约 107MB：

```bash
adb shell mkdir -p /sdcard/Android/data/app.amisles.hanime/files/models/jimakumt

adb push docs/models/jimakumt-ja-zh-70m/onnx/encoder_model_int8.onnx \
  /sdcard/Android/data/app.amisles.hanime/files/models/jimakumt/
adb push docs/models/jimakumt-ja-zh-70m/onnx/decoder_model_int8.onnx \
  /sdcard/Android/data/app.amisles.hanime/files/models/jimakumt/
adb push docs/models/jimakumt-ja-zh-70m/onnx/spm_pieces.json \
  /sdcard/Android/data/app.amisles.hanime/files/models/jimakumt/
```

没有本地副本时，这三个文件与远端 ModelScope 仓库里的同一份一致，下载地址与 SHA-256 见 `docs/models.md` 的「分发」一节。

分词在设备上由 `SentencePieceUnigram` 自实现（identity 规范化 + 加 ▁ 前缀），
词表与分数来自 `spm_pieces.json`，不依赖 native SentencePiece。

## 3. sherpa-onnx AAR

`docs/models/sherpa-onnx-2.0.3.aar` 不属于仓库内容。构建脚本读的是本地托管的 Maven 坐标：

```bash
mkdir -p maven/com/k2fsa/sherpa/sherpa-onnx/2.0.3
cp docs/models/sherpa-onnx-2.0.3.aar maven/com/k2fsa/sherpa/sherpa-onnx/2.0.3/
```

缺这个 AAR 时 `:data` 会编译 `src/stub` 下的占位实现（听译直接返回「模型缺失」），
其余功能与 CI 不受影响。

## 4. 触发

1. 打开任意视频详情页（**建议先下载该视频**：有本地成品文件时直接读本地，不占流量、不受防盗链影响）。
2. 播放器「更多」菜单 →「听译测试（导出 WAV）」。
3. 底部提示「听译测试已开始」，完成后提示段落数。

只处理前 **300 秒**（`DetailViewModel.ASR_DEBUG_MAX_SECONDS`）。

## 5. 字幕上屏

详情页播放器的「更多」菜单里现在有三项：

| 菜单项 | 行为 |
| --- | --- |
| 翻译本片字幕 | 整片听译：解音轨 → VAD 分句 → 识别 → 逐句翻译 → 落库，完成后自动打开字幕。首次约 3–5 分钟（与片长、机型相关），日志按 `[ASR] #xx` 与 `[SUB]` 给进度 |
| 显示字幕 / 隐藏字幕 | 已有缓存时出现；只切叠加层，不重新计算 |
| 听译测试（导出 WAV） | 只跑前 300 秒并把音频导出到 Download/Hanime/asr，用来人耳核对分句 |

字幕存在 Room 的 `subtitle_cues`（按 videoId + startMs 去重，整片覆盖式写入），
再次进入同一视频直接读库、不重复计算；重新听译会整体替换旧字幕。

叠加层只画译文，位置固定在画面下方、控制栏之上；seek / 倍速 / 暂停都按播放位置实时取句。

## 6. 看结果

```bash
adb logcat -s ASR:I MT:I
# 或读应用日志文件
adb shell run-as app.amisles.hanime cat files/hanime_app.log
```

```
[ASR] 开始听译：本地文件 /storage/.../xxx.mp4｜标题=...｜上限=300s
[ASR] 解码完成：44100Hz 2ch → 16000Hz 单声道，300.0s（已按上限截断）
[ASR] WAV 已保存：Download/Hanime/asr/asr_xxx_20261130_113000.wav（9.4 MB）
[ASR] VAD 切出 42 段
[ASR] #01 00:00.320-00:02.480 (2.16s) ja こんにちは…
[MT] #01 こんにちは… → 你好……
```

WAV 在公共下载目录，直接拉出来听：

```bash
adb pull /sdcard/Download/Hanime/asr/
```

## 7. 已知限制

- 只支持渐进式媒体（本地 mp4 / 站点直链）；HLS 清单解不了，日志会直接说明。
- 翻译用的是**不带 KV cache** 的解码器（每次重喂完整前缀）：桌面 CPU int8 单句 20–45 ms，
  手机随之放大数倍；要更快的下一步是导出带 past 的 decoder 或换 CTranslate2。
- 同时只跑一条流水线；ASR 结束会释放模型，再加载翻译模型。
- 分句粒度由 `SherpaVadSegmenter` 的 `minSilenceDuration`（0.35s）与 `maxSpeechDuration`（8s）决定。
