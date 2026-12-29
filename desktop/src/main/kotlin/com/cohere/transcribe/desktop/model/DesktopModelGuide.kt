package com.cohere.transcribe.desktop.model

import com.cohere.transcribe.core.ResolvedUiLanguage
import com.cohere.transcribe.core.pickText
import com.cohere.transcribe.desktop.translate.DesktopTranslatorBackend
import com.cohere.transcribe.desktop.translate.EmbeddedGgufModelVariant
import com.cohere.transcribe.desktop.translate.GgufModelFamily

enum class DesktopGuideEngineId(val id: String) {
    OPUS_MT_CT2("opus_mt_ct2"),
    M2M100_CT2("m2m100_ct2"),
    MARIAN_ONNX("marian_onnx"),
    NLLB_M2M_ONNX("nllb_m2m_onnx"),
    HY_MT3_GGUF("hy_mt3_gguf"),
    TRANSLATEGEMMA_GGUF("translategemma_gguf"),
    GOOGLE_DIRECT("google_direct"),
    APPLE_OFFLINE("apple_offline"),
    EXTERNAL_QWEN_LLM("external_qwen_llm");

    companion object {
        fun fromId(id: String): DesktopGuideEngineId? = entries.firstOrNull { it.id == id }

        fun fromActive(
            backend: DesktopTranslatorBackend,
            ct2PreferredMode: String,
            ggufVariant: EmbeddedGgufModelVariant,
            customGgufPath: String
        ): DesktopGuideEngineId = when (backend) {
            DesktopTranslatorBackend.CTRANSLATE2 ->
                if (ct2PreferredMode.equals("m2m100", ignoreCase = true)) M2M100_CT2 else OPUS_MT_CT2
            DesktopTranslatorBackend.MARIAN_MT -> MARIAN_ONNX
            DesktopTranslatorBackend.LOCAL_ONNX -> NLLB_M2M_ONNX
            DesktopTranslatorBackend.EMBEDDED_GGUF ->
                if (ggufVariant.resolvedFamily(customGgufPath) == GgufModelFamily.TRANSLATEGEMMA) {
                    TRANSLATEGEMMA_GGUF
                } else {
                    HY_MT3_GGUF
                }
            DesktopTranslatorBackend.GOOGLE_DIRECT -> GOOGLE_DIRECT
            DesktopTranslatorBackend.APPLE_OFFLINE -> APPLE_OFFLINE
            DesktopTranslatorBackend.LOCAL_LLM -> EXTERNAL_QWEN_LLM
            DesktopTranslatorBackend.CUSTOM_API -> EXTERNAL_QWEN_LLM
        }
    }
}

data class ModelGuideSpec(
    val id: String,
    val title: String,
    val badge: String,
    val supportedMainstreamLanguages: String,
    val hardwarePath: String,
    val speedRating: String,
    val qualityRating: String,
    val memoryFootprint: String,
    val recommendedFor: String,
    val expertNote: String
)

object DesktopModelGuideCatalog {
    fun asrGuide(variant: DesktopModelVariant, lang: ResolvedUiLanguage): ModelGuideSpec {
        val allLangs = pickText(
            lang,
            "繁／簡中文、英文、日文、韓文、法文、德文、西班牙文、義大利文、葡萄牙文、荷蘭文、波蘭文、希臘文、越南文、阿拉伯文（共 14 語 + 自動偵測）",
            "Chinese (ZH), EN, JA, KO, FR, DE, ES, IT, PT, NL, PL, EL, VI, AR (14 langs + Auto-detect)",
            "中国語・英語・日本語・韓国語・仏・独・西・伊・葡・蘭・波・希・越・阿（14言語＋自動検出）",
            "중국어, 영어, 일본어, 한국어, 프랑스어, 독일어, 스페인어, 이탈리아어, 포르투갈어, 네덜란드어, 폴란드어, 그리스어, 베트남어, 아랍어 (14개 + 자동 감지)",
            "繁／简中文、英文、日文、韩文、法文、德文、西班牙文、意大利文、葡萄牙文、荷兰文、波兰文、希腊文、越南文、阿拉伯文（共 14 语 + 自动检测）"
        )
        return when (variant) {
            DesktopModelVariant.COHERE_2_NANO_INT8 -> ModelGuideSpec(
                id = variant.id,
                title = "Cohere Transcribe 2.0 Nano (INT8)",
                badge = pickText(lang, "推薦預設", "Recommended", "推奨", "추천", "推荐默认"),
                supportedMainstreamLanguages = allLangs,
                hardwarePath = "CPU / CoreML / CUDA / OpenVINO / WebGPU",
                speedRating = "★★★★★",
                qualityRating = "★★★★☆",
                memoryFootprint = "RAM ~0.8–1.2 GB",
                recommendedFor = pickText(lang, "即時影片雙語字幕、會議口譯、大多數筆電與桌機", "Live bilingual subtitles, meetings, most laptops & desktops", "リアルタイム字幕、会議通訳、一般的なPC", "실시간 자막, 회의 통역, 대부분 PC", "实时视频双语字幕、会议口译、大多数电脑"),
                expertNote = pickText(lang, "INT8 量化兼顧極低延遲與準確率，是多數硬體上字幕產出最流暢的語音模型。", "INT8 quantization delivers the lowest latency while maintaining strong accuracy for live subtitles.", "INT8 量子化により低遅延と高精度を両立した最適なリアルタイムモデルです。", "INT8 양자화로 낮은 지연 시간과 높은 정확도를 균형 있게 제공합니다.", "INT8 量化兼顾极低延迟与准确率，是实时字幕最流畅的语音模型。")
            )
            DesktopModelVariant.COHERE_2_NANO_FP32 -> ModelGuideSpec(
                id = variant.id,
                title = "Cohere Transcribe 2.0 Nano (FP32)",
                badge = pickText(lang, "原精度", "Full Precision", "高精度", "원본 정밀도", "原精度"),
                supportedMainstreamLanguages = allLangs,
                hardwarePath = "CPU / GPU (FP32)",
                speedRating = "★★★☆☆",
                qualityRating = "★★★★☆",
                memoryFootprint = "RAM ~1.6–2.4 GB",
                recommendedFor = pickText(lang, "離線影音檔案轉錄或記憶體充裕的桌機", "Offline media file transcription with abundant RAM", "オフライン音声ファイル文字起こし", "오프라인 미디어 파일 변환", "离线音视频转写或内存充裕的台式机"),
                expertNote = pickText(lang, "檔案與記憶體需求較大，若用於即時字幕，Nano INT8 通常快 2 倍且體感準確度相近。", "Requires ~2x memory and compute; for live captions Nano INT8 is usually much faster with nearly identical quality.", "メモリ使用量が大きいため、ライブ字幕では Nano INT8 を推奨します。", "메모리 사용량이 크므로 실시간 자막에는 Nano INT8을 권장합니다.", "体积与内存占用翻倍，实时字幕通常建议优先选 Nano INT8。")
            )
            DesktopModelVariant.COHERE_2_FULL_INT8 -> ModelGuideSpec(
                id = variant.id,
                title = "Cohere Transcribe 2.0 Full (2.1B INT8)",
                badge = pickText(lang, "高準確率", "High Accuracy", "高精度", "고정밀", "高准确率"),
                supportedMainstreamLanguages = allLangs,
                hardwarePath = "GPU (CUDA / CoreML / WebGPU) / Multi-core CPU",
                speedRating = "★★★☆☆",
                qualityRating = "★★★★★",
                memoryFootprint = "RAM ~2.6–3.8 GB",
                recommendedFor = pickText(lang, "專業專有名詞、口音較重或高速演講的精準轉錄", "Technical jargon, accented speech, high-accuracy transcripts", "専門用語・訛りがある音声の高精度認識", "전문 용어 및 억양이 있는 고정밀 인식", "专业术语、口音较重或高准确率转写"),
                expertNote = pickText(lang, "辨識能力最強，但在純 CPU 上延遲較高，建議搭配 GPU 加速或用於影音檔案轉錄。", "Highest ASR fidelity; slower on CPU-only systems, ideal with GPU acceleration or media files.", "最高精度ですが CPU のみでは遅延が増えるため、GPU 併用またはファイル変換向きです。", "가장 높은 정확도를 제공하며 GPU 가속 또는 파일 변환에 적합합니다.", "识别精度最强，纯 CPU 延迟偏高，建议配合 GPU 或用于文件转写。")
            )
            DesktopModelVariant.CUSTOM_LOCAL -> ModelGuideSpec(
                id = variant.id,
                title = pickText(lang, "自訂本機 ONNX 模型資料夾", "Custom Local ONNX Folder", "カスタムローカル ONNX", "사용자 지정 로컬 ONNX", "自定义本地 ONNX 模型"),
                badge = pickText(lang, "自訂", "Custom", "カスタム", "사용자 지정", "自定义"),
                supportedMainstreamLanguages = allLangs,
                hardwarePath = "ONNX Runtime (Auto)",
                speedRating = "—",
                qualityRating = "—",
                memoryFootprint = pickText(lang, "依模型而定", "Varies by model", "モデル依存", "모델별 상이", "视模型而定"),
                recommendedFor = pickText(lang, "進階使用者載入微調或離線備份的 Cohere 模型", "Advanced users loading fine-tuned or local Cohere models", "微調整済み・オフライン保存モデルの読込", "미세조정/백업 모델 로드", "进阶用户加载微调或离线备份模型"),
                expertNote = pickText(lang, "資料夾需含 encoder / decoder ONNX 與 tokenizer 檔案。", "Directory must contain encoder/decoder ONNX and tokenizer files.", "encoder / decoder ONNX と tokenizer ファイルが必要です。", "폴더에 encoder/decoder ONNX와 tokenizer 파일이 있어야 합니다.", "文件夹需包含 encoder / decoder ONNX 与 tokenizer 文件。")
            )
        }
    }

    fun engineGuide(id: DesktopGuideEngineId, lang: ResolvedUiLanguage): ModelGuideSpec = when (id) {
        DesktopGuideEngineId.OPUS_MT_CT2 -> ModelGuideSpec(
            id = id.id,
            title = pickText(lang, "OPUS-MT / tc-big (CTranslate2)", "OPUS-MT / tc-big (CTranslate2)", "OPUS-MT / tc-big (CTranslate2)", "OPUS-MT / tc-big (CTranslate2)", "OPUS-MT / tc-big (CTranslate2)"),
            badge = pickText(lang, "預設極速", "Default Fast", "既定・高速", "기본 고속", "默认极速"),
            supportedMainstreamLanguages = pickText(
                lang,
                "繁／簡中文、英文、日文、韓文、法文、西班牙文、義大利文、葡萄牙文、阿拉伯文（17 組專包，含日→中／中→日單跳直譯）",
                "Chinese (ZH), EN, JA, KO, FR, ES, IT, PT, AR (17 dedicated packs incl. direct JA→ZH & ZH→JA)",
                "中国語・英語・日本語・韓国語・仏・西・伊・葡・阿（17パック、日中・中日直訳対応）",
                "중국어, 영어, 일본어, 한국어, 프랑스어, 스페인어, 이탈리아어, 포르투갈어, 아랍어 (17개 팩, 일→중/중→일 직역 포함)",
                "繁／简中文、英文、日文、韩文、法文、西班牙文、意大利文、葡萄牙文、阿拉伯文（17 组专包，含日→中/中→日单跳直译）"
            ),
            hardwarePath = "C++ INT8 (CPU • 0 MB VRAM)",
            speedRating = "★★★★★",
            qualityRating = "★★★★☆",
            memoryFootprint = "RAM ~150–450 MB (2-slot LRU)",
            recommendedFor = pickText(lang, "即時影片／直播字幕首選！延遲最低且不佔顯存", "Best default for live video/stream subtitles; lowest latency, 0 MB VRAM", "ライブ動画・配信字幕の最適解！超低遅延・VRAM 0 MB", "실시간 영상/방송 자막 1순위! 최저 지연, VRAM 0 MB", "实时视频/直播字幕首选！延迟最低且零显存占用"),
            expertNote = pickText(lang, "v3.4 新增單跳日→中專包（免經英文中轉，延遲大幅下降）並保留雙槽位常駐快取。一鍵全裝 17 組語言包即可離線覆蓋主流語系。", "v3.4 adds direct single-hop JA→ZH (skips English pivot) alongside 2-slot hot cache. One-click installs all 17 packs.", "v3.4 は直訳 JA→ZH パックを追加し英語中継を省略。全 17 パック一括導入を推奨。", "v3.4에서 직역 JA→ZH 팩이 추가되어 영어 피벗 없이 빠르게 번역합니다. 17개 일괄 설치를 권장합니다.", "v3.4 新增单跳日→中专包（免英文中转，延迟大幅降低）并保留双槽位常驻缓存。一键全装 17 组语言包。")
        )
        DesktopGuideEngineId.M2M100_CT2 -> ModelGuideSpec(
            id = id.id,
            title = "M2M100-418M (CTranslate2 INT8)",
            badge = pickText(lang, "15 語單包", "15-Lang Pack", "15言語単一", "15개 언어 단일", "15 语单包"),
            supportedMainstreamLanguages = pickText(
                lang,
                "繁／簡中文、英文、日文、韓文、法文、德文、西班牙文、義大利文、葡萄牙文、荷蘭文、波蘭文、希臘文、越南文、阿拉伯文（15 語任意直譯）",
                "Chinese (ZH), EN, JA, KO, FR, DE, ES, IT, PT, NL, PL, EL, VI, AR (direct 15×15 translation)",
                "中国語・英語・日本語・韓国語・仏・独・西・伊・葡・蘭・波・希・越・阿（15言語直接相互翻訳）",
                "중국어, 영어, 일본어, 한국어, 프랑스어, 독일어, 스페인어, 이탈리아어, 포르투갈어, 네덜란드어, 폴란드어, 그리스어, 베트남어, 아랍어 (15개 직접 번역)",
                "繁／简中文、英文、日文、韓文、法文、德文、西班牙文、意大利文、葡萄牙文、荷兰文、波兰文、希腊文、越南文、阿拉伯文（15 语任意直译）"
            ),
            hardwarePath = "C++ INT8 (CPU • 0 MB VRAM)",
            speedRating = "★★★★☆",
            qualityRating = "★★★★☆",
            memoryFootprint = "RAM ~550 MB (0 MB VRAM)",
            recommendedFor = pickText(lang, "德／荷／波／希／越語系或不想安裝多組語言包的使用者", "DE/NL/PL/EL/VI pairs or single-pack simplicity", "独・蘭・波・希・越言語や単一パック運用向け", "독일어/베트남어 등 유럽어 및 단일 팩 선호 사용자", "德／荷／波／希／越语系或偏好单包安装的用户"),
            expertNote = pickText(lang, "只需下載 1 個約 473 MB 模型即可支援全部 15 種語系直接互譯，免經英文中轉；速度略慢於 OPUS-MT。", "Single ~473 MB pack translates directly between all 15 languages without English pivoting; slightly slower than OPUS-MT.", "約 473 MB の 1 パックで 15 言語を直接翻訳可能。OPUS-MT よりやや遅めです。", "약 473 MB 단일 팩으로 15개 언어를 직접 번역하며 OPUS-MT보다 약간 느립니다.", "仅需下载 1 个约 473 MB 模型即可 15 语任意互译；速度略慢于 OPUS-MT。")
        )
        DesktopGuideEngineId.MARIAN_ONNX -> ModelGuideSpec(
            id = id.id,
            title = "MarianMT (INT8 ONNX)",
            badge = pickText(lang, "輕量神經翻譯", "Lightweight NMT", "軽量 NMT", "경량 NMT", "轻量神经翻译"),
            supportedMainstreamLanguages = pickText(
                lang,
                "繁／簡中文、英文、日文、韓文、法文、德文、西班牙文、義大利文、葡萄牙文、荷蘭文、波蘭文、希臘文、越南文、阿拉伯文（6 包涵蓋 14 語，英→韓除外）",
                "ZH, EN, JA, KO, FR, DE, ES, IT, PT, NL, PL, EL, VI, AR (6 packs; no EN→KO output)",
                "中・英・日・韓・仏・独・西・伊・葡・蘭・波・希・越・阿（6パック・英→韓除く）",
                "중/영/일/한/프/독/스/이/포/네/폴/그/베/아 (6개 팩, 영→한 제외)",
                "繁／简中文、英文、日文、韩文、法文、德文、西班牙文、意大利文、葡萄牙文、荷兰文、波兰文、希腊文、越南文、阿拉伯文（6 包涵盖 14 语）"
            ),
            hardwarePath = "ONNX Runtime INT8 (CPU • 0 MB VRAM)",
            speedRating = "★★★★☆",
            qualityRating = "★★★★☆",
            memoryFootprint = "RAM ~220–450 MB",
            recommendedFor = pickText(lang, "偏愛純 ONNX Runtime、需要德／荷／波／希／越語系之跨平台一致體驗", "Users preferring pure ONNX Runtime and DE/NL/PL/EL/VI parity with Android/iOS", "ONNX Runtime を好む方やモバイル版と訳質を揃えたい方", "ONNX Runtime 선호 및 모바일과 동일한 번역 품질 원하는 분", "偏好纯 ONNX Runtime、需要与移动版一致体验的用户"),
            expertNote = pickText(lang, "與 Android / iOS 主力離線翻譯同源（Xenova/OPUS-MT 6 層架構），支援一鍵全裝全部 6 組語言包。", "Same 6-layer architecture used across Android & iOS. Supports 1-click full install of all 6 packs.", "Android / iOS 版と同じ 6 層構造。6 パック一括導入に対応しています。", "Android / iOS 버전과 동일한 6계층 구조이며 6개 팩 일괄 설치를 지원합니다.", "与 Android / iOS 主力离线引擎同源，支持一键全装全部 6 组语言包。")
        )
        DesktopGuideEngineId.NLLB_M2M_ONNX -> ModelGuideSpec(
            id = id.id,
            title = "NLLB-200 / M2M100 (ONNX)",
            badge = pickText(lang, "廣語系涵蓋", "200 Langs", "多言語特化", "200개 언어", "广语系涵盖"),
            supportedMainstreamLanguages = pickText(
                lang,
                "NLLB-200 支援 200 語（完整涵蓋繁簡中／英／日／韓／法／德／西／義／葡／荷／波／希／越／阿／泰／印／俄等）；M2M100-418M 支援主流 15 語",
                "NLLB-200 covers 200 languages (incl. all 15 mainstream + Thai/Indonesian/Russian); M2M100 covers 15",
                "NLLB-200 は 200 言語対応（全主要言語＋タイ・尼・露等）／M2M100 は 15 言語",
                "NLLB-200: 200개 언어(태국어/인도네시아어/러시아어 포함), M2M100: 15개 언어",
                "NLLB-200 支持 200 语（含泰/印尼/俄等主流小语种）；M2M100 支持主流 15 语"
            ),
            hardwarePath = "ONNX Runtime INT8 (CPU / GPU)",
            speedRating = "★★★☆☆",
            qualityRating = "★★★★☆",
            memoryFootprint = "RAM ~0.9–1.5 GB",
            recommendedFor = pickText(lang, "冷門語言或高品質多語互譯（包含韓文輸出）", "Low-resource languages & direct multilingual translation incl. KO output", "希少言語や韓国語出力を含む高精度多言語翻訳", "소수 언어 및 한국어 출력을 포함한 다국어 번역", "小语种或包含韩文输出的高覆盖度离线翻译"),
            expertNote = pickText(lang, "參數量較大（600M），單句延遲高於 OPUS-MT，但對歐洲與東南亞罕見語系表現穩健。", "Larger 600M model with slower per-line speed than OPUS-MT, strong coverage for rare languages.", "600M パラメータのためやや重めですが、希少言語に強みがあります。", "600M 모델이라 OPUS-MT보다 느리지만 희귀 언어 커버리지가 뛰어납니다.", "参数量较大（600M），单句延迟高于 OPUS-MT，但对多语种和小语种覆盖更稳健。")
        )
        DesktopGuideEngineId.HY_MT3_GGUF -> ModelGuideSpec(
            id = id.id,
            title = "Hy-MT3 1.8B (GPU GGUF)",
            badge = pickText(lang, "語意流暢", "Fluent LLM", "自然訳・GPU", "자연스러운 GPU", "语义流畅"),
            supportedMainstreamLanguages = pickText(
                lang,
                "涵蓋 102 語（完整支援繁／簡中文、英文、日文、韓文、法文、德文、西班牙文、義大利文、葡萄牙文、越文、泰文、俄文、阿拉伯文等）",
                "102 languages (ZH-TW/CN, EN, JA, KO, FR, DE, ES, IT, PT, VI, TH, RU, AR, etc.)",
                "102言語対応（繁/簡中・英・日・韓・仏・独・西・伊・葡・越・タイ・露・阿等）",
                "102개 언어 지원 (번/간중, 영, 일, 한, 프, 독, 스, 이, 포, 베, 태, 러, 아 등)",
                "涵盖 102 语（完整支持繁／简中文、英、日、韩、法、德、西、意、葡、越、泰、俄、阿等）"
            ),
            hardwarePath = "Built-in llama-server (Vulkan / Metal GPU)",
            speedRating = "★★★☆☆",
            qualityRating = "★★★★★",
            memoryFootprint = "VRAM/RAM ~1.5–2.2 GB",
            recommendedFor = pickText(lang, "擁有 4GB+ 顯存顯卡、重視口語潤飾與上下文通順度的使用者", "4GB+ VRAM GPUs prioritizing natural phrasing and idiomatic fluency", "VRAM 4GB 以上の環境で自然な口語翻訳を重視する方", "4GB+ VRAM GPU에서 자연스러운 구어체 번역을 원하는 분", "拥有 4GB+ 显存显卡、重视口语润色与上下文通顺度的用户"),
            expertNote = pickText(lang, "免裝 Ollama！若在即時字幕感到慢，請透過下方 Benchmark 與 OPUS-MT 實測比較。", "No Ollama required. Run the benchmark below to compare real latency vs. OPUS-MT on your hardware.", "Ollama 不要！下のベンチマークで OPUS-MT と実測速度を比較できます。", "Ollama 불필요! 아래 벤치마크로 OPUS-MT와 실제 속도를 비교하세요.", "免装 Ollama！可用下方 Benchmark 与 OPUS-MT 对比实测速度。")
        )
        DesktopGuideEngineId.TRANSLATEGEMMA_GGUF -> ModelGuideSpec(
            id = id.id,
            title = "TranslateGemma 4B (GPU GGUF)",
            badge = pickText(lang, "專業長句", "Pro Quality", "高品質長文", "고품질 장문", "专业长句"),
            supportedMainstreamLanguages = pickText(
                lang,
                "涵蓋 55 種主流語言（繁／簡中文、英文、日文、韓文、法文、德文、西班牙文、義大利文、葡萄牙文、荷蘭文、波蘭文、希臘文、越文、阿拉伯文等）",
                "55 mainstream languages (ZH-TW/CN, EN, JA, KO, FR, DE, ES, IT, PT, NL, PL, EL, VI, AR, etc.)",
                "主要 55 言語（繁/簡中・英・日・韓・主要欧州言語・越・阿等）",
                "주요 55개 언어 (번/간중, 영, 일, 한, 유럽 주요 언어, 베, 아 등)",
                "涵盖 55 种主流语言（繁／简中文、英、日、韩、主要欧语、越、阿等）"
            ),
            hardwarePath = "Built-in llama-server (Vulkan / Metal GPU)",
            speedRating = "★★☆☆☆",
            qualityRating = "★★★★★",
            memoryFootprint = "VRAM/RAM ~3.0–4.2 GB",
            recommendedFor = pickText(lang, "擁有 8GB+ 顯存顯卡、影音檔案離線精翻與複雜技術演講", "8GB+ VRAM GPUs, media file transcription, and technical talks", "VRAM 8GB 以上の環境、動画ファイルの高品質翻訳向け", "8GB+ VRAM GPU, 영상 파일 고품질 번역 및 전문 강연", "拥有 8GB+ 显存显卡、视频文件离线精翻与复杂技术演讲"),
            expertNote = pickText(lang, "Google 原生翻譯架構，精準度極高但很吃 GPU 算力與顯存；即時直播建議先跑 Benchmark。", "Highest fidelity Gemma 3 translation architecture; heavy VRAM/compute use. Benchmark before live streaming.", "Google 製翻訳特化モデル。非常に高精度ですが高負荷のためライブ時は実測を推奨。", "매우 높은 정확도를 제공하나 VRAM/연산 부하가 큽니다. 실시간 사용 전 벤치마크를 권장합니다.", "Google 原生翻译架构，精准度极高但算力与显存占用大；实时场景建议先跑 Benchmark。")
        )
        DesktopGuideEngineId.GOOGLE_DIRECT -> ModelGuideSpec(
            id = id.id,
            title = pickText(lang, "Google 線上直譯", "Google Online Direct", "Google オンライン直訳", "Google 온라인 직역", "Google 在线直译"),
            badge = pickText(lang, "免下載", "Zero Install", "導入不要", "다운로드 없음", "免下载"),
            supportedMainstreamLanguages = pickText(
                lang,
                "支援超過 100 種語言（涵蓋全部主流與冷門語言，自動偵測來源語言）",
                "100+ languages (all mainstream & rare languages with auto-detection)",
                "100 言語以上対応（自動言語検出）",
                "100개 이상 언어 지원 (자동 감지)",
                "支持超过 100 种语言（自动检测来源语言）"
            ),
            hardwarePath = "Cloud HTTPS (0 MB RAM / 0 MB VRAM)",
            speedRating = "★★★★☆",
            qualityRating = "★★★★☆",
            memoryFootprint = "0 MB",
            recommendedFor = pickText(lang, "免下載馬上體驗、低配筆電或需要 100+ 冷門語言時使用", "Instant start with zero downloads or low-spec laptops", "ダウンロード不要で今すぐ試したい・低スペックPC向け", "다운로드 없이 즉시 사용하거나 저사양 PC 환경", "免下载立即体验、低配笔记本或需 100+ 语种时使用"),
            expertNote = pickText(lang, "依賴網路品質，遇限流可能短暫冷卻；長期大量看片建議搭配 OPUS-MT 全套離線包。", "Depends on network latency and rate limits; OPUS-MT offline bundle is recommended for heavy daily use.", "回線状況や制限の影響を受けるため、常時利用は OPUS-MT 推奨。", "네트워크 상태와 속도 제한에 영향을 받으므로 상시 사용 시 OPUS-MT를 권장합니다.", "依赖网络与限流策略；高频日常看视频建议搭配 OPUS-MT 全套离线包。")
        )
        DesktopGuideEngineId.APPLE_OFFLINE -> ModelGuideSpec(
            id = id.id,
            title = pickText(lang, "Apple 原生離線翻譯", "Apple Offline Translation", "Apple オフライン翻訳", "Apple 오프라인 번역", "Apple 原生离线翻译"),
            badge = "macOS 26+",
            supportedMainstreamLanguages = pickText(
                lang,
                "繁／簡中文、英文、日文、韓文、法文、德文、西班牙文、義大利文、葡萄牙文、荷蘭文、波蘭文、越南文、阿拉伯文（依系統語言包而定）",
                "ZH, EN, JA, KO, FR, DE, ES, IT, PT, NL, PL, VI, AR (requires macOS language packs)",
                "中・英・日・韓・主要欧州言語・越・阿（macOS 言語パック依存）",
                "중/영/일/한/유럽 주요 언어/베/아 (macOS 언어 팩 필요)",
                "繁／简中文、英文、日文、韩文、主要欧语、越、阿（依赖系统语言包）"
            ),
            hardwarePath = "macOS Translation Framework (ANE)",
            speedRating = "★★★★★",
            qualityRating = "★★★★☆",
            memoryFootprint = pickText(lang, "極低（系統管理）", "Minimal (OS managed)", "極小（OS 管理）", "매우 낮음 (OS 관리)", "极低（系统管理）"),
            recommendedFor = pickText(lang, "macOS 26+ Apple Silicon 使用者（省電極速免佔 App 空間）", "macOS 26+ Apple Silicon users wanting ultra-low power offline MT", "macOS 26+ の省電力・高速オフライン環境", "macOS 26+ 초저전력 오프라인 환경", "macOS 26+ Apple Silicon 省电极速离线环境"),
            expertNote = pickText(lang, "請先在「系統設定 → 一般 → 語言與地區 → 翻譯語言」下載離線包。", "Pre-download language packs in macOS System Settings → General → Language & Region.", "macOS システム設定の「翻訳言語」で事前に言語パックを取得してください。", "macOS 시스템 설정의 번역 언어에서 미리 팩을 다운로드하세요.", "请先在系统设置的翻译语言中下载离线语言包。")
        )
        DesktopGuideEngineId.EXTERNAL_QWEN_LLM -> ModelGuideSpec(
            id = id.id,
            title = pickText(lang, "外部 LLM / OpenAI 相容 API", "External LLM / OpenAI API", "外部 LLM / API", "외부 LLM / API", "外部 LLM / OpenAI 兼容 API"),
            badge = pickText(lang, "進階外接", "Advanced", "上級者向け", "고급 외장", "进阶外接"),
            supportedMainstreamLanguages = pickText(
                lang,
                "依所接模型而定（Qwen3.5 / GPT-4o 支援 100+ 語系含全部主流語系）",
                "Depends on connected model (Qwen3.5 / GPT-4o support 100+ langs)",
                "接続モデル依存（Qwen3.5 / GPT-4o は 100 言語以上対応）",
                "연결 모델별 상이 (Qwen3.5 / GPT-4o 100개+ 언어)",
                "视所接模型而定（Qwen3.5 / GPT-4o 支持 100+ 语系）"
            ),
            hardwarePath = "Ollama / LM Studio / Remote HTTPS",
            speedRating = "★★☆☆☆",
            qualityRating = "★★★★★",
            memoryFootprint = pickText(lang, "由外部服務管理", "External process", "外部プロセス", "외부 프로세스", "由外部服务管理"),
            recommendedFor = pickText(lang, "已有自架伺服器、LM Studio 或付費 API 金鑰之進階使用者", "Users with existing Ollama/LM Studio servers or API keys", "既存の Ollama / API キーをお持ちの上級者", "기존 Ollama/API 키 보유 고급 사용자", "已有自建服务、LM Studio 或 API 密钥的进阶用户"),
            expertNote = pickText(lang, "LLM 語意自然但運算消耗與首字延遲高，一般即時字幕強烈建議使用 OPUS-MT 或 Hy-MT3。", "Very accurate but compute-heavy with higher latency; OPUS-MT or Hy-MT3 are better for live captions.", "高精度ですが計算負荷が高く遅延しやすいため、ライブ字幕は OPUS-MT 推奨。", "정확도는 높지만 연산 부담과 지연이 큽니다. 실시간 자막은 OPUS-MT를 권장합니다.", "LLM 语义自然但算力消耗与延迟高，实时字幕建议优先用 OPUS-MT 或 Hy-MT3。")
        )
    }

    fun selectionTip(lang: ResolvedUiLanguage): String = pickText(
        lang,
        "💡 專業指引：翻譯模型直接決定「字幕延遲」與「譯文自然度」。即時影片／直播優先選 OPUS-MT (CT2)（極速零顯存）；缺德／荷／越語系或偏好單包選 M2M100-418M；重視口語潤飾且有獨立顯卡可試 Hy-MT3 1.8B。建議點擊下方「一鍵效能實測 (Benchmark)」依您這台電腦實測結果挑選！",
        "💡 Pro Guide: Engine choice directly controls subtitle latency and phrasing quality. Use OPUS-MT (CT2) for fastest live captions (0 MB VRAM), M2M100-418M for single-pack DE/NL/VI coverage, or Hy-MT3 1.8B on discrete GPUs for richer phrasing. Run the Benchmark below for measurements on your hardware!",
        "💡 専門ガイド：翻訳モデルによって「字幕遅延」と「自然さ」が大きく変わります。ライブ字幕は OPUS-MT (CT2) が最速（VRAM 0 MB）、単一パック重視なら M2M100-418M、GPU 環境での自然さ重視なら Hy-MT3 1.8B が最適です。下のベンチマークで実測して選択できます。",
        "💡 전문 가이드: 번역 모델에 따라 자막 지연과 자연스러움이 크게 달라집니다. 실시간 자막은 OPUS-MT(CT2, VRAM 0 MB), 단일 팩은 M2M100-418M, GPU 자연 번역은 Hy-MT3 1.8B를 권장합니다. 아래 벤치마크로 직접 측정해 선택하세요!",
        "💡 专业指引：翻译模型直接决定「字幕延迟」与「译文自然度」。实时视频/直播优先选 OPUS-MT (CT2)（极速零显存）；德/荷/越语系或偏好单包选 M2M100-418M；有独显追求润色可试 Hy-MT3 1.8B。建议运行下方「效能实测 (Benchmark)」按本机实测挑选！"
    )
}
