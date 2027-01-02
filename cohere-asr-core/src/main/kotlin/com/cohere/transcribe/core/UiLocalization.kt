package com.cohere.transcribe.core

import java.util.Locale

enum class ResolvedUiLanguage {
    ZH_TW,
    EN,
    JA,
    KO,
    ZH_CN
}

enum class AppUiLanguage(
    val code: String,
    val nativeName: String
) {
    SYSTEM("system", "System / 自動"),
    ZH_TW("zh-TW", "繁體中文 (台灣)"),
    EN("en", "English"),
    JA("ja", "日本語"),
    KO("ko", "한국어"),
    ZH_CN("zh-CN", "简体中文");

    fun resolve(systemLocale: Locale = Locale.getDefault()): ResolvedUiLanguage = when (this) {
        ZH_TW -> ResolvedUiLanguage.ZH_TW
        EN -> ResolvedUiLanguage.EN
        JA -> ResolvedUiLanguage.JA
        KO -> ResolvedUiLanguage.KO
        ZH_CN -> ResolvedUiLanguage.ZH_CN
        SYSTEM -> resolveSystemLocale(systemLocale)
    }

    companion object {
        fun fromCode(code: String): AppUiLanguage {
            val normalized = code.trim().lowercase(Locale.ROOT)
            return entries.firstOrNull { it.code.lowercase(Locale.ROOT) == normalized } ?: SYSTEM
        }

        fun resolveSystemLocale(locale: Locale = Locale.getDefault()): ResolvedUiLanguage {
            val lang = locale.language.orEmpty().lowercase(Locale.ROOT)
            val script = locale.script.orEmpty().lowercase(Locale.ROOT)
            val country = locale.country.orEmpty().uppercase(Locale.ROOT)
            return when (lang) {
                "zh" -> {
                    if (script == "hant" || country == "TW" || country == "HK" || country == "MO") {
                        ResolvedUiLanguage.ZH_TW
                    } else {
                        ResolvedUiLanguage.ZH_CN
                    }
                }
                "ja" -> ResolvedUiLanguage.JA
                "ko" -> ResolvedUiLanguage.KO
                else -> ResolvedUiLanguage.EN
            }
        }
    }
}

fun pickText(
    lang: ResolvedUiLanguage,
    zhTw: String,
    en: String,
    ja: String,
    ko: String,
    zhCn: String
): String = when (lang) {
    ResolvedUiLanguage.ZH_TW -> zhTw
    ResolvedUiLanguage.EN -> en
    ResolvedUiLanguage.JA -> ja
    ResolvedUiLanguage.KO -> ko
    ResolvedUiLanguage.ZH_CN -> zhCn
}

fun CohereLanguage.displayName(lang: ResolvedUiLanguage): String = when (this) {
    CohereLanguage.AUTO -> pickText(lang, "自動偵測", "Auto Detect", "自動検出", "자동 감지", "自动检测")
    CohereLanguage.ZH -> pickText(lang, "中文 (國語/普通話)", "Chinese (Mandarin)", "中国語", "중국어", "中文 (普通话)")
    CohereLanguage.EN -> pickText(lang, "英文", "English", "英語", "영어", "英文")
    CohereLanguage.JA -> pickText(lang, "日文", "Japanese", "日本語", "일본어", "日文")
    CohereLanguage.KO -> pickText(lang, "韓文", "Korean", "韓国語", "한국어", "韩文")
    CohereLanguage.FR -> pickText(lang, "法文", "French", "フランス語", "프랑스어", "法文")
    CohereLanguage.DE -> pickText(lang, "德文", "German", "ドイツ語", "독일어", "德文")
    CohereLanguage.ES -> pickText(lang, "西班牙文", "Spanish", "スペイン語", "스페인어", "西班牙文")
    CohereLanguage.IT -> pickText(lang, "義大利文", "Italian", "イタリア語", "이탈리아어", "意大利文")
    CohereLanguage.LA -> pickText(lang, "拉丁文（聖歌/古典）", "Latin (Chant/Classical)", "ラテン語（聖歌・古典）", "라틴어 (성가/고전)", "拉丁文（圣歌/古典）")
    CohereLanguage.PT -> pickText(lang, "葡萄牙文", "Portuguese", "ポルトガル語", "포르투갈어", "葡萄牙文")
    CohereLanguage.NL -> pickText(lang, "荷蘭文", "Dutch", "オランダ語", "네덜란드어", "荷兰文")
    CohereLanguage.PL -> pickText(lang, "波蘭文", "Polish", "ポーランド語", "폴란드어", "波兰文")
    CohereLanguage.EL -> pickText(lang, "希臘文", "Greek", "ギリシャ語", "그리스어", "希腊文")
    CohereLanguage.VI -> pickText(lang, "越南文", "Vietnamese", "ベトナム語", "베트남어", "越南文")
    CohereLanguage.AR -> pickText(lang, "阿拉伯文", "Arabic", "アラビア語", "아랍어", "阿拉伯文")
}

fun TranscriptMode.displayName(lang: ResolvedUiLanguage): String = when (this) {
    TranscriptMode.CLEAN -> pickText(lang, "精簡模式", "Clean", "整形モード", "깔끔 모드", "精简模式")
    TranscriptMode.VERBATIM -> pickText(lang, "逐字模式", "Verbatim", "逐語モード", "원문 그대로", "逐字模式")
}

object LocalizedLanguageNames {
    fun targetLanguageName(code: String, lang: ResolvedUiLanguage): String {
        val norm = code.trim().lowercase(Locale.ROOT)
        return when (norm) {
            "zh-tw", "zh-hant" -> pickText(lang, "繁體中文 (台灣)", "Traditional Chinese (TW)", "繁体字中国語 (台湾)", "번체 중국어 (대만)", "繁体中文 (台湾)")
            "zh-cn", "zh-hans" -> pickText(lang, "簡體中文", "Simplified Chinese", "簡体字中国語", "간체 중국어", "简体中文")
            "zh" -> pickText(lang, "中文", "Chinese", "中国語", "중국어", "中文")
            "en" -> pickText(lang, "英文", "English", "英語", "영어", "英文")
            "ja" -> pickText(lang, "日文", "Japanese", "日本語", "일본어", "日文")
            "ko" -> pickText(lang, "韓文", "Korean", "韓国語", "한국어", "韩文")
            "fr" -> pickText(lang, "法文", "French", "フランス語", "프랑스어", "法文")
            "de" -> pickText(lang, "德文", "German", "ドイツ語", "독일어", "德文")
            "es" -> pickText(lang, "西班牙文", "Spanish", "スペイン語", "스페인어", "西班牙文")
            "it" -> pickText(lang, "義大利文", "Italian", "イタリア語", "이탈리아어", "意大利文")
            "la" -> pickText(lang, "拉丁文（聖歌/古典）", "Latin (Chant/Classical)", "ラテン語（聖歌・古典）", "라틴어 (성가/고전)", "拉丁文（圣歌/古典）")
            "pt" -> pickText(lang, "葡萄牙文", "Portuguese", "ポルトガル語", "포르투갈어", "葡萄牙文")
            "nl" -> pickText(lang, "荷蘭文", "Dutch", "オランダ語", "네덜란드어", "荷兰文")
            "pl" -> pickText(lang, "波蘭文", "Polish", "ポーランド語", "폴란드어", "波兰文")
            "el" -> pickText(lang, "希臘文", "Greek", "ギリシャ語", "그리스어", "希腊文")
            "vi" -> pickText(lang, "越南文", "Vietnamese", "ベトナム語", "베트남어", "越南文")
            "ar" -> pickText(lang, "阿拉伯文", "Arabic", "アラビア語", "아랍어", "阿拉伯文")
            else -> code.uppercase(Locale.ROOT)
        }
    }

    fun shortName(code: String, lang: ResolvedUiLanguage): String {
        val norm = code.trim().lowercase(Locale.ROOT)
        return when (norm) {
            "zh-hant", "zh-tw" -> pickText(lang, "繁中", "ZH-TW", "繁体", "번체", "繁中")
            "zh-hans", "zh-cn" -> pickText(lang, "簡中", "ZH-CN", "簡体", "간체", "简中")
            "zh" -> pickText(lang, "中文", "ZH", "中", "중", "中文")
            "en" -> pickText(lang, "英", "EN", "英", "영", "英")
            "ja" -> pickText(lang, "日", "JA", "日", "일", "日")
            "ko" -> pickText(lang, "韓", "KO", "韓", "한", "韩")
            "fr" -> pickText(lang, "法", "FR", "仏", "프", "法")
            "de" -> pickText(lang, "德", "DE", "独", "독", "德")
            "es" -> pickText(lang, "西", "ES", "西", "스", "西")
            "it" -> pickText(lang, "義", "IT", "伊", "이", "意")
            "la" -> pickText(lang, "拉", "LA", "羅", "라", "拉")
            "pt" -> pickText(lang, "葡", "PT", "葡", "포", "葡")
            "nl" -> pickText(lang, "荷", "NL", "蘭", "네", "荷")
            "pl" -> pickText(lang, "波", "PL", "波", "폴", "波")
            "el" -> pickText(lang, "希", "EL", "希", "그", "希")
            "vi" -> pickText(lang, "越", "VI", "越", "베", "越")
            "ar" -> pickText(lang, "阿", "AR", "阿", "아", "阿")
            else -> code.uppercase(Locale.ROOT)
        }
    }

    fun pairLabel(src: String, tgt: String, lang: ResolvedUiLanguage): String {
        return "${shortName(src, lang)} → ${shortName(tgt, lang)}"
    }
}

class AppStrings(val lang: ResolvedUiLanguage) {
    private fun t(zhTw: String, en: String, ja: String, ko: String, zhCn: String): String =
        pickText(lang, zhTw, en, ja, ko, zhCn)

    // App & Window titles
    val desktopWindowTitle get() = t(
        "Cohere Transcribe 2.0 桌面版",
        "Cohere Transcribe 2.0 Desktop",
        "Cohere Transcribe 2.0 デスクトップ版",
        "Cohere Transcribe 2.0 데스크톱",
        "Cohere Transcribe 2.0 桌面版"
    )
    val androidAppTitle get() = t(
        "Cohere 翻譯",
        "Cohere Transcribe",
        "Cohere 翻訳",
        "Cohere 번역",
        "Cohere 翻译"
    )

    // Navigation Tabs
    val tabLive get() = t("即時與轉錄", "Live & Transcribe", "リアルタイム・文字起こし", "실시간 & 변환", "实时与转录")
    val tabLiveShort get() = t("翻譯", "Live", "翻訳", "번역", "翻译")
    val tabHistory get() = t("紀錄與匯出", "History & Export", "履歴・エクスポート", "기록 & 내보내기", "记录与导出")
    val tabHistoryShort get() = t("紀錄", "History", "履歴", "기록", "记录")
    val tabSettings get() = t("模型與設定", "Models & Settings", "モデル・設定", "모델 & 설정", "模型与设置")
    val tabSettingsShort get() = t("設定", "Settings", "設定", "설정", "设置")

    // Language Switcher
    val uiLanguageLabel get() = t("介面語言", "Interface Language", "表示言語", "인터페이스 언어", "界面语言")
    val uiLanguageSubtitle get() = t(
        "切換後立即套用至所有畫面與懸浮字幕視窗",
        "Applies instantly across all screens and floating captions",
        "切り替え後すぐに全画面と字幕オーバーレイへ反映されます",
        "변경 즉시 모든 화면과 플로팅 자막에 적용됩니다",
        "切换后立即应用到所有界面与悬浮字幕窗口"
    )

    // Common Actions
    val close get() = t("關閉", "Close", "閉じる", "닫기", "关闭")
    val cancel get() = t("取消", "Cancel", "キャンセル", "취소", "取消")
    val confirm get() = t("確定", "Confirm", "確認", "확인", "确定")
    val save get() = t("儲存", "Save", "保存", "저장", "保存")
    val download get() = t("下載", "Download", "ダウンロード", "다운로드", "下载")
    val resumeDownload get() = t("繼續下載", "Resume", "再開", "이어받기", "继续下载")
    val pauseDownload get() = t("暫停下載", "Pause Download", "一時停止", "일시정지", "暂停下载")
    val load get() = t("載入", "Load", "読み込み", "불러오기", "加载")
    val reload get() = t("重新載入", "Reload", "再読み込み", "다시 불러오기", "重新加载")
    val loading get() = t("載入中...", "Loading...", "読み込み中...", "불러오는 중...", "加载中...")
    val loadingShort get() = t("載入中", "Loading", "読込中", "로딩 중", "加载中")
    val unload get() = t("卸載", "Unload", "アンロード", "언로드", "卸载")
    val delete get() = t("刪除", "Delete", "削除", "삭제", "删除")
    val remove get() = t("移除", "Remove", "削除", "제거", "移除")
    val refresh get() = t("重新整理", "Refresh", "更新", "새로고침", "刷新")
    val chooseFile get() = t("選擇檔案", "Choose File", "ファイルを選択", "파일 선택", "选择文件")
    val chooseFolder get() = t("選擇資料夾", "Choose Folder", "フォルダを選択", "폴더 선택", "选择文件夹")
    val importFolder get() = t("匯入資料夾", "Import Folder", "フォルダをインポート", "폴더 가져오기", "导入文件夹")
    val copy get() = t("複製", "Copy", "コピー", "복사", "复制")
    val copied get() = t("已複製", "Copied", "コピーしました", "복사됨", "已复制")
    val copiedToClipboard get() = t("已複製至剪貼簿", "Copied to clipboard", "クリップボードにコピーしました", "클립보드에 복사됨", "已复制到剪贴板")
    val copiedOriginal get() = t("已複製原文", "Original copied", "原文をコピーしました", "원문 복사됨", "已复制原文")
    val copiedTranslation get() = t("已複製譯文", "Translation copied", "訳文をコピーしました", "번역 복사됨", "已复制译文")
    val copiedBilingual get() = t("已複製雙語句子", "Bilingual line copied", "二言語テキストをコピーしました", "이중 언어 문장 복사됨", "已复制双语文本")
    val copiedDataDir get() = t("已複製應用程式資料夾路徑", "App data folder path copied", "アプリデータフォルダのパスをコピーしました", "앱 데이터 폴더 경로 복사됨", "已复制应用数据文件夹路径")
    fun copiedLabel(label: String): String = t(
        "已複製$label",
        "Copied $label",
        "${label}をコピーしました",
        "$label 복사됨",
        "已复制$label"
    )
    val share get() = t("分享", "Share", "共有", "공유", "分享")
    val shareResultTitle get() = t("分享辨識與翻譯結果", "Share Transcript & Translation", "文字起こし・翻訳結果を共有", "인식 및 번역 결과 공유", "分享识别与翻译结果")
    val speak get() = t("朗讀", "Speak", "読み上げ", "읽어주기", "朗读")
    val retranslate get() = t("重新翻譯", "Retranslate", "再翻訳", "다시 번역", "重新翻译")
    val reset get() = t("重設", "Reset", "リセット", "초기화", "重置")
    val clear get() = t("清空", "Clear", "クリア", "비우기", "清空")
    val clearAll get() = t("全部清除", "Clear All", "すべて削除", "모두 삭제", "全部清除")
    val swapLanguages get() = t("交換語言", "Swap Languages", "言語を入れ替え", "언어 전환", "交换语言")
    val pause get() = t("暫停", "Pause", "一時停止", "일시정지", "暂停")
    val resume get() = t("繼續", "Resume", "再開", "재개", "继续")
    val inUse get() = t("使用中", "Active", "使用中", "사용 중", "使用中")
    val notLoaded get() = t("未載入", "Not Loaded", "未読込", "미로드", "未加载")
    val localModelShort get() = t("本地模型", "Local Model", "ローカル", "로컬 모델", "本地模型")

    // Modes & Capture Sources
    val modeLiveShort get() = t("即時字幕", "Live", "ライブ字幕", "실시간 자막", "实时字幕")
    val modeMicShort get() = t("麥克風", "Mic", "マイク", "마이크", "麦克风")
    val modeMediaShort get() = t("影音檔", "Media", "メディア", "미디어", "影音文件")
    val sourceAll get() = t("全部", "All", "すべて", "전체", "全部")
    val sourceSystemPill get() = t("全系統音訊內錄", "System Audio Capture", "システム音声キャプチャ", "시스템 오디오 캡처", "全系统音频内录")
    val sourceMicPill get() = t("麥克風收音", "Microphone Input", "マイク入力", "마이크 입력", "麦克风收音")
    val overlaySourceSystem get() = t("全系統", "System", "システム", "시스템", "全系统")
    val overlaySourceMic get() = t("麥克風", "Mic", "マイク", "마이크", "麦克风")

    // Live Status & Feed
    val statusStandby get() = t("待命中", "Ready", "待機中", "대기 중", "待命中")
    val statusListening get() = t("監聽中", "Listening", "監視中", "감지 중", "监听中")
    val statusListeningDots get() = t("監聽中...", "Listening...", "監視中...", "감지 중...", "监听中...")
    val statusPaused get() = t("已暫停", "Paused", "一時停止中", "일시정지됨", "已暂停")
    val statusPausedRecognition get() = t("已暫停辨識", "Recognition paused", "認識を一時停止しました", "인식 일시정지됨", "已暂停识别")
    val statusSubtitlesPaused get() = t("字幕已暫停", "Subtitles paused", "字幕は一時停止中", "자막 일시정지됨", "字幕已暂停")
    val statusStopped get() = t("已停止", "Stopped", "停止しました", "중지됨", "已停止")
    val statusStoppedLive get() = t("已停止即時字幕", "Live captions stopped", "ライブ字幕を停止しました", "실시간 자막 중지됨", "已停止实时字幕")
    val statusStartingSystem get() = t("正在啟動全系統音訊內錄...", "Starting system audio capture...", "システム音声キャプチャを開始中...", "시스템 오디오 캡처 시작 중...", "正在启动全系统音频内录...")
    val statusStartingMic get() = t("正在啟動麥克風即時收音...", "Starting microphone capture...", "マイク入力を開始中...", "마이크 입력 시작 중...", "正在启动麦克风实时收音...")
    val statusTranscribing get() = t("辨識中...", "Transcribing...", "認識中...", "인식 중...", "识别中...")
    val statusSpeechTranscribing get() = t("語音轉錄中...", "Transcribing speech...", "音声を文字起こし中...", "음성 변환 중...", "语音转录中...")
    val statusTranslating get() = t("翻譯中...", "Translating...", "翻訳中...", "번역 중...", "翻译中...")
    val statusSpeaking get() = t("語音偵測中", "Speech detected", "音声検出中", "음성 감지됨", "语音检测中")
    val statusSilence get() = t("監聽靜音中", "Silence", "無音監視中", "무음 감지 중", "监听静音中")
    val startLiveOverlay get() = t("啟動即時懸浮字幕", "Start Live Captions", "ライブ字幕を開始", "실시간 자막 시작", "启动实时悬浮字幕")
    val stopLiveOverlay get() = t("停止懸浮字幕", "Stop Captions", "字幕を停止", "자막 중지", "停止悬浮字幕")
    val startLiveSubtitles get() = t("啟動即時字幕", "Start Live Subtitles", "ライブ字幕を開始", "실시간 자막 시작", "启动实时字幕")
    val stopLiveSubtitles get() = t("停止即時字幕", "Stop Live Subtitles", "ライブ字幕を停止", "실시간 자막 중지", "停止实时字幕")
    val goToLoadModel get() = t("前往載入模型", "Load Model", "モデルを読み込む", "모델 불러오기", "前往加载模型")
    val enableOverlayPermission get() = t("開啟懸浮視窗權限", "Allow Overlay", "オーバーレイ許可", "오버레이 권한 허용", "开启悬浮窗权限")
    val allowMicPermission get() = t("允許麥克風權限", "Allow Microphone", "マイク許可", "마이크 권한 허용", "允许麦克风权限")
    val micPermissionDenied get() = t("麥克風權限已被拒絕，請至系統設定開啟。", "Microphone permission denied. Please enable it in Settings.", "マイク権限が拒否されました。システム設定で有効にしてください。", "마이크 권한이 거부되었습니다. 시스템 설정에서 허용해 주세요.", "麦克风权限已被拒绝，请在系统设置中开启。")
    val openSystemSettings get() = t("開啟系統設定", "Open Settings", "設定を開く", "설정 열기", "打开系统设置")
    val languagePackSettings get() = t("語言包設定", "Language Packs", "言語パック設定", "언어 팩 설정", "语言包设置")
    val livePreviewLabel get() = t("即時預覽", "Live Preview", "リアルタイムプレビュー", "실시간 미리보기", "实时预览")
    val liveSubtitlesLabel get() = t("即時字幕", "Live Subtitles", "ライブ字幕", "실시간 자막", "实时字幕")
    val recentSubtitlesLabel get() = t("最近字幕", "Recent Subtitles", "最近の字幕", "최근 자막", "最近字幕")
    val clearFeed get() = t("清除畫面", "Clear Feed", "表示クリア", "화면 지우기", "清除画面")
    val liveEmptyDesktop get() = t(
        "啟動即時懸浮字幕後，雙語結果會同步顯示於此與置頂字幕窗。",
        "Start live captions to stream bilingual subtitles here and in the always-on-top overlay.",
        "ライブ字幕を開始すると、ここに二言語字幕と最前面オーバーレイが同期表示されます。",
        "실시간 자막을 시작하면 이중 언어 결과가 이곳과 상단 고정 창에 동시 표시됩니다.",
        "启动实时悬浮字幕后，双语结果会同步显示于此与置顶字幕窗。"
    )
    val liveEmptyAndroidRunning get() = t(
        "播放任何 App 音訊（影片、瀏覽器、Podcast、遊戲、音樂等）即會浮現即時字幕",
        "Play audio in any app (video, browser, podcast, game, music) to see live captions.",
        "任意のアプリで音声（動画・ブラウザ・ポッドキャスト・ゲーム等）を再生すると字幕が表示されます。",
        "모든 앱(영상, 브라우저, 팟캐스트, 게임, 음악)의 오디오를 재생하면 실시간 자막이 표시됩니다.",
        "播放任何 App 音频（视频、浏览器、播客、游戏、音乐等）即会浮现实时字幕"
    )
    val liveEmptyAndroidIdle get() = t(
        "啟動後支援全系統音訊輸出（影片、瀏覽器、Podcast、社群、遊戲，含耳機與喇叭）；遇通話或 DRM 封鎖可於懸浮窗一鍵切麥克風",
        "Captures system-wide audio output (apps, video, podcasts, games via speaker or headphones). Switch to Mic in one tap for calls or DRM audio.",
        "システム全体の音声出力（動画・ブラウザ・ゲーム・イヤホン等）に対応。通話やDRM音声はフローティング窓からワンタップでマイクに切替可能。",
        "시스템 전체 오디오(영상, 브라우저, 게임, 이어폰 등)를 캡처합니다. 통화나 DRM 보호 음성은 플로팅 창에서 한 번에 마이크로 전환하세요.",
        "启动后支持全系统音频输出（视频、浏览器、播客、社交、游戏，含耳机与扬声器）；遇通话或 DRM 封锁可在悬浮窗一键切麦克风"
    )
    val drmSilenceWarningAndroid get() = t(
        "偵測到持續靜音（此 App 可能封鎖內錄或屬通話音訊），可點擊懸浮窗「全系統」標籤或提示列一鍵切至麥克風收音。",
        "Continuous silence detected (app may block capture or be a call). Tap the System pill on the overlay to switch to Microphone.",
        "無音が継続しています（DRM・通話保護の可能性）。オーバーレイの「システム」ボタンからマイクへ切替できます。",
        "지속적인 무음이 감지되었습니다(DRM 또는 통화 보호 가능). 오버레이의 '시스템' 태그를 눌러 마이크로 전환하세요.",
        "检测到持续静音（此 App 可能封锁内录或属通话音频），可点击悬浮窗「全系统」标签或提示栏一键切至麦克风收音。"
    )
    val drmOverlayWarningAndroid get() = t(
        "無內錄音訊（可能為通話／DRM 封鎖）• 點此切麥克風",
        "No internal audio (call/DRM?) • Tap for Mic",
        "内部音声なし（通話/DRM保護）• タップでマイクへ",
        "내부 오디오 없음(통화/DRM) • 탭하여 마이크 전환",
        "无内录音频（可能为通话/DRM 封锁）• 点此切麦克风"
    )
    val drmSilenceWarningMac get() = t(
        "尚未收到系統音訊（請確認 macOS 螢幕與系統音訊錄製權限，或點此切換麥克風）",
        "No system audio received (check macOS Screen & System Audio Recording permission, or click to switch to Mic).",
        "システム音声を受信できません（macOSの画面とシステムオーディオ収録権限を確認するか、クリックでマイクへ切替）。",
        "시스템 오디오가 감지되지 않습니다(macOS 화면 및 시스템 오디오 녹음 권한 확인 또는 클릭하여 마이크 전환).",
        "尚未收到系统音频（请确认 macOS 屏幕与系统音频录制权限，或点此切换麦克风）"
    )
    val drmSilenceWarningWin get() = t(
        "偵測到持續靜音（確認播放裝置或 DRM 限制，點此切換麥克風）",
        "Continuous silence detected (check playback device or DRM protection; click to switch to Mic).",
        "無音が継続しています（出力デバイスやDRM制限を確認し、クリックでマイクへ切替）。",
        "지속적인 무음이 감지되었습니다(재생 장치 또는 DRM 확인, 클릭하여 마이크 전환).",
        "检测到持续静音（请确认播放设备或 DRM 限制，点此切换麦克风）"
    )

    // Quick-Start Onboarding Card
    val quickStartTitle get() = t("快速開始設定", "Quick Setup", "クイックセットアップ", "빠른 시작 설정", "快速开始设置")
    val quickStartNeedModel get() = t(
        "1. 請先下載並載入語音辨識模型（建議 Nano 450M INT8，低延遲離線可用）。",
        "1. Download and load a speech recognition model (Nano 450M INT8 recommended for low latency).",
        "1. まず音声認識モデルをダウンロードして読み込んでください（Nano 450M INT8 推奨）。",
        "1. 먼저 음성 인식 모델을 다운로드하고 불러오세요 (저지연 Nano 450M INT8 권장).",
        "1. 请先下载并加载语音识别模型（建议 Nano 450M INT8，低延迟离线可用）。"
    )
    val quickStartNeedMarian get() = t(
        "2. 尚未下載 MarianMT 離線語言包，前往「模型與設定」下載後即可毫秒級離線翻譯。",
        "2. No MarianMT offline pack installed yet. Download one in Settings for ultra-fast offline translation.",
        "2. MarianMT オフライン言語パックが未インストールです。設定から追加すると高速オフライン翻訳が使えます。",
        "2. MarianMT 오프라인 언어 팩이 없습니다. 설정에서 다운로드하면 초고속 오프라인 번역이 가능합니다.",
        "2. 尚未下载 MarianMT 离线语言包，前往「模型与设置」下载后即可毫秒级离线翻译。"
    )
    val quickStartGoSettings get() = t("前往模型與設定", "Open Models & Settings", "モデル・設定を開く", "모델 & 설정 열기", "前往模型与设置")

    // Device Selectors (Desktop)
    val outputDeviceLabel get() = t("音訊輸出裝置：", "Output Device:", "出力デバイス:", "출력 장치:", "音频输出设备：")
    val micDeviceLabel get() = t("麥克風裝置：", "Microphone:", "マイク:", "마이크 장치:", "麦克风设备：")
    val systemDefaultDevice get() = t("系統預設裝置", "System Default", "システム既定", "시스템 기본값", "系统默认设备")
    val defaultSuffix get() = t("（預設）", " (Default)", " (既定)", " (기본)", "（默认）")
    val refreshDevices get() = t("重新整理裝置", "Refresh Devices", "デバイスを更新", "장치 새로고침", "刷新设备")

    // Media File & Bilingual Card
    val mediaPathLabel get() = t(
        "影片或音檔路徑（wav / mp4 / m4a / mp3 / mov / mkv）",
        "Video or audio file path (wav / mp4 / m4a / mp3 / mov / mkv)",
        "動画・音声ファイルパス（wav / mp4 / m4a / mp3 / mov / mkv）",
        "영상 또는 오디오 파일 경로 (wav / mp4 / m4a / mp3 / mov / mkv)",
        "视频或音频文件路径（wav / mp4 / m4a / mp3 / mov / mkv）"
    )
    val chooseMediaButton get() = t("選擇影片或音訊檔案", "Choose Video or Audio File", "動画・音声ファイルを選択", "영상/오디오 파일 선택", "选择视频或音频文件")
    val startMediaTranscribe get() = t("開始轉錄翻譯", "Transcribe & Translate", "文字起こし・翻訳開始", "변환 및 번역 시작", "开始转录翻译")
    val originalTranscript get() = t("原文轉錄", "Original Transcript", "原文文字起こし", "원문 기록", "原文转录")
    val originalLabel get() = t("原文", "Original", "原文", "원문", "原文")
    val translationResult get() = t("翻譯結果", "Translation", "翻訳結果", "번역 결과", "翻译结果")
    val translationLabel get() = t("譯文", "Translation", "訳文", "번역", "译文")
    val notTranscribedYet get() = t("尚未轉錄", "No transcript yet", "まだ文字起こしされていません", "아직 변환되지 않음", "尚未转录")
    val notTranslatedYet get() = t("尚未翻譯", "No translation yet", "まだ翻訳されていません", "아직 번역되지 않음", "尚未翻译")
    val micPlaceholderActive get() = t("請直接說話...", "Speak now...", "お話しください...", "말씀하세요...", "请直接说话...")
    val micPlaceholderIdle get() = t("點擊下方麥克風開始辨識", "Tap the microphone below to start", "下のマイクボタンで開始", "아래 마이크를 눌러 시작", "点击下方麦克风开始识别")
    val mediaPlaceholderActive get() = t("正在抽取音軌...", "Extracting audio track...", "音声トラックを抽出中...", "오디오 트랙 추출 중...", "正在提取音轨...")
    val mediaPlaceholderIdle get() = t("選擇影片或音訊檔案開始辨識", "Choose a video or audio file to transcribe", "動画または音声ファイルを選択", "영상 또는 오디오 파일을 선택하세요", "选择视频或音频文件开始识别")
    val translationPlaceholderActive get() = t("翻譯結果將顯示於此", "Translation will appear here", "翻訳結果がここに表示されます", "번역 결과가 여기에 표시됩니다", "翻译结果将显示于此")
    val translationDisabled get() = t("已關閉自動翻譯", "Auto-translate is off", "自動翻訳はオフです", "자동 번역이 꺼져 있음", "已关闭自动翻译")
    val continuousVad get() = t("連續 VAD", "Continuous VAD", "連続 VAD", "연속 VAD", "连续 VAD")
    val startRecording get() = t("開始錄音", "Start Recording", "録音開始", "녹음 시작", "开始录音")
    val stopRecording get() = t("停止錄音", "Stop Recording", "録音停止", "녹음 중지", "停止录音")
    val pleaseLoadModelFirst get() = t("請先下載或載入 Cohere Transcribe 2.0 模型", "Please download or load a Cohere Transcribe 2.0 model first", "先に Cohere Transcribe 2.0 モデルを読み込んでください", "먼저 Cohere Transcribe 2.0 모델을 다운로드/로드하세요", "请先下载或加载 Cohere Transcribe 2.0 模型")
    fun fileNotFound(path: String): String = t("找不到檔案：$path", "File not found: $path", "ファイルが見つかりません: $path", "파일을 찾을 수 없음: $path", "找不到文件：$path")
    fun decodingAudio(name: String): String = t("正在解碼音軌：$name...", "Decoding audio: $name...", "音声をデコード中: $name...", "오디오 디코딩 중: $name...", "正在解码音轨：$name...")
    fun recognizingWithBackend(backend: String): String = t("辨識中（$backend）...", "Transcribing ($backend)...", "認識中 ($backend)...", "인식 중 ($backend)...", "识别中（$backend）...")
    fun doneTotalRtf(total: String, rtf: String): String = t("完成 • 總耗時 $total • RTF $rtf", "Done • Total $total • RTF $rtf", "完了 • 合計 $total • RTF $rtf", "완료 • 총 $total • RTF $rtf", "完成 • 总耗时 $total • RTF $rtf")
    fun processFailed(msg: String?): String = t("處理失敗：${msg.orEmpty()}", "Failed: ${msg.orEmpty()}", "処理失敗: ${msg.orEmpty()}", "처리 실패: ${msg.orEmpty()}", "处理失败：${msg.orEmpty()}")

    // Overlay Chrome (Desktop & Android)
    val overlayUnlockClickThrough get() = t("解除穿透鎖定", "Unlock Click-Through", "クリック透過を解除", "클릭 통과 해제", "解除穿透锁定")
    val overlayLock get() = t("鎖", "L", "錠", "잠", "锁")
    val overlayPass get() = t("穿", "P", "透", "통", "穿")
    val overlayOrig get() = t("原", "O", "原", "원", "原")
    val overlayOrigOn get() = t("原•", "O•", "原•", "원•", "原•")
    val overlayFontSize get() = t("字", "A", "字", "가", "字")

    // Latency Metrics
    val metricTotal get() = t("總延遲", "Total", "合計遅延", "총 지연", "总延迟")
    val metricTotalShort get() = t("總", "Tot", "計", "총", "总")
    val metricTtft get() = t("首字", "TTFT", "初語", "첫 토큰", "首字")
    val metricTranslate get() = t("翻譯", "Trans", "翻訳", "번역", "翻译")
    val metricTranslateShort get() = t("譯", "Tr", "訳", "번", "译")
    val metricDecode get() = t("解碼", "Decode", "デコード", "디코드", "解码")
    val metricQueue get() = t("佇列", "Queue", "キュー", "큐", "队列")
    val metricLatency get() = t("延遲", "Latency", "遅延", "지연", "延迟")
    val metricAvg get() = t("平均", "Avg", "平均", "평균", "平均")
    val metricNoData get() = t("尚無量測", "No data", "データなし", "측정 없음", "暂无测量")
    val metricNoRecord get() = t("尚無紀錄", "No samples", "記録なし", "기록 없음", "暂无记录")
    val metricExpandHint get() = t("延遲監測 • 點擊展開三模式明細", "Latency • Tap to expand breakdown", "遅延モニター • タップで詳細表示", "지연 모니터 • 탭하여 세부정보 보기", "延迟监测 • 点击展开三模式明细")
    val metricExpandDesc get() = t("展開延遲明細", "Expand latency details", "遅延詳細を展開", "지연 세부정보 펼치기", "展开延迟明细")
    val metricCollapseDesc get() = t("收合延遲明細", "Collapse latency details", "遅延詳細を閉じる", "지연 세부정보 접기", "收合延迟明细")
    val metricResetStats get() = t("重設統計", "Reset Stats", "統計をリセット", "통계 초기화", "重置统计")
    fun metricProcessing(elapsed: String): String = t("處理中 $elapsed", "Processing $elapsed", "処理中 $elapsed", "처리 중 $elapsed", "处理中 $elapsed")
    fun metricProcessingTtft(elapsed: String, ttft: String): String = t("處理中 $elapsed • 首字 $ttft", "Processing $elapsed • TTFT $ttft", "処理中 $elapsed • 初語 $ttft", "처리 중 $elapsed • TTFT $ttft", "处理中 $elapsed • 首字 $ttft")
    fun metricDecodingElapsed(elapsed: String): String = t("解碼抽音中 $elapsed", "Decoding $elapsed", "デコード中 $elapsed", "디코딩 중 $elapsed", "解码抽音中 $elapsed")
    fun metricChunkProgress(cur: Int, total: Int, elapsed: String): String = t("分段 $cur/$total • $elapsed", "Chunk $cur/$total • $elapsed", "チャンク $cur/$total • $elapsed", "청크 $cur/$total • $elapsed", "分段 $cur/$total • $elapsed")
    fun sampleCount(n: Int): String = t("$n 次", "$n runs", "${n}回", "${n}회", "$n 次")
    fun audioLengthLabel(sec: Double): String = t("音長 %.1fs", "Audio %.1fs", "音声長 %.1fs", "길이 %.1fs", "时长 %.1fs").format(sec)

    // History & Export
    val historyEmpty get() = t("目前尚無辨識與翻譯紀錄", "No transcript history yet", "文字起こし履歴はまだありません", "아직 인식 및 번역 기록이 없습니다", "目前暂无识别与翻译记录")
    val historySearchPrompt get() = t("搜尋原文或譯文...", "Search transcripts or translations...", "原文・訳文を検索...", "원문 또는 번역 검색...", "搜索原文或译文...")
    fun historyCount(n: Int): String = t("共 $n 筆紀錄", "$n records", "${n}件の履歴", "총 ${n}개 기록", "共 $n 条记录")
    val historyRecordContent get() = t("紀錄內容", "record", "履歴内容", "기록 내용", "记录内容")
    val exportSrt get() = t("匯出 .srt", "Export .srt", ".srt 出力", ".srt 내보내기", "导出 .srt")
    val exportTxt get() = t("匯出 .txt", "Export .txt", ".txt 出力", ".txt 내보내기", "导出 .txt")
    val noExportRecords get() = t("目前沒有可匯出的紀錄", "No records to export", "エクスポートする履歴がありません", "내보낼 기록이 없습니다", "目前没有可导出的记录")
    fun exportedTo(path: String): String = t("已匯出：$path", "Exported: $path", "エクスポート完了: $path", "내보냄: $path", "已导出：$path")
    val clearHistoryDialogTitle get() = t("確認清除全部紀錄？", "Clear all history?", "すべての履歴を削除しますか？", "모든 기록을 삭제할까요?", "确认清除全部记录？")
    val clearHistoryDialogBody get() = t(
        "此動作會永久移除所有辨識與翻譯歷史紀錄，無法復原。",
        "This permanently deletes all transcription and translation records and cannot be undone.",
        "すべての文字起こし・翻訳履歴が完全に削除され、元に戻せません。",
        "모든 인식 및 번역 기록이 영구적으로 삭제되며 되돌릴 수 없습니다.",
        "此操作将永久删除所有识别与翻译历史记录，无法恢复。"
    )

    // Dialog titles (Desktop)
    val dialogPickMedia get() = t("選擇影片或音訊檔案", "Select Video or Audio File", "動画・音声ファイルを選択", "영상 또는 오디오 파일 선택", "选择视频或音频文件")
    val dialogPickModelDir get() = t("選擇 Cohere Transcribe 2.0 ONNX 模型資料夾", "Select Cohere Transcribe 2.0 ONNX Model Folder", "Cohere Transcribe 2.0 ONNX モデルフォルダを選択", "Cohere Transcribe 2.0 ONNX 모델 폴더 선택", "选择 Cohere Transcribe 2.0 ONNX 模型文件夹")
    val dialogExportSubtitle get() = t("匯出字幕檔", "Export Subtitles", "字幕ファイルを保存", "자막 파일 내보내기", "导出字幕文件")

    // Left Rail / Status Pills
    val statusSpeechLoading get() = t("語音模型載入中...", "Loading speech model...", "音声モデル読込中...", "음성 모델 로딩 중...", "语音模型加载中...")
    val statusSpeechReady get() = t("● 語音辨識已就緒", "● Speech model ready", "● 音声認識 準備完了", "● 음성 인식 준비됨", "● 语音识别已就绪")
    val statusSpeechMissing get() = t("○ 尚未載入語音模型", "○ No speech model loaded", "○ 音声モデル未読込", "○ 음성 모델 미로드", "○ 尚未加载语音模型")
    val tapToDownloadLoad get() = t("點此下載／載入", "Click to download / load", "クリックして取得/読込", "클릭하여 다운로드/로드", "点击下载／加载")
    val statusAutoTxOff get() = t("○ 自動翻譯已關閉", "○ Auto-translate off", "○ 自動翻訳オフ", "○ 자동 번역 꺼짐", "○ 自动翻译已关闭")
    val statusLocalMtLoading get() = t("本機翻譯載入中...", "Loading local translator...", "ローカル翻訳読込中...", "로컬 번역 로딩 중...", "本地翻译加载中...")
    fun statusMarianPacks(n: Int): String = t("● MarianMT ($n 語言包)", "● MarianMT ($n packs)", "● MarianMT (${n}パック)", "● MarianMT (${n}개 팩)", "● MarianMT ($n 语言包)")
    val statusNeedMarian get() = t("○ 請下載 MarianMT 語言包", "○ Download MarianMT pack", "○ MarianMT パックを取得", "○ MarianMT 팩 다운로드 필요", "○ 请下载 MarianMT 语言包")
    val statusNeedNllb get() = t("○ 請下載 NLLB/M2M100", "○ Download NLLB/M2M100", "○ NLLB/M2M100 を取得", "○ NLLB/M2M100 다운로드 필요", "○ 请下载 NLLB/M2M100")
    val statusHybridMarian get() = t("● 智慧直譯 + MarianMT 備援", "● Hybrid + MarianMT backup", "● ハイブリッド + MarianMT", "● 하이브리드 + MarianMT 백업", "● 智能直译 + MarianMT 备用")
    val statusHybridNllb get() = t("● 智慧直譯 + NLLB 備援", "● Hybrid + NLLB backup", "● ハイブリッド + NLLB", "● 하이브리드 + NLLB 백업", "● 智能直译 + NLLB 备用")
    val dataPathLabel get() = t("資料路徑：", "Data Folder:", "データ保存先:", "데이터 경로:", "数据路径：")

    // Settings Sections
    val sectionSpeechModels get() = t("Cohere Transcribe 2.0 語音辨識模型管理", "Cohere Transcribe 2.0 Speech Models", "Cohere Transcribe 2.0 音声認識モデル", "Cohere Transcribe 2.0 음성 인식 모델", "Cohere Transcribe 2.0 语音识别模型管理")
    val sectionSpeechModelsShort get() = t("語音模型", "Speech Models", "音声モデル", "음성 모델", "语音模型")
    val sectionRecognitionTranslation get() = t("辨識與翻譯", "Recognition & Translation", "認識・翻訳", "인식 및 번역", "识别与翻译")
    val sectionTranslationEngine get() = t(
        "翻譯引擎設定（預設 OPUS-MT 極速離線 • 支援多引擎切換）",
        "Translation Engine (OPUS-MT Fast Offline Default)",
        "翻訳エンジン設定（OPUS-MT 高速オフライン標準）",
        "번역 엔진 설정 (OPUS-MT 고속 오프라인 기본)",
        "翻译引擎设置（默认 OPUS-MT 极速离线 • 支持多引擎切换）"
    )
    val autoTranslateLabel get() = t("自動翻譯", "Auto Translate", "自動翻訳", "자동 번역", "自动翻译")
    val convertTraditionalDesktop get() = t(
        "繁體中文自動套用台灣慣用詞（OpenCC，不影響日文）",
        "Convert Chinese output to Taiwan Traditional (OpenCC, safe for Japanese)",
        "中国語出力を台湾繁体字に変換（OpenCC・日本語は保持）",
        "중국어 출력을 대만 번체로 변환 (OpenCC, 일본어 영향 없음)",
        "繁体中文自动套用台湾惯用词（OpenCC，不影响日文）"
    )
    val convertTraditionalShort get() = t(
        "中文轉台灣繁體（OpenCC）",
        "Chinese to Traditional (OpenCC)",
        "中国語→台湾繁体字（OpenCC）",
        "중국어 대만 번체 변환 (OpenCC)",
        "中文转台湾繁体（OpenCC）"
    )
    val transcriptOutputMode get() = t("辨識輸出模式", "Transcript Style", "文字起こしスタイル", "전사 출력 모드", "识别输出模式")
    val modeCleanChip get() = t("精簡", "Clean", "整形", "깔끔", "精简")
    val modeVerbatimChip get() = t("逐字", "Verbatim", "逐語", "원문", "逐字")
    val translatorEngineLabel get() = t("翻譯引擎：", "Engine:", "エンジン:", "번역 엔진:", "翻译引擎：")
    val testTranslation get() = t("測試翻譯", "Test", "テスト翻訳", "번역 테스트", "测试翻译")
    val testingTranslation get() = t("測試中...", "Testing...", "テスト中...", "테스트 중...", "测试中...")
    val marianReadyBannerPrefix get() = t(
        "● 主力極速離線運作中：已安裝",
        "● Primary offline engine active:",
        "● メイン高速オフライン翻訳が有効:",
        "● 기본 초고속 오프라인 엔진 활성:",
        "● 主力极速离线运行中：已安装"
    )
    val marianReadyBannerSuffix get() = t(
        "個 MarianMT INT8 語言包（6 層輕量神經網路，毫秒級出字、免網路且支援即時預覽翻譯）。",
        "MarianMT INT8 pack(s) installed (6-layer neural MT, sub-100ms offline with live interim captions).",
        "個の MarianMT INT8 パック（6層軽量モデル・完全オフライン・即時プレビュー対応）。",
        "개 MarianMT INT8 팩 설치됨 (6계층 경량 신경망, 오프라인 즉시 번역 및 미리보기 지원).",
        "个 MarianMT INT8 语言包（6 层轻量神经网络，毫秒级出字、免网络且支持实时预览翻译）。"
    )
    val marianMissingBanner get() = t(
        "⚠ 尚未下載 MarianMT 語言包，請在下方先下載「英文 → 中文」與「中文 → 英文」（各約 114 MB）。",
        "⚠ No MarianMT pack installed yet. Download EN → ZH and ZH → EN below (~114 MB each).",
        "⚠ MarianMT 言語パックが未取得です。下で「英→中」「中→英」（各約114 MB）を取得してください。",
        "⚠ MarianMT 팩이 없습니다. 아래에서 EN→ZH 및 ZH→EN(각 약 114 MB)을 다운로드하세요.",
        "⚠ 尚未下载 MarianMT 语言包，请在下方先下载「英文 → 中文」与「中文 → 英文」（各约 114 MB）。"
    )
    val marianSectionTitle get() = t(
        "MarianMT 極速離線翻譯（主力推薦 • 6 層 INT8 ONNX、約 110 MB／包、免網路）",
        "MarianMT Fast Offline Translation (Primary • 6-layer INT8 ONNX, ~110 MB/pack)",
        "MarianMT 高速オフライン翻訳（推奨 • 6層 INT8 ONNX、約110 MB/パック）",
        "MarianMT 초고속 오프라인 번역 (기본 권장 • 6계층 INT8 ONNX, 약 110 MB/팩)",
        "MarianMT 极速离线翻译（主力推荐 • 6 层 INT8 ONNX、约 110 MB/包、免网络）"
    )
    val marianInstalledReady get() = t("● 已安裝就緒（自動常駐熱快取）", "● Ready (warm cache)", "● 準備完了（キャッシュ済）", "● 설치 완료 (캐시됨)", "● 已安装就绪（自动常驻热缓存）")
    val marianAndroidDesc get() = t(
        "主力離線引擎：Mozilla Firefox Translations（MarianMT / Bergamot）原生 ARM64 I8MM 引擎，僅 21–55 MB／語向、極速省電、支援經英文中轉（如日 → 英 → 繁中）。點選可預先下載或移除：",
        "Primary offline engine: Mozilla Firefox Translations (MarianMT / Bergamot) native ARM64 I8MM, only 21–55 MB per pair with English pivoting (e.g. JA → EN → ZH-TW). Tap to download or remove:",
        "メインオフライン翻訳: Mozilla Firefox Translations（MarianMT / Bergamot）ARM64 ネイティブ、各 21–55 MB、英語経由の中継翻訳に対応。タップで取得・削除:",
        "기본 오프라인 엔진: Mozilla Firefox Translations (MarianMT / Bergamot) 네이티브 ARM64, 언어쌍당 21–55 MB, 영어 피벗 번역 지원. 탭하여 다운로드/삭제:",
        "主力离线引擎：Mozilla Firefox Translations（MarianMT / Bergamot）原生 ARM64 I8MM 引擎，仅 21–55 MB/语向、极速省电、支持经英文中转（如日 → 英 → 繁中）。点击可预先下载或移除："
    )
    val hybridAndroidDesc get() = t(
        "優先使用 Google 線上直譯；斷網或受限時自動切換至 MarianMT / Bergamot 離線神經翻譯（下方可預先下載離線備援語言包）：",
        "Uses Google Direct online first, automatically falling back to offline MarianMT / Bergamot when offline or rate-limited:",
        "Google オンライン直訳を優先し、オフライン時や制限時は自動で MarianMT / Bergamot へ切り替えます:",
        "Google 온라인 직역을 우선 사용하며, 오프라인 또는 제한 시 MarianMT / Bergamot으로 자동 전환됩니다:",
        "优先使用 Google 在线直译；断网或受限时自动切换至 MarianMT / Bergamot 离线神经翻译（下方可预先下载离线备用语言包）："
    )
    val testMarianBtn get() = t("測試 MarianMT / Bergamot 離線翻譯", "Test MarianMT / Bergamot", "MarianMT / Bergamot をテスト", "MarianMT / Bergamot 테스트", "测试 MarianMT / Bergamot 离线翻译")
    val testingOrDownloading get() = t("測試／下載中...", "Testing / Downloading...", "テスト・取得中...", "테스트 / 다운로드 중...", "测试／下载中...")
    val qwenWarningDesktop get() = t(
        "⚠ 效能與運算資源提醒：Qwen3.5 LLM 翻譯語意最自然、準確度最高，但推論非常消耗 CPU / GPU 算力與記憶體，筆電使用時風扇噪音與耗電明顯高於 MarianMT。日常極速字幕優先推薦 MarianMT，追求高精度譯文再切換本機 Qwen3.5。",
        "⚠ Resource Notice: Qwen3.5 LLM delivers the highest accuracy and natural fluency, but uses heavy CPU/GPU & RAM (higher fan noise and battery drain). Use MarianMT for everyday low-latency captions and switch to Qwen3.5 when top accuracy matters.",
        "⚠ リソース注意: Qwen3.5 LLM は最も高精度・自然ですが、CPU/GPU とメモリを大きく消費します。日常の低遅延字幕は MarianMT、最高精度が必要な時のみ Qwen3.5 をおすすめします。",
        "⚠ 리소스 알림: Qwen3.5 LLM은 정확도가 가장 높지만 CPU/GPU 및 메모리를 많이 소모합니다. 일상적인 저지연 자막에는 MarianMT를, 최고 정확도가 필요할 때 Qwen3.5를 사용하세요.",
        "⚠ 性能与算力提醒：Qwen3.5 LLM 翻译语义最自然、准确度最高，但推理非常消耗 CPU / GPU 算力与内存，笔记本使用时风扇噪音与耗电明显高于 MarianMT。日常极速字幕优先推荐 MarianMT，追求高精度译文再切换本地 Qwen3.5。"
    )
    val qwenWarningAndroid get() = t(
        "⚠ 效能與耗電提醒：Qwen3.5（0.8B / 2B）的上下文理解與翻譯準確度明顯高於傳統翻譯，但非常吃 CPU 算力、記憶體與電量，容易增加延遲與發熱。日常即時看片字幕建議優先使用上方的 MarianMT / Bergamot。",
        "⚠ Performance Notice: Qwen3.5 (0.8B / 2B) achieves higher accuracy than classic MT, but is very compute/battery intensive and may warm the device. MarianMT / Bergamot is recommended for daily live captions.",
        "⚠ 性能・電力注意: Qwen3.5（0.8B / 2B）は高精度ですが CPU・メモリ・電力を多く消費し発熱しやすくなります。日常のリアルタイム字幕は MarianMT / Bergamot を推奨します。",
        "⚠ 성능 및 배터리 알림: Qwen3.5 (0.8B / 2B)는 정확도가 높지만 CPU·메모리·배터리를 많이 소모하며 발열이 생길 수 있습니다. 일상 실시간 자막은 MarianMT / Bergamot을 권장합니다.",
        "⚠ 性能与耗电提醒：Qwen3.5（0.8B / 2B）的上下文理解与翻译准确度明显高于传统翻译，但非常吃 CPU 算力、内存与电量，容易增加延迟与发热。日常实时看片字幕建议优先使用上方的 MarianMT / Bergamot。"
    )
    val qwenSectionTitleAndroid get() = t(
        "本機 Qwen LLM 離線翻譯（高準確度・很吃運算資源）",
        "On-Device Qwen LLM (High Accuracy • Heavy Compute)",
        "ローカル Qwen LLM オフライン翻訳（高精度・高負荷）",
        "온디바이스 Qwen LLM 오프라인 번역 (고정밀 • 높은 연산량)",
        "本地 Qwen LLM 离线翻译（高准确度・很吃运算资源）"
    )
    val qwenRecommendedPair get() = t("精選 2 款 Qwen 推薦：", "Recommended Qwen models:", "おすすめ Qwen 2機種:", "추천 Qwen 모델 2종:", "精选 2 款 Qwen 推荐：")
    val llmNotScanned get() = t("尚未掃描本機 LLM 服務", "Local LLM services not scanned yet", "ローカルLLM未スキャン", "로컬 LLM 미검색", "尚未扫描本地 LLM 服务")
    val llmDetectBtn get() = t("自動偵測 Ollama / LM Studio", "Detect Ollama / LM Studio", "Ollama / LM Studio を自動検出", "Ollama / LM Studio 자동 감지", "自动检测 Ollama / LM Studio")
    val llmDetecting get() = t("偵測中...", "Scanning...", "検出中...", "감지 중...", "检测中...")
    val llmDetectedModels get() = t("已偵測本機模型：", "Detected local models:", "検出されたモデル:", "감지된 로컬 모델:", "已检测到本地模型：")
    val llmSelectInstalled get() = t("點此一鍵選擇已安裝模型", "Pick an installed model", "インストール済みモデルを選択", "설치된 모델 선택", "点击一键选择已安装模型")
    val llmEndpointLabel get() = t("本機 Endpoint URL", "Local Endpoint URL", "ローカル Endpoint URL", "로컬 Endpoint URL", "本地 Endpoint URL")
    val llmModelLabel get() = t("本機模型名稱（建議 qwen3.5:0.8b 或 qwen3.5:2b）", "Model name (e.g. qwen3.5:0.8b / qwen3.5:2b)", "モデル名（推奨 qwen3.5:0.8b / qwen3.5:2b）", "모델명 (권장 qwen3.5:0.8b / qwen3.5:2b)", "本地模型名称（建议 qwen3.5:0.8b 或 qwen3.5:2b）")
    val appleOfflineDescMac get() = t(
        "使用 macOS 原生離線翻譯框架（若系統版本不支援，將自動回退至 MarianMT 或線上直譯）。",
        "Uses macOS native offline Translation framework (falls back to MarianMT or online Google Direct if unavailable).",
        "macOS ネイティブのオフライン翻訳を使用（非対応時は自動で MarianMT / オンラインへ切替）。",
        "macOS 기본 오프라인 번역 사용(미지원 시 MarianMT 또는 온라인 직역으로 자동 전환).",
        "使用 macOS 原生离线翻译框架（若系统版本不支持，将自动回退至 MarianMT 或在线直译）。"
    )
    val nllbSectionTitle get() = t(
        "進階選用：NLLB-200 / M2M100 全 15 語單包模型（含韓文輸出 • 較佔空間）",
        "Optional: NLLB-200 / M2M100 All-15-Language Single Pack (incl. Korean output)",
        "オプション: NLLB-200 / M2M100 全15言語パック（韓国語出力対応）",
        "선택 사항: NLLB-200 / M2M100 15개 언어 단일 팩 (한국어 출력 포함)",
        "进阶选用：NLLB-200 / M2M100 全 15 语单包模型（含韩文输出 • 较占空间）"
    )
    val apiEndpointLabel get() = t("API Endpoint（OpenAI 相容 /v1/chat/completions）", "API Endpoint (OpenAI-compatible /v1/chat/completions)", "API Endpoint（OpenAI 互換）", "API Endpoint (OpenAI 호환)", "API Endpoint（OpenAI 兼容 /v1/chat/completions）")
    val apiModelLabel get() = t("模型名稱", "Model Name", "モデル名", "모델명", "模型名称")
    val apiKeyLabel get() = t("API Key（本機服務可留空）", "API Key (optional for local servers)", "API Key（ローカルは空欄可）", "API Key (로컬은 비워두기 가능)", "API Key（本地服务可留空）")
    val saveApiConfig get() = t("儲存 API 設定", "Save API Settings", "API設定を保存", "API 설정 저장", "保存 API 设置")

    // Inference & Hardware
    val sectionInference get() = t("推論與硬體加速", "Inference & Acceleration", "推論・ハードウェア加速", "추론 및 하드웨어 가속", "推理与硬件加速")
    val executionBackendLabel get() = t("執行後端：", "Backend:", "バックエンド:", "실행 백엔드:", "执行后端：")
    val transcriptStyleLabel get() = t("轉錄風格：", "Style:", "スタイル:", "전사 스타일:", "转录风格：")
    fun cpuThreadsLabel(n: Int): String = t("CPU 執行緒數：$n", "CPU Threads: $n", "CPU スレッド数: $n", "CPU 스레드 수: $n", "CPU 线程数：$n")
    val applyThreadsReload get() = t("套用執行緒數並重載模型", "Apply Threads & Reload Model", "スレッド数を適用して再読込", "스레드 적용 및 모델 다시 불러오기", "应用线程数并重载模型")
    val cpuAllowSpinningTitle get() = t("CPU 積極喚醒（Allow Spinning）", "CPU Allow Spinning", "CPU スピンウェイト許可", "CPU 적극 대기 (Allow Spinning)", "CPU 积极唤醒（Allow Spinning）")
    val cpuAllowSpinningDesc get() = t(
        "預設關：開啟可再降低解碼延遲，但會增加耗電與發熱",
        "Default OFF: lowers decode latency slightly at the cost of power and heat.",
        "既定オフ: 遅延をわずかに短縮しますが、消費電力と発熱が増えます。",
        "기본 꺼짐: 지연을 소폭 줄이지만 배터리 소모와 발열이 증가합니다.",
        "默认关：开启可再降低解码延迟，但会增加耗电与发热"
    )

    // VAD & Anti-Rewrite Settings
    val sectionVadDesktop get() = t("即時字幕延遲與 VAD 設定（預設最低延遲）", "Live Caption Latency & Silero VAD (Low Latency Default)", "ライブ字幕遅延・VAD設定（低遅延既定）", "실시간 자막 지연 및 VAD 설정 (저지연 기본)", "实时字幕延迟与 VAD 设置（默认最低延迟）")
    val sectionVadAndroid get() = t("即時字幕延遲與防誤判開關", "Live Latency & Anti-Rewrite Switches", "遅延・誤判定防止スイッチ", "실시간 지연 및 오판 방지 스위치", "实时字幕延迟与防误判开关")
    val splitSpeedPreset get() = t("斷句速度預設", "Segmentation Preset", "区切り速度プリセット", "문장 분할 프리셋", "断句速度预设")
    val presetUltraFast get() = t("極速字幕", "Ultra Fast", "超高速", "초고속", "极速字幕")
    val presetBalanced get() = t("均衡（預設）", "Balanced (Default)", "バランス（既定）", "균형 (기본)", "均衡（默认）")
    val presetStable get() = t("長句穩定", "Long Sentence", "長文安定", "긴 문장 안정", "长句稳定")
    val liveInterimTitle get() = t("即時翻譯預覽（講話中即顯示）", "Live Interim Preview (while speaking)", "リアルタイム途中翻訳プレビュー", "말하는 중 실시간 미리보기 번역", "实时翻译预览（说话中即显示）")
    val liveInterimDesc get() = t(
        "預設開：每 1 秒即時更新翻譯，延遲最低；關閉可避免句子改寫",
        "Default ON: updates live captions every ~1s for minimal latency.",
        "既定オン: 約1秒ごとに途中翻訳を更新し遅延を最小化します。",
        "기본 켜짐: 약 1초마다 실시간 번역으로 지연을 최소화합니다.",
        "默认开：每 1 秒实时更新翻译，延迟最低；关闭可避免句子改写"
    )
    val advancedFiltersNote get() = t(
        "進階過濾選項（全部預設關閉，避免增加延遲或誤改句子）",
        "Optional filters (all OFF by default for minimal latency)",
        "高度なフィルタ（遅延増加防止のため既定すべてオフ）",
        "고급 필터 (지연 방지를 위해 모두 기본 꺼짐)",
        "进阶过滤选项（全部默认关闭，避免增加延迟或误改句子）"
    )
    val stickyAutoTitle get() = t("黏著自動語言鎖定（Sticky AUTO）", "Sticky Auto Language Lock", "自動言語検出の固定（Sticky AUTO）", "자동 언어 고정 (Sticky AUTO)", "粘性自动语言锁定（Sticky AUTO）")
    val stickyAutoDesc get() = t("預設關：關閉可避免自動辨識鎖錯語言或雙語影片異常", "Default OFF: avoids mis-locking bilingual videos.", "既定オフ: 二言語動画での誤固定を防ぎます。", "기본 꺼짐: 이중 언어 영상에서 잘못 고정되는 것을 방지.", "默认关：关闭可避免自动识别锁错语言或双语视频异常")
    val repGuardTitle get() = t("解碼重複詞防護（Repetition Guard）", "Decoder Repetition Guard", "繰り返しループ防止（Repetition Guard）", "반복 루프 방지 (Repetition Guard)", "解码重复词防护（Repetition Guard）")
    val repGuardDesc get() = t("預設關：關閉時輸出原始 Cohere 解碼結果不截斷", "Default OFF: preserves raw decoder output without trimming.", "既定オフ: 元のデコード結果をトリムせず出力します。", "기본 꺼짐: 원본 디코딩 결과를 그대로 출력.", "默认关：关闭时输出原始 Cohere 解码结果不截断")
    val sanitizerTitle get() = t("轉錄幻覺清洗（Transcript Sanitizer）", "Transcript Sanitizer", "ノイズ・記号フィルタ", "노이즈/기호 정리 (Sanitizer)", "转录幻觉清洗（Transcript Sanitizer）")
    val sanitizerDesc get() = t("預設關：關閉時保留所有短句與標點輸出", "Default OFF: preserves all short phrases and punctuation.", "既定オフ: 短文と句読点をすべて保持します。", "기본 꺼짐: 모든 짧은 구문과 문장 부호를 유지.", "默认关：关闭时保留所有短句与标点输出")
    val strictVadTitle get() = t("嚴格能量 VAD 雜訊過濾", "Strict VAD Noise Filter", "厳格 VAD ノイズフィルタ", "엄격한 VAD 노이즈 필터", "严格能量 VAD 噪声过滤")
    val strictVadDesc get() = t("預設關：關閉時保留所有短語並採用最直接低延遲切分", "Default OFF: keeps all short utterances with fast splitting.", "既定オフ: 短い発話も低遅延で区切ります。", "기본 꺼짐: 짧은 발화를 유지하며 빠른 분할 사용.", "默认关：关闭时保留所有短语并采用最直接低延迟切分")
    val disableAllFilters get() = t("一鍵關閉所有防誤判（最低延遲）", "Disable All Filters (Lowest Latency)", "フィルタをすべてオフ（最低遅延）", "모든 필터 끄기 (최저 지연)", "一键关闭所有防误判（最低延迟）")
    val advancedHardwareTitle get() = t("進階設定（硬體加速 / Silero VAD）", "Advanced Settings (Hardware / Silero VAD)", "詳細設定（ハードウェア / Silero VAD）", "고급 설정 (하드웨어 / Silero VAD)", "进阶设置（硬件加速 / Silero VAD）")

    // Overlay Settings (Desktop)
    fun overlaySectionTitle(fontSizeSp: Int): String = t(
        "懸浮字幕視窗（目前字體 $fontSizeSp sp）",
        "Floating Subtitle Window (font $fontSizeSp sp)",
        "フローティング字幕ウィンドウ（文字 ${fontSizeSp} sp）",
        "플로팅 자막 창 (글꼴 ${fontSizeSp} sp)",
        "悬浮字幕窗口（当前字体 $fontSizeSp sp）"
    )
    val overlayShowOriginalTitle get() = t("懸浮窗顯示原文", "Show original text on overlay", "オーバーレイに原文を表示", "오버레이에 원문 표시", "悬浮窗显示原文")
    val overlayClickThroughTitle get() = t(
        "滑鼠點擊穿透鎖定（啟用後可從左側「解除穿透鎖定」恢復）",
        "Click-through lock (unlock from the left sidebar)",
        "クリック透過ロック（左サイドバーから解除）",
        "클릭 통과 잠금 (왼쪽 사이드바에서 해제)",
        "鼠标点击穿透锁定（启用后可从左侧「解除穿透锁定」恢复）"
    )
    val overlayWidthLabel get() = t("字幕框寬度：", "Subtitle bar width:", "字幕バー幅:", "자막 바 너비:", "字幕框宽度：")
    val overlayWidthCompact get() = t("精簡", "Compact", "コンパクト", "컴팩트", "精简")
    val overlayWidthWide get() = t("寬幕（預設）", "Wide (Default)", "ワイド（既定）", "와이드 (기본)", "宽幕（默认）")
    val overlayWidthUltraWide get() = t("超寬長條", "Ultra Wide", "ウルトラワイド", "울트라 와이드", "超宽长条")
    val overlayResetPosition get() = t("重設視窗位置", "Reset Position", "位置をリセット", "위치 초기화", "重置窗口位置")
    val overlayPositionResetNotice get() = t("已重設懸浮字幕視窗位置", "Floating subtitle position reset", "字幕ウィンドウ位置をリセットしました", "플로팅 자막 위치가 초기화되었습니다", "已重置悬浮字幕窗口位置")

    companion object {
        private val cache = ResolvedUiLanguage.entries.associateWith { AppStrings(it) }
        fun forLanguage(lang: ResolvedUiLanguage): AppStrings = cache.getValue(lang)
    }
}
