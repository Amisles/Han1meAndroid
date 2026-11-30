# 本地模型清单

模型体积从几十 MB 到几百 MB，一律**不入库**（见 `.gitignore` 的 `docs/models/`），
按需下载到本目录。缺失时应用侧会走占位实现或直接报「模型缺失」，不会崩。

| 目录 / 文件 | 内容 | 用途 | 获取 |
| --- | --- | --- | --- |
| `sensevoice/model.int8.onnx` + `sensevoice/tokens.txt` | SenseVoiceSmall int8，237MB | 听译 ASR（`docs/asr-debug.md`） | [sherpa-onnx 模型发布](https://github.com/k2-fsa/sherpa-onnx/releases) |
| `silero_vad.onnx` | silero-vad，644KB | 静音切句 | 同上 |
| `sherpa-onnx-2.0.3.aar` | sherpa-onnx Android AAR，52MB | 听译运行时 | 同上 |
| `jimakumt-ja-zh-70m/` | JimakuMT ja→zh：`ct2_int8/` 69MB、`best_model/` 266MB、`onnx/` 48+59MB | 字幕翻译（本项目自训，应用用 `onnx/` 的 int8 导出） | 见下方 |
| `opus-mt-ja-zh/` | MarianMT d=512 6+6 层的 ONNX 导出 | 早期翻译实验 | 早期本地导出，未入库 |
| `qwen3_0.6b_nothink_q4_block32_ekv1280.litertlm` | Qwen3-0.6B LiteRT-LM，347MB | 早期 LLM 翻译实验 | [ModelScope](https://modelscope.cn/models/Qwen/Qwen3-0.6B) |

## JimakuMT-ja-zh-70m

- 仓库：<https://www.modelscope.cn/models/Amisles/JimakuMT-ja-zh-70m>（Apache-2.0）
- 架构：MarianMT，6 层 Encoder + 3 层 Decoder，`d_model=640`、`ffn=2560`、`heads=10`、词表 32001
- 产物：`best_model/`（PyTorch fp32 + 完整 tokenizer）、`ct2_int8/`（CTranslate2 INT8，68MB）
- 校验：`best_model/model.safetensors` 的 SHA-256
  = `64fc3b6f02e0937afc87c5761bd63d12b721264b92d0ee1c8654ba67dfb1a409`

下载（ModelScope 的文件接口，路径里的 `/` 要转义为 `%2F`）：

```bash
BASE='https://www.modelscope.cn/api/v1/models/Amisles/JimakuMT-ja-zh-70m/repo?Revision=master&FilePath='
mkdir -p docs/models/jimakumt-ja-zh-70m/{best_model,ct2_int8}
for f in README.md configuration.json \
         best_model/config.json best_model/generation_config.json best_model/tokenizer_config.json \
         best_model/vocab.json best_model/source.spm best_model/target.spm best_model/model.safetensors \
         ct2_int8/config.json ct2_int8/shared_vocabulary.json ct2_int8/model.bin; do
  curl -L --fail -o "docs/models/jimakumt-ja-zh-70m/$f" "$BASE${f//\//%2F}"
done
```

### ONNX 导出（应用使用的形态）

`best_model/` 用 optimum 导出成 encoder + decoder（不带 KV cache），再动态量化到 int8：

```bash
python -m venv D:\model-export-venv
D:\model-export-venv\Scripts\pip install torch==2.9.1 --index-url https://download.pytorch.org/whl/cpu
D:\model-export-venv\Scripts\pip install transformers==4.57.6 sentencepiece optimum optimum-onnx onnx onnxruntime

python - <<'PY'
from optimum.exporters.onnx import main_export
main_export(model_name_or_path=r"docs/models/jimakumt-ja-zh-70m/best_model",
            output=r"docs/models/jimakumt-ja-zh-70m/onnx",
            task="translation", framework="pt", opset=17, device="cpu")
PY

python - <<'PY'
import onnxruntime.quantization as q
for n in ["encoder_model", "decoder_model"]:
    q.quantize_dynamic(f"docs/models/jimakumt-ja-zh-70m/onnx/{n}.onnx",
                       f"docs/models/jimakumt-ja-zh-70m/onnx/{n}_int8.onnx",
                       weight_type=q.QuantType.QInt8)
PY
```

端上分词不依赖 native SentencePiece：词表与分数从 `source.spm` 导成 `spm_pieces.json`（`t` 是 piece 类型，端上只读 `pieces` 与 `unkId`）：

```bash
python - <<'PY'
import json, sentencepiece as spm
sp = spm.SentencePieceProcessor(model_file="docs/models/jimakumt-ja-zh-70m/onnx/source.spm")
kinds = {3: sp.is_control, 2: sp.is_unknown, 5: sp.is_unused, 6: sp.is_byte}
def kind(i):
    for piece_type, is_type in kinds.items():
        if is_type(i): return piece_type
    return 1
pieces = [{"p": sp.id_to_piece(i), "s": sp.get_score(i), "t": kind(i)} for i in range(sp.vocab_size())]
doc = {"addDummyPrefix": True, "removeExtraWhitespaces": True, "escapeWhitespaces": True,
       "unkId": sp.unk_id(), "pieces": pieces}
open("docs/models/jimakumt-ja-zh-70m/onnx/spm_pieces.json", "w", encoding="utf-8").write(
    json.dumps(doc, ensure_ascii=False))
PY
```

导出的图接口（应用侧按此驱动）：

- encoder：`input_ids` int64 [1, n]、`attention_mask` int64 [1, n] → `last_hidden_state` float [1, n, 640]
- decoder：`input_ids` int64 [1, t]、`encoder_hidden_states` float [1, n, 640]、`encoder_attention_mask` int64 [1, n] → `logits` float [1, t, 32001]
- 解码：源端 id 末尾补 `</s>`(0)，解码从 32000（`<pad>`）起贪心，遇 `</s>`(0) 停；词表 32001，`spm_pieces.json` 供端上 unigram 分词

### 分发（上传到 ModelScope）

仓库既放权重也当分发通道：远端有 `best_model/`、`ct2_int8/`、`onnx/` 与 `manifest.json`，
应用按清单里的字节数与 SHA-256 下载、校验，不再依赖 adb push。

| 处置 | 文件 | 体积 | 说明 |
| --- | --- | --- | --- |
| 必须 | `onnx/encoder_model_int8.onnx` | 48.3 MiB | 端上编码器 |
| 必须 | `onnx/decoder_model_int8.onnx` | 58.6 MiB | 端上解码器 |
| 必须 | `onnx/spm_pieces.json` | 1.6 MiB | 端上 unigram 分词，免 native 依赖 |
| 必须 | `manifest.json` | 1 KB | 三个运行时文件的字节数与 SHA-256 |
| 顺带 | `onnx/` 的 `config.json`、`generation_config.json`、`tokenizer_config.json`、`special_tokens_map.json`、`vocab.json`、`source.spm`、`target.spm` | 2.0 MiB | 让 `onnx/` 自带导出配置与分词器，便于复现与核对 |
| 更新 | `README.md` | — | 补 ONNX 用法（含源端 `</s>`）与 `manifest.json` 入口 |
| 不上传 | `onnx/encoder_model.onnx`、`onnx/decoder_model.onnx` | 445 MiB | fp32 图由 `best_model/` 一条命令重导，客户端不用 |

公开仓库只放本项目产物：`opus-mt-ja-zh/` 是早期实验，sherpa AAR 与 SenseVoice 是第三方件，各回各的上游。

本地目录与远端同构，直接 git 上传（`.gitattributes` 已把 `*.onnx` 纳入 LFS）：

```bash
git clone https://www.modelscope.cn/Amisles/JimakuMT-ja-zh-70m.git D:/modelscope-jimakumt
cd D:/modelscope-jimakumt
mkdir -p onnx
for f in encoder_model_int8.onnx decoder_model_int8.onnx spm_pieces.json config.json \
         generation_config.json tokenizer_config.json special_tokens_map.json \
         vocab.json source.spm target.spm; do
  cp "D:/hanime/docs/models/jimakumt-ja-zh-70m/onnx/$f" onnx/
done
cp "D:/hanime/docs/models/jimakumt-ja-zh-70m/manifest.json" "D:/hanime/docs/models/jimakumt-ja-zh-70m/README.md" .
git add -A && git commit -m "Add ONNX Runtime int8 export for on-device inference" && git push
```

应用内下载在 设置 → 字幕翻译模型：`SubtitleModelManager` 先取 `manifest.json`，按 `Range` 续传三个运行时文件到 `models/jimakumt/`，
逐个校验 SHA-256 通过后才改名落盘。

下载端行为（实测）：

- 匿名可下，不需要 token：`GET /api/v1/models/{owner}/{name}/repo?Revision=master&FilePath={路径}`，路径里的 `/` 转成 `%2F`
- 支持 `Range`（`206`），可断点续传；8 MiB 分片实测约 13 MB/s
- 文件不存在返回 `404`；`ETag` 是 OSS 分片 MD5、不是 SHA-256，校验一律以 `manifest.json` 为准

## 与应用的接线位置

- ASR：`data/src/sherpa/java/.../asr/`（模型路径由 `AsrModelLocator` 决定，放在设备
  `/sdcard/Android/data/app.amisles.hanime/files/models/` 下）
- 翻译：`data/src/main/java/.../translate/`（模型路径由 `TranslationModelLocator` 决定，放在设备 `models/jimakumt/` 下），
  ONNX Runtime 跑 `onnx/` 的两张 int8 图，分词走 `SentencePieceUnigram`
