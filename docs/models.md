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

导出的图接口（应用侧按此驱动）：

- encoder：`input_ids` int64 [1, n]、`attention_mask` int64 [1, n] → `last_hidden_state` float [1, n, 640]
- decoder：`input_ids` int64 [1, t]、`encoder_hidden_states` float [1, n, 640]、`encoder_attention_mask` int64 [1, n] → `logits` float [1, t, 32001]
- 解码：从 `</s>`(32000) 起贪心，遇 `</s>`(0) 停；词表 32001，`spm_pieces.json` 供端上 unigram 分词

## 与应用的接线位置

- ASR：`data/src/sherpa/java/.../asr/`（模型路径由 `AsrModelLocator` 决定，放在设备
  `/sdcard/Android/data/app.amisles.hanime/files/models/` 下）
- 翻译：尚未接入。CTranslate2 需要自带 NDK 编译（README 第四节给了 CMake 参数）；
  另一条路是把 `best_model/` 导出成 ONNX（encoder + decoder）用 ONNX Runtime 跑，
  与仓库里 `opus-mt-ja-zh/onnx/` 的做法一致。
