import Foundation

public enum IOSResolvedLanguage: String, CaseIterable, Sendable {
    case zhTW = "zh-TW"
    case en = "en"
    case ja = "ja"
    case ko = "ko"
    case zhCN = "zh-CN"
}

public enum IOSUiLanguage: String, CaseIterable, Identifiable, Codable, Sendable {
    case system = "system"
    case zhTW = "zh-TW"
    case en = "en"
    case ja = "ja"
    case ko = "ko"
    case zhCN = "zh-CN"

    public var id: String { rawValue }

    public var nativeName: String {
        switch self {
        case .system: return "System / 自動"
        case .zhTW: return "繁體中文 (台灣)"
        case .en: return "English"
        case .ja: return "日本語"
        case .ko: return "한국어"
        case .zhCN: return "简体中文"
        }
    }

    public func resolve(preferredLanguages: [String] = Locale.preferredLanguages) -> IOSResolvedLanguage {
        switch self {
        case .zhTW: return .zhTW
        case .en: return .en
        case .ja: return .ja
        case .ko: return .ko
        case .zhCN: return .zhCN
        case .system: return Self.resolveSystem(preferredLanguages: preferredLanguages)
        }
    }

    public static func fromCode(_ code: String) -> IOSUiLanguage {
        let norm = code.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return allCases.first(where: { $0.rawValue.lowercased() == norm }) ?? .system
    }

    public static func resolveSystem(preferredLanguages: [String]) -> IOSResolvedLanguage {
        guard let first = preferredLanguages.first?.lowercased() else { return .en }
        if first.hasPrefix("zh-hant") || first.hasPrefix("zh-tw") || first.hasPrefix("zh-hk") || first.hasPrefix("zh-mo") {
            return .zhTW
        }
        if first.hasPrefix("zh") {
            return .zhCN
        }
        if first.hasPrefix("ja") {
            return .ja
        }
        if first.hasPrefix("ko") {
            return .ko
        }
        return .en
    }
}

public func iosPickText(
    _ lang: IOSResolvedLanguage,
    zhTW: String,
    en: String,
    ja: String,
    ko: String,
    zhCN: String
) -> String {
    switch lang {
    case .zhTW: return zhTW
    case .en: return en
    case .ja: return ja
    case .ko: return ko
    case .zhCN: return zhCN
    }
}

public struct IOSAppStrings: Sendable {
    public let lang: IOSResolvedLanguage

    public init(lang: IOSResolvedLanguage) {
        self.lang = lang
    }

    public static func forLanguage(_ lang: IOSResolvedLanguage) -> IOSAppStrings {
        IOSAppStrings(lang: lang)
    }

    private func t(_ zhTW: String, _ en: String, _ ja: String, _ ko: String, _ zhCN: String) -> String {
        iosPickText(lang, zhTW: zhTW, en: en, ja: ja, ko: ko, zhCN: zhCN)
    }

    // Tabs & Navigation
    public var tabLive: String { t("即時與轉錄", "Live & Transcribe", "リアルタイム・文字起こし", "실시간 & 변환", "实时与转录") }
    public var tabHistory: String { t("紀錄與匯出", "History & Export", "履歴・エクスポート", "기록 & 내보내기", "记录与导出") }
    public var tabSettings: String { t("模型與設定", "Models & Settings", "モデル・設定", "모델 & 설정", "模型与设置") }
    public var uiLanguageLabel: String { t("介面語言", "Interface Language", "表示言語", "인터페이스 언어", "界面语言") }
    public var uiLanguageFooter: String {
        t(
            "切換後立即套用至所有頁面與子母畫面（PiP）懸浮字幕。",
            "Applies instantly across all screens and Picture-in-Picture captions.",
            "変更すると全画面と PiP 字幕にすぐ反映されます。",
            "변경 즉시 모든 화면과 PiP 자막에 적용됩니다.",
            "切换后立即应用至所有页面与画中画（PiP）悬浮字幕。"
        )
    }

    // Common actions
    public var cancel: String { t("取消", "Cancel", "キャンセル", "취소", "取消") }
    public var load: String { t("載入", "Load", "読み込み", "불러오기", "加载") }
    public var reload: String { t("重新載入", "Reload", "再読み込み", "다시 불러오기", "重新加载") }
    public var download: String { t("下載", "Download", "ダウンロード", "다운로드", "下载") }
    public var cancelDownload: String { t("取消下載", "Cancel Download", "ダウンロード中止", "다운로드 취소", "取消下载") }
    public var remove: String { t("移除", "Remove", "削除", "제거", "移除") }
    public var delete: String { t("刪除", "Delete", "削除", "삭제", "删除") }
    public var deleteFiles: String { t("刪除檔案", "Delete Files", "ファイル削除", "파일 삭제", "删除文件") }
    public var unload: String { t("卸載", "Unload", "アンロード", "언로드", "卸载") }
    public var inUse: String { t("使用中", "Active", "使用中", "사용 중", "使用中") }
    public var reset: String { t("重置", "Reset", "リセット", "초기화", "重置") }
    public var clear: String { t("清空", "Clear", "クリア", "비우기", "清空") }
    public var clearAll: String { t("全部清除", "Clear All", "すべて削除", "전체 삭제", "全部清除") }
    public var copyBilingual: String { t("複製雙語", "Copy Bilingual", "二言語コピー", "이중 언어 복사", "复制双语") }
    public var copiedShort: String { t("已複製", "Copied", "コピー済", "복사됨", "已复制") }
    public var swapLanguages: String { t("交換語言", "Swap Languages", "言語を入れ替え", "언어 전환", "交换语言") }
    public var autoTranslate: String { t("自動翻譯", "Auto Translate", "自動翻訳", "자동 번역", "自动翻译") }
    public var modeLabel: String { t("模式", "Mode", "モード", "모드", "模式") }
    public var inputModeLabel: String { t("輸入模式", "Input Mode", "入力モード", "입력 모드", "输入模式") }
    public var statsModeLabel: String { t("統計模式", "Stats Mode", "統計モード", "통계 모드", "统计模式") }

    // Quick-Start Card
    public var quickStartTitle: String { t("快速開始檢查", "Quick Setup", "クイックセットアップ", "빠른 시작 설정", "快速开始检查") }
    public var quickStartNeedModel: String {
        t(
            "1. 請先前往「模型與設定」下載並載入 Cohere Transcribe 2.0 語音模型（推薦 Nano 450M INT8）。",
            "1. Download and load a Cohere Transcribe 2.0 speech model in Models & Settings (Nano 450M INT8 recommended).",
            "1. 「モデル・設定」から Cohere Transcribe 2.0 音声モデルを取得・読込してください（Nano 450M 推奨）。",
            "1. '모델 & 설정'에서 Cohere Transcribe 2.0 음성 모델을 다운로드하고 불러오세요 (Nano 450M 권장).",
            "1. 请先前往「模型与设置」下载并加载 Cohere Transcribe 2.0 语音模型（推荐 Nano 450M INT8）。"
        )
    }
    public var quickStartNeedMarian: String {
        t(
            "2. 尚未安裝 MarianMT 離線語言包，下載後即可享受超低延遲離線翻譯。",
            "2. No MarianMT offline pack installed yet. Download one in Settings for fast offline translation.",
            "2. MarianMT オフライン言語パックが未取得です。設定から追加すると高速オフライン翻訳が使えます。",
            "2. MarianMT 오프라인 언어 팩이 없습니다. 설정에서 다운로드하면 초고속 오프라인 번역이 가능합니다.",
            "2. 尚未安装 MarianMT 离线语言包，下载后即可享受超低延迟离线翻译。"
        )
    }
    public var quickStartGoSettings: String { t("前往設定", "Open Settings", "設定を開く", "설정 열기", "前往设置") }

    // Status & PiP
    public var standby: String { t("待命中", "Ready", "待機中", "대기 중", "待命中") }
    public var modelNotLoaded: String { t("尚未載入模型", "No model loaded", "モデル未読込", "모델 미로드", "尚未加载模型") }
    public var speechModelMissing: String { t("尚未載入語音模型", "No speech model loaded", "音声モデル未読込", "음성 모델 미로드", "尚未加载语音模型") }
    public var modelReady: String { t("模型已就緒", "Model ready", "モデル準備完了", "모델 준비됨", "模型已就绪") }
    public var missingModelError: String {
        t(
            "請先在「模型與設定」下載並載入 Cohere Transcribe 2.0 模型",
            "Please download and load a Cohere Transcribe 2.0 model in Settings first.",
            "先に「モデル・設定」で Cohere Transcribe 2.0 モデルを読み込んでください。",
            "먼저 '모델 & 설정'에서 Cohere Transcribe 2.0 모델을 다운로드하고 불러오세요.",
            "请先在「模型与设置」下载并加载 Cohere Transcribe 2.0 模型"
        )
    }
    public func loadingModel(_ name: String) -> String {
        t("正在載入 \(name)...", "Loading \(name)...", "\(name) を読み込み中...", "\(name) 불러오는 중...", "正在加载 \(name)...")
    }
    public func modelFileNotFound(_ name: String) -> String {
        t("找不到模型檔案，請先下載 \(name)", "Model files missing. Please download \(name) first.", "モデルが見つかりません。先に \(name) を取得してください。", "모델 파일을 찾을 수 없습니다. 먼저 \(name) 다운로드하세요.", "找不到模型文件，请先下载 \(name)")
    }
    public var memoryWarning: String {
        t(
            "系統記憶體吃緊！已自動釋放閒置翻譯快取；若同時使用 Qwen3.5 2B 與 Full 2.1B 建議改用 0.8B 或 Nano 450M。",
            "Memory pressure detected! Idle translation caches were freed. Prefer Qwen3.5 0.8B or Nano 450M to avoid Jetsam kills.",
            "メモリ不足を検知しました。未使用キャッシュを解放しました。Qwen3.5 0.8B または Nano 450M を推奨します。",
            "메모리 부족이 감지되었습니다. 유휴 캐시를 해제했습니다. Qwen3.5 0.8B 또는 Nano 450M 사용을 권장합니다.",
            "系统内存吃紧！已自动释放闲置翻译缓存；若同时使用 Qwen3.5 2B 与 Full 2.1B 建议改用 0.8B 或 Nano 450M。"
        )
    }
    public var pipDefaultStatus: String { t("Cohere 2.0 即時字幕", "Cohere 2.0 Live", "Cohere 2.0 字幕", "Cohere 2.0 자막", "Cohere 2.0 实时字幕") }
    public var pipEmptyPlaceholder: String { t("等待語音輸入中...", "Waiting for speech input...", "音声入力を待機中...", "음성 입력 대기 중...", "等待语音输入中...") }
    public var pipUnsupported: String { t("此裝置／模擬器不支援系統子母畫面（PiP）", "Picture-in-Picture is not supported on this device/simulator", "この端末/シミュレータは PiP 非対応です", "이 기기/시뮬레이터는 PiP를 지원하지 않습니다", "此设备／模拟器不支持画中画（PiP）") }
    public var pipCantStart: String { t("目前無法啟動子母畫面（需於實機 iOS/iPadOS 操作）", "Unable to start PiP (requires a physical iOS/iPadOS device)", "PiP を開始できません（実機が必要です）", "PiP를 시작할 수 없습니다(실제 기기 필요)", "目前无法启动画中画（需于真机 iOS/iPadOS 操作）") }
    public var pipStarted: String { t("子母畫面懸浮字幕已開啟", "Picture-in-Picture captions active", "PiP 字幕を開始しました", "PiP 자막이 활성화됨", "画中画悬浮字幕已开启") }
    public func pipFailed(_ err: String) -> String { t("PiP 啟動失敗：\(err)", "PiP failed: \(err)", "PiP 開始失敗: \(err)", "PiP 시작 실패: \(err)", "PiP 启动失败：\(err)") }

    // Live Broadcast & Mic
    public var crossAppTitle: String { t("跨 App 螢幕廣播 + 子母畫面字幕", "Cross-App Broadcast + PiP Captions", "他アプリ音声ブロードキャスト + PiP 字幕", "다른 앱 화면 방송 + PiP 자막", "跨 App 屏幕广播 + 画中画字幕") }
    public var broadcastStreaming: String { t("音訊串流中", "Streaming", "配信中", "스트리밍 중", "音频串流中") }
    public var broadcastWaiting: String { t("等待廣播", "Waiting", "待機中", "대기 중", "等待广播") }
    public var broadcastConnectedStatus: String { t("已連線跨 App 螢幕廣播，即時辨識中", "Broadcast connected — transcribing live", "ブロードキャスト接続完了・認識中", "화면 방송 연결됨 — 실시간 인식 중", "已连接跨 App 屏幕广播，实时识别中") }
    public var broadcastListenPrompt: String { t("監聽中：請點擊上方螢幕廣播按鈕開始", "Listening: tap the Broadcast button above to start", "待機中: 上のブロードキャストボタンで開始", "대기 중: 위의 방송 버튼을 눌러 시작하세요", "监听中：请点击上方屏幕广播按钮开始") }
    public var broadcastPortReady: String { t("已開啟接收埠（127.0.0.1:45821），請啟動螢幕廣播", "Receiver ready (127.0.0.1:45821). Start Screen Broadcast.", "受信ポート待機中（127.0.0.1:45821）。配信を開始してください。", "수신 포트 열림(127.0.0.1:45821). 화면 방송을 시작하세요.", "已开启接收端口（127.0.0.1:45821），请启动屏幕广播") }
    public var step1StartListen: String { t("1. 啟動監聽", "1. Start Listening", "1. 受信開始", "1. 수신 시작", "1. 启动监听") }
    public var step1StopListen: String { t("停止監聽", "Stop Listening", "受信停止", "수신 중지", "停止监听") }
    public var step2StartPiP: String { t("2. PiP 懸浮字幕", "2. PiP Captions", "2. PiP 字幕", "2. PiP 자막", "2. PiP 悬浮字幕") }
    public var step2StopPiP: String { t("關閉 PiP", "Close PiP", "PiP を閉じる", "PiP 닫기", "关闭 PiP") }
    public var step3Title: String { t("3. 點擊左側圓形圖示開始「螢幕廣播」", "3. Tap the icon on the left to start Broadcast", "3. 左のアイコンをタップして画面収録を開始", "3. 왼쪽 아이콘을 눌러 '화면 방송' 시작", "3. 点击左侧圆形图标开始「屏幕广播」") }
    public var step3Body: String {
        t(
            "選擇「Cohere 2.0 音訊廣播」即可即時擷取其他 App 音訊（DRM 影音／通話受系統保護時請改用麥克風模式；iPad 建議搭配 Split View）。",
            "Choose Cohere 2.0 Audio Broadcast to capture audio from other apps (use Mic mode for DRM videos or calls; Split View works great on iPad).",
            "「Cohere 2.0 音声ブロードキャスト」を選ぶと他アプリの音声を取得できます（DRM・通話時はマイクを使用）。",
            "'Cohere 2.0 오디오 방송'을 선택하세요 (DRM/통화는 마이크 모드 사용, iPad는 Split View 권장).",
            "选择「Cohere 2.0 音频广播」即可实时采集其他 App 音频（DRM 影音／通话受系统保护时请改用麦克风模式；iPad 建议搭配分屏）。"
        )
    }
    public var singleAppNotice: String {
        t(
            "目前為單包相容版（不含螢幕廣播延伸模組）：可直接使用「麥克風即時」或「影片／音檔」模式，或改以支援 App Extension 的憑證安裝完整版 IPA。",
            "Single-App edition (no Broadcast Extension): use Microphone or Media File mode, or install the Full IPA with an extension-capable certificate.",
            "単一アプリ版（Broadcast Extension なし）: マイクまたはメディアファイルモードが利用可能です。",
            "단일 앱 호환 버전(방송 확장 제외): 마이크 또는 미디어 파일 모드를 사용하거나 전체 버전 IPA를 설치하세요.",
            "当前为单包兼容版（不含屏幕广播扩展）：可直接使用「麦克风实时」或「视频／音频」模式，或改用支持 App Extension 的证书安装完整版 IPA。"
        )
    }
    public var startMicLive: String { t("開始麥克風即時字幕", "Start Mic Live Captions", "マイク字幕を開始", "마이크 실시간 자막 시작", "开始麦克风实时字幕") }
    public var stopMicLive: String { t("停止麥克風", "Stop Mic", "マイク停止", "마이크 중지", "停止麦克风") }
    public var micLiveStatus: String { t("麥克風即時辨識中...", "Microphone live transcribing...", "マイク認識中...", "마이크 실시간 인식 중...", "麦克风实时识别中...") }
    public func micFailed(_ err: String) -> String { t("麥克風啟動失敗：\(err)", "Microphone failed: \(err)", "マイク開始失敗: \(err)", "마이크 시작 실패: \(err)", "麦克风启动失败：\(err)") }
    public var vadSpeaking: String { t("人聲中", "Speaking", "音声中", "음성 감지", "人声中") }
    public var vadSilence: String { t("靜音", "Silence", "無音", "무음", "静音") }
    public var lockPrefix: String { t("鎖定：", "Lock: ", "固定: ", "고정: ", "锁定：") }
    public var waitingForSpeech: String { t("等待語音辨識中...", "Waiting for speech...", "音声認識を待機中...", "음성 인식 대기 중...", "等待语音识别中...") }
    public var pickAlbumVideo: String { t("選取相簿影片", "Pick Video", "動画を選択", "동영상 선택", "选取相册视频") }
    public var importMediaFile: String { t("匯入檔案", "Import File", "ファイル読込", "파일 가져오기", "导入文件") }
    public var albumVideoLabel: String { t("相簿影片", "Photo Video", "アルバム動画", "앨범 영상", "相册视频") }
    public var cannotReadVideo: String {
        t(
            "無法讀取所選影片，請改用「檔案」App 匯入",
            "Cannot read selected video. Please use Import File instead.",
            "選択した動画を読み込めません。「ファイル」から読み込んでください。",
            "선택한 영상을 읽을 수 없습니다. '파일 가져오기'를 사용하세요.",
            "无法读取所选视频，请改用「文件」App 导入"
        )
    }

    // Latency
    public var latencyTitle: String { t("三模式獨立延遲統計", "Per-Mode Latency Metrics", "モード別遅延統計", "모드별 지연 통계", "三模式独立延迟统计") }
    public var metricTotal: String { t("總延遲", "Total", "合計", "총 지연", "总延迟") }
    public var metricTranslate: String { t("翻譯", "Trans", "翻訳", "번역", "翻译") }
    public var metricAvgPrefix: String { t("均 ", "Avg ", "平均 ", "평균 ", "均 ") }
    public func latencySummary(count: Int, latestRtf: String, avgRtf: String) -> String {
        t(
            "樣本 \(count) 筆 • 最新 RTF \(latestRtf) • 平均 RTF \(avgRtf)",
            "\(count) samples • Latest RTF \(latestRtf) • Avg RTF \(avgRtf)",
            "\(count)件 • 最新 RTF \(latestRtf) • 平均 RTF \(avgRtf)",
            "\(count)개 샘플 • 최신 RTF \(latestRtf) • 평균 RTF \(avgRtf)",
            "样本 \(count) 条 • 最新 RTF \(latestRtf) • 平均 RTF \(avgRtf)"
        )
    }
    public func noLatencySamples(_ modeName: String) -> String {
        t("尚無「\(modeName)」的延遲紀錄", "No latency samples for \(modeName) yet", "\(modeName) の遅延記録はまだありません", "\(modeName) 지연 기록이 없습니다", "暂无「\(modeName)」的延迟记录")
    }

    // History
    public var allModes: String { t("全部模式", "All Modes", "すべて", "전체 모드", "全部模式") }
    public var allShort: String { t("全部", "All", "すべて", "전체", "全部") }
    public var exportSrt: String { t("匯出 SRT", "Export SRT", "SRT 出力", "SRT 내보내기", "导出 SRT") }
    public var exportTxt: String { t("匯出 TXT", "Export TXT", "TXT 出力", "TXT 내보내기", "导出 TXT") }
    public var historyEmptyTitle: String { t("尚無轉錄紀錄", "No History Yet", "履歴はまだありません", "기록이 없습니다", "暂无转录记录") }
    public var historyEmptyDesc: String {
        t(
            "開始即時字幕或匯入影片轉錄後，紀錄會自動儲存在此。",
            "Start live captions or transcribe a video and your history will appear here.",
            "ライブ字幕や動画の文字起こし結果がここに保存されます。",
            "실시간 자막이나 영상 변환을 시작하면 기록이 자동으로 저장됩니다.",
            "开始实时字幕或导入视频转录后，记录会自动保存在此。"
        )
    }
    public var searchPlaceholder: String { t("搜尋原文或譯文...", "Search transcripts or translations...", "原文・訳文を検索...", "원문 또는 번역 검색...", "搜索原文或译文...") }
    public var clearHistoryTitle: String { t("確認清空所有紀錄？", "Clear all history?", "すべての履歴を削除しますか？", "모든 기록을 삭제할까요?", "确认清空所有记录？") }
    public var clearHistoryMessage: String {
        t(
            "此動作將永久刪除所有歷史轉錄與翻譯紀錄，無法復原。",
            "This permanently removes all saved transcripts and translations.",
            "保存されたすべての履歴が完全に削除されます。",
            "저장된 모든 기록이 영구적으로 삭제됩니다.",
            "此操作将永久删除所有历史转录与翻译记录，无法恢复。"
        )
    }

    // Settings sections
    public var sectionMemory: String { t("裝置記憶體與建議", "Device Memory & Recommendation", "端末メモリと推奨設定", "기기 메모리 및 권장 설정", "设备内存与建议") }
    public func detectedRam(_ gb: Double) -> String {
        String(format: t("偵測到實體記憶體：%.1f GB", "Detected physical RAM: %.1f GB", "検出されたメモリ: %.1f GB", "감지된 메모리: %.1f GB", "检测到物理内存：%.1f GB"), gb)
    }
    public var ramSufficient: String { t("記憶體充裕，可依需求嘗試 Full 2.1B 或預設 Nano 450M。", "Sufficient RAM for Full 2.1B or default Nano 450M.", "メモリ十分。Full 2.1B または既定の Nano 450M が利用可能です。", "메모리가 충분하여 Full 2.1B 또는 Nano 450M 사용 가능.", "内存充裕，可按需尝试 Full 2.1B 或默认 Nano 450M。") }
    public var ramRecommendNano: String { t("建議使用 Nano 450M INT8，避免 iOS 背景記憶體限制（Jetsam）閃退。", "Nano 450M INT8 is recommended to avoid iOS Jetsam memory kills.", "iOS のメモリ制限（Jetsam）回避のため Nano 450M INT8 を推奨。", "iOS Jetsam 종료 방지를 위해 Nano 450M INT8을 권장합니다.", "建议使用 Nano 450M INT8，避免 iOS 后台内存限制（Jetsam）闪退。") }
    public var sectionCohereModels: String { t("Cohere Transcribe 2.0 模型", "Cohere Transcribe 2.0 Models", "Cohere Transcribe 2.0 モデル", "Cohere Transcribe 2.0 모델", "Cohere Transcribe 2.0 模型") }
    public var chooseModelFolder: String { t("選擇模型資料夾", "Choose Model Folder", "モデルフォルダを選択", "모델 폴더 선택", "选择模型文件夹") }
    public var loadModel: String { t("載入模型", "Load Model", "モデルを読込", "모델 불러오기", "加载模型") }
    public var sectionInference: String { t("推論引擎與硬體加速", "Inference & Acceleration", "推論・ハードウェア加速", "추론 및 하드웨어 가속", "推理引擎与硬件加速") }
    public func cpuThreads(_ n: Int) -> String { t("CPU 執行緒數：\(n)", "CPU Threads: \(n)", "CPU スレッド数: \(n)", "CPU 스레드 수: \(n)", "CPU 线程数：\(n)") }
    public var cpuSpinWait: String { t("允許 CPU Spin-Wait（低延遲但較耗電）", "Allow CPU Spin-Wait (lower latency, more power)", "CPU スピンウェイト許可（低遅延・高消費電力）", "CPU Spin-Wait 허용 (저지연, 전력 소모 증가)", "允许 CPU Spin-Wait（低延迟但较耗电）") }
    public var applyAndReload: String { t("套用設定並重新載入模型", "Apply & Reload Model", "設定を適用して再読込", "설정 적용 및 모델 재로드", "应用设置并重新加载模型") }
    public var unloadReleaseMem: String { t("卸載模型釋放記憶體", "Unload Model to Free Memory", "モデルを解放してメモリを確保", "모델 언로드 (메모리 해제)", "卸载模型释放内存") }
    public var sectionTranslation: String { t("翻譯後端與繁體中文", "Translation Backend & Traditional Chinese", "翻訳エンジン・繁体字変換", "번역 백엔드 및 번체 중국어", "翻译后端与繁体中文") }
    public var translationEngine: String { t("翻譯引擎", "Engine", "翻訳エンジン", "번역 엔진", "翻译引擎") }
    public var convertTraditional: String { t("中文輸出轉為台灣繁體（OpenCC）", "Convert Chinese to Taiwan Traditional (OpenCC)", "中国語を台湾繁体字に変換（OpenCC）", "중국어를 대만 번체로 변환 (OpenCC)", "中文输出转为台湾繁体（OpenCC）") }
    public var localQwenHint: String {
        t(
            "已選擇本機離線 Qwen3.5：請在下方「本機 Qwen3.5 離線 LLM」區塊一鍵下載並載入 0.8B 或 2B，免設 API、斷網可用。",
            "On-device Qwen3.5 selected: download and load 0.8B or 2B below — no API key required, works offline.",
            "ローカル Qwen3.5 選択中: 下のセクションから 0.8B / 2B を直接ダウンロードして利用できます。",
            "온디바이스 Qwen3.5 선택됨: 아래에서 0.8B 또는 2B를 다운로드하여 오프라인으로 사용하세요.",
            "已选择本地离线 Qwen3.5：请在下方「本地 Qwen3.5 离线 LLM」区块一键下载并加载 0.8B 或 2B，免设 API、断网可用。"
        )
    }
    public var customApiHint: String {
        t(
            "選用雲端或區域網路 OpenAI / Ollama API（若想直接在 iPad 離線跑 Qwen3.5，請改選上方「本機 Qwen3.5 離線 LLM」一鍵下載）。",
            "Optional OpenAI/Ollama API (choose On-Device Qwen3.5 above to run offline directly on iPad).",
            "オプションの OpenAI/Ollama API（iPad 単体オフライン実行は上のローカル Qwen3.5 を選択）。",
            "선택형 OpenAI/Ollama API (iPad 오프라인 실행은 위 온디바이스 Qwen3.5 선택).",
            "选用云端或局域网 OpenAI / Ollama API（若想直接在 iPad 离线跑 Qwen3.5，请改选上方「本地 Qwen3.5 离线 LLM」一键下载）。"
        )
    }
    public var sectionMarian: String { t("MarianMT 極速離線翻譯（主力推薦 • 6 層 INT8 ONNX）", "MarianMT Fast Offline (Primary • 6-layer INT8 ONNX)", "MarianMT 高速オフライン翻訳（推奨・6層 INT8 ONNX）", "MarianMT 초고속 오프라인 번역 (기본 권장)", "MarianMT 极速离线翻译（主力推荐 • 6 层 INT8 ONNX）") }
    public var readyPrefix: String { t("● 已就緒 • ", "● Ready • ", "● 準備完了 • ", "● 준비됨 • ", "● 已就绪 • ") }
    public var downloadingPrefix: String { t("下載中：", "Downloading: ", "ダウンロード中: ", "다운로드 중: ", "下载中：") }
    public var sectionQwen: String { t("本機 Qwen3.5 離線 LLM（直接下載安裝 • 免設 API）", "On-Device Qwen3.5 LLM (Direct Download • No API)", "ローカル Qwen3.5 LLM（直接ダウンロード・API不要）", "온디바이스 Qwen3.5 LLM (직접 다운로드 • API 불필요)", "本地 Qwen3.5 离线 LLM（直接下载安装 • 免设 API）") }
    public var qwenWarning: String {
        t(
            "⚠ 準確度最高但很吃運算資源與記憶體：支援直接在 iPad / iPhone 內下載 Qwen3.5 GGUF 並以 Apple Metal GPU 離線推論；日常極速省電仍建議 MarianMT。",
            "⚠ Highest accuracy, heavy compute & RAM: runs Qwen3.5 GGUF directly on-device via Apple Metal GPU. Use MarianMT for everyday low-power speed.",
            "⚠ 最高精度ですが高負荷です。Apple Metal GPU で直接推論可能。日常の省電力字幕は MarianMT を推奨。",
            "⚠ 최고 정확도이나 연산/메모리 사용량이 높습니다. Apple Metal GPU로 로컬 실행됩니다.",
            "⚠ 准确度最高但很吃算力与内存：支持直接在 iPad / iPhone 内下载 Qwen3.5 GGUF 并以 Apple Metal GPU 离线推理；日常极速省电仍建议 MarianMT。"
        )
    }
    public var currentLoadedPrefix: String { t("目前載入：", "Loaded: ", "読込中: ", "로드됨: ", "当前加载：") }
    public var enableMetal: String { t("啟用 Apple Metal GPU 加速（iPad 推薦開啟）", "Enable Apple Metal GPU (Recommended on iPad)", "Apple Metal GPU 高速化を有効化（iPad 推奨）", "Apple Metal GPU 가속 사용 (iPad 권장)", "启用 Apple Metal GPU 加速（iPad 推荐开启）") }
    public var loadingQwenMetal: String { t("正在載入本機 Qwen3.5 模型並預熱 Metal GPU...", "Loading Qwen3.5 and warming up Metal GPU...", "Qwen3.5 を読込・Metal GPU を初期化中...", "Qwen3.5 로드 및 Metal GPU 예열 중...", "正在加载本地 Qwen3.5 模型并预热 Metal GPU...") }
    public var importGguf: String { t("從檔案匯入 .gguf", "Import .gguf", ".gguf を読み込む", ".gguf 가져오기", "从文件导入 .gguf") }
    public var loadAndEnable: String { t("載入並啟用", "Load & Enable", "読込・有効化", "불러오기 및 활성화", "加载并启用") }
    public var oneClickDownload: String { t("一鍵下載", "Download", "ダウンロード", "다운로드", "一键下载") }
    public var sectionPiP: String { t("子母畫面（PiP）懸浮字幕外觀", "Picture-in-Picture (PiP) Appearance", "PiP オーバーレイ字幕の外観", "화면 속 화면(PiP) 자막 외관", "画中画（PiP）悬浮字幕外观") }
    public var pipAspectLabel: String { t("字幕框高度與比例", "Bar Height & Aspect", "字幕バー比率", "자막 바 높이/비율", "字幕框高度与比例") }
    public var pipShowOrig: String { t("同時顯示原文", "Show Original Text", "原文を同時表示", "원문 함께 표시", "同时显示原文") }
    public func pipFontLabel(_ pt: Int) -> String { t("字幕字體大小：\(pt) pt", "Caption font size: \(pt) pt", "字幕サイズ: \(pt) pt", "자막 글꼴 크기: \(pt) pt", "字幕字体大小：\(pt) pt") }
    public var pipHint: String {
        t(
            "提示：預設已調整為扁長字幕條（1280×136），在 iPad 觀看影片時雙指拉寬可拉得更長、高度更低不遮畫面。",
            "Tip: Default is a slim-wide bar (1280×136). Pinch wide on iPad for minimal video obstruction.",
            "ヒント: 既定は横長スリム（1280×136）。iPad でピンチ拡大すると動画を邪魔せず表示できます。",
            "팁: 기본값은 와이드 슬림 바(1280×136)입니다. iPad에서 넓게 늘려 영상을 덜 가리도록 배치하세요.",
            "提示：默认已调整为扁长字幕条（1280×136），在 iPad 观看视频时双指拉宽可拉得更长、高度更低不遮画面。"
        )
    }
    public var sectionVad: String { t("即時字幕速度與 Silero VAD v5", "Live Caption Speed & Silero VAD v5", "字幕速度・Silero VAD v5", "실시간 자막 속도 및 Silero VAD v5", "实时字幕速度与 Silero VAD v5") }
    public var presetFast: String { t("極速即時", "Ultra Fast", "超高速", "초고속", "极速实时") }
    public var presetBalanced: String { t("平衡推薦", "Balanced", "バランス", "균형 권장", "平衡推荐") }
    public var presetLong: String { t("完整長句", "Long Form", "長文安定", "긴 문장", "完整长句") }
    public func vadThresholdLabel(_ v: Float) -> String {
        String(format: t("VAD 觸發門檻：%.2f", "VAD threshold: %.2f", "VAD しきい値: %.2f", "VAD 임계값: %.2f", "VAD 触发阈值：%.2f"), v)
    }
    public func vadHangoverLabel(_ ms: Int) -> String { t("停頓切句等待：\(ms) ms", "Pause split: \(ms) ms", "無音区切り待ち: \(ms) ms", "정지 분할 대기: \(ms) ms", "停顿切句等待：\(ms) ms") }
    public func vadHardSplitLabel(_ ms: Int) -> String { t("強制切句上限：\(ms) ms", "Hard split max: \(ms) ms", "最大強制区切り: \(ms) ms", "최대 강제 분할: \(ms) ms", "强制切句上限：\(ms) ms") }
    public var enableInterim: String { t("啟用句中即時預覽（Interim）", "Enable live interim captions", "途中結果プレビューを有効化", "실시간 미리보기 자막 사용", "启用句中实时预览（Interim）") }
    public var sectionFilters: String { t("進階防重寫／過濾選項（預設全部關閉以維持最低延遲）", "Optional Anti-Rewrite Filters (all OFF for lowest latency)", "詳細フィルタ（低遅延のため既定オフ）", "고급 필터 옵션 (최저 지연을 위해 기본 꺼짐)", "进阶防重写／过滤选项（默认全部关闭以维持最低延迟）") }
    public var toggleSticky: String { t("鎖定自動偵測語言（Sticky Auto-Lang）", "Sticky Auto Language Lock", "自動言語検出の固定（Sticky）", "자동 언어 고정 (Sticky)", "锁定自动检测语言（Sticky Auto-Lang）") }
    public var toggleRepGuard: String { t("解碼重複迴圈防護（Repetition Guard）", "Decoder Repetition Guard", "繰り返しループ防止", "반복 루프 방지", "解码重复循环防护（Repetition Guard）") }
    public var toggleSanitizer: String { t("純標點雜訊清理（Transcript Sanitizer）", "Transcript Sanitizer", "記号ノイズフィルタ", "기호 노이즈 정리", "纯标点杂讯清理（Transcript Sanitizer）") }
    public var toggleStrictVad: String { t("嚴格 VAD 雜訊過濾（Strict VAD Filter）", "Strict VAD Noise Filter", "厳格 VAD ノイズフィルタ", "엄격한 VAD 노이즈 필터", "严格 VAD 噪声过滤（Strict VAD Filter）") }
}

public extension CohereLanguage {
    func displayName(in lang: IOSResolvedLanguage) -> String {
        switch self {
        case .auto: return iosPickText(lang, zhTW: "自動偵測", en: "Auto Detect", ja: "自動検出", ko: "자동 감지", zhCN: "自动检测")
        case .zh: return iosPickText(lang, zhTW: "中文 (國語/普通話)", en: "Chinese (Mandarin)", ja: "中国語", ko: "중국어", zhCN: "中文 (普通话)")
        case .en: return iosPickText(lang, zhTW: "英文", en: "English", ja: "英語", ko: "영어", zhCN: "英文")
        case .ja: return iosPickText(lang, zhTW: "日文", en: "Japanese", ja: "日本語", ko: "일본어", zhCN: "日文")
        case .ko: return iosPickText(lang, zhTW: "韓文", en: "Korean", ja: "韓国語", ko: "한국어", zhCN: "韩文")
        case .fr: return iosPickText(lang, zhTW: "法文", en: "French", ja: "フランス語", ko: "프랑스어", zhCN: "法文")
        case .de: return iosPickText(lang, zhTW: "德文", en: "German", ja: "ドイツ語", ko: "독일어", zhCN: "德文")
        case .es: return iosPickText(lang, zhTW: "西班牙文", en: "Spanish", ja: "スペイン語", ko: "스페인어", zhCN: "西班牙文")
        case .it: return iosPickText(lang, zhTW: "義大利文", en: "Italian", ja: "イタリア語", ko: "이탈리아어", zhCN: "意大利文")
        case .la: return iosPickText(lang, zhTW: "拉丁文（聖歌/古典）", en: "Latin (Chant/Classical)", ja: "ラテン語（聖歌・古典）", ko: "라틴어 (성가/고전)", zhCN: "拉丁文（圣歌/古典）")
        case .pt: return iosPickText(lang, zhTW: "葡萄牙文", en: "Portuguese", ja: "ポルトガル語", ko: "포르투갈어", zhCN: "葡萄牙文")
        case .nl: return iosPickText(lang, zhTW: "荷蘭文", en: "Dutch", ja: "オランダ語", ko: "네덜란드어", zhCN: "荷兰文")
        case .pl: return iosPickText(lang, zhTW: "波蘭文", en: "Polish", ja: "ポーランド語", ko: "폴란드어", zhCN: "波兰文")
        case .el: return iosPickText(lang, zhTW: "希臘文", en: "Greek", ja: "ギリシャ語", ko: "그리스어", zhCN: "希腊文")
        case .vi: return iosPickText(lang, zhTW: "越南文", en: "Vietnamese", ja: "ベトナム語", ko: "베트남어", zhCN: "越南文")
        case .ar: return iosPickText(lang, zhTW: "阿拉伯文", en: "Arabic", ja: "アラビア語", ko: "아랍어", zhCN: "阿拉伯文")
        }
    }
}

public extension TranscriptMode {
    func displayName(in lang: IOSResolvedLanguage) -> String {
        switch self {
        case .clean: return iosPickText(lang, zhTW: "精簡模式", en: "Clean", ja: "整形", ko: "깔끔 모드", zhCN: "精简模式")
        case .verbatim: return iosPickText(lang, zhTW: "逐字模式", en: "Verbatim", ja: "逐語", ko: "원문 그대로", zhCN: "逐字模式")
        }
    }
}

public extension TargetLanguage {
    func toCohereLanguage() -> CohereLanguage {
        switch self {
        case .zhTW, .zhCN: return .zh
        case .en: return .en
        case .ja: return .ja
        case .ko: return .ko
        case .fr: return .fr
        case .de: return .de
        case .es: return .es
        case .it: return .it
        case .la: return .la
        case .pt: return .pt
        case .nl: return .nl
        case .pl: return .pl
        case .el: return .el
        case .vi: return .vi
        case .ar: return .ar
        }
    }

    func displayName(in lang: IOSResolvedLanguage) -> String {
        switch self {
        case .zhTW: return iosPickText(lang, zhTW: "繁體中文 (台灣)", en: "Traditional Chinese (TW)", ja: "繁体字中国語 (台湾)", ko: "번체 중국어 (대만)", zhCN: "繁体中文 (台湾)")
        case .zhCN: return iosPickText(lang, zhTW: "簡體中文", en: "Simplified Chinese", ja: "簡体字中国語", ko: "간체 중국어", zhCN: "简体中文")
        case .en: return iosPickText(lang, zhTW: "英文", en: "English", ja: "英語", ko: "영어", zhCN: "英文")
        case .ja: return iosPickText(lang, zhTW: "日文", en: "Japanese", ja: "日本語", ko: "일본어", zhCN: "日文")
        case .ko: return iosPickText(lang, zhTW: "韓文", en: "Korean", ja: "韓国語", ko: "한국어", zhCN: "韩文")
        case .fr: return iosPickText(lang, zhTW: "法文", en: "French", ja: "フランス語", ko: "프랑스어", zhCN: "法文")
        case .de: return iosPickText(lang, zhTW: "德文", en: "German", ja: "ドイツ語", ko: "독일어", zhCN: "德文")
        case .es: return iosPickText(lang, zhTW: "西班牙文", en: "Spanish", ja: "スペイン語", ko: "스페인어", zhCN: "西班牙文")
        case .it: return iosPickText(lang, zhTW: "義大利文", en: "Italian", ja: "イタリア語", ko: "이탈리아어", zhCN: "意大利文")
        case .la: return iosPickText(lang, zhTW: "拉丁文（聖歌/古典）", en: "Latin (Chant/Classical)", ja: "ラテン語（聖歌・古典）", ko: "라틴어 (성가/고전)", zhCN: "拉丁文（圣歌/古典）")
        case .pt: return iosPickText(lang, zhTW: "葡萄牙文", en: "Portuguese", ja: "ポルトガル語", ko: "포르투갈어", zhCN: "葡萄牙文")
        case .nl: return iosPickText(lang, zhTW: "荷蘭文", en: "Dutch", ja: "オランダ語", ko: "네덜란드어", zhCN: "荷兰文")
        case .pl: return iosPickText(lang, zhTW: "波蘭文", en: "Polish", ja: "ポーランド語", ko: "폴란드어", zhCN: "波兰文")
        case .el: return iosPickText(lang, zhTW: "希臘文", en: "Greek", ja: "ギリシャ語", ko: "그리스어", zhCN: "希腊文")
        case .vi: return iosPickText(lang, zhTW: "越南文", en: "Vietnamese", ja: "ベトナム語", ko: "베트남어", zhCN: "越南文")
        case .ar: return iosPickText(lang, zhTW: "阿拉伯文", en: "Arabic", ja: "アラビア語", ko: "아랍어", zhCN: "阿拉伯文")
        }
    }
}

public extension InputMode {
    func displayName(in lang: IOSResolvedLanguage) -> String {
        switch self {
        case .systemAudio: return iosPickText(lang, zhTW: "跨 App 螢幕廣播", en: "Cross-App Broadcast", ja: "他アプリ音声ブロードキャスト", ko: "다른 앱 화면 방송", zhCN: "跨 App 屏幕广播")
        case .microphone: return iosPickText(lang, zhTW: "麥克風即時收音", en: "Live Microphone", ja: "マイクリアルタイム", ko: "마이크 실시간 입력", zhCN: "麦克风实时收音")
        case .mediaFile: return iosPickText(lang, zhTW: "影片／音檔模式", en: "Media File Mode", ja: "動画・音声ファイル", ko: "영상/오디오 파일", zhCN: "视频／音频模式")
        }
    }

    func shortLabel(in lang: IOSResolvedLanguage) -> String {
        switch self {
        case .systemAudio: return iosPickText(lang, zhTW: "跨 App", en: "Broadcast", ja: "他アプリ", ko: "화면 방송", zhCN: "跨 App")
        case .microphone: return iosPickText(lang, zhTW: "麥克風", en: "Mic", ja: "マイク", ko: "마이크", zhCN: "麦克风")
        case .mediaFile: return iosPickText(lang, zhTW: "影片／音檔", en: "Media", ja: "メディア", ko: "미디어", zhCN: "视频／音频")
        }
    }
}

public extension IOSModelVariant {
    func displayName(in lang: IOSResolvedLanguage) -> String {
        switch self {
        case .nanoInt8: return "Cohere Transcribe 2.0 Nano (450M INT8)"
        case .fullInt8: return "Cohere Transcribe 2.0 Full (2.1B INT8)"
        case .customLocal: return iosPickText(lang, zhTW: "自訂本地模型資料夾", en: "Custom Local Model Folder", ja: "カスタムローカルモデルフォルダ", ko: "사용자 지정 모델 폴더", zhCN: "自定义本地模型文件夹")
        }
    }

    func subtitle(in lang: IOSResolvedLanguage) -> String {
        switch self {
        case .nanoInt8: return iosPickText(lang, zhTW: "推薦預設 • 約 955 MB • 低延遲適合所有 iPhone / iPad", en: "Default • ~955 MB • Low latency for all iPhone / iPad", ja: "推奨既定 • 約 955 MB • 全機種で低遅延動作", ko: "기본 권장 • 약 955 MB • 모든 iPhone/iPad 저지연", zhCN: "推荐默认 • 约 955 MB • 低延迟适合所有 iPhone / iPad")
        case .fullInt8: return iosPickText(lang, zhTW: "最高精準度 • 約 2.91 GB • 僅建議 12–16 GB RAM iPad Pro", en: "Highest accuracy • ~2.91 GB • 12–16 GB RAM iPad Pro", ja: "最高精度 • 約 2.91 GB • 12–16 GB RAM iPad Pro 推奨", ko: "최고 정확도 • 약 2.91 GB • 12–16 GB RAM iPad Pro", zhCN: "最高精准度 • 约 2.91 GB • 仅建议 12–16 GB RAM iPad Pro")
        case .customLocal: return iosPickText(lang, zhTW: "透過「檔案」App 匯入已下載的 ONNX 模型資料夾", en: "Import an ONNX model folder via the Files app", ja: "「ファイル」アプリから ONNX フォルダをインポート", ko: "'파일' 앱에서 다운로드한 ONNX 폴더 가져오기", zhCN: "通过「文件」App 导入已下载的 ONNX 模型文件夹")
        }
    }
}

public extension IOSExecutionProvider {
    func displayName(in lang: IOSResolvedLanguage) -> String {
        switch self {
        case .cpu: return iosPickText(lang, zhTW: "CPU 多核心（推薦／最穩定）", en: "CPU Multi-Core (Recommended)", ja: "CPU マルチコア（推奨・安定）", ko: "CPU 멀티코어 (권장/안정)", zhCN: "CPU 多核心（推荐／最稳定）")
        case .coreml: return iosPickText(lang, zhTW: "CoreML（ANE / GPU 加速）", en: "CoreML (ANE / GPU)", ja: "CoreML（ANE / GPU 加速）", ko: "CoreML (ANE / GPU 가속)", zhCN: "CoreML（ANE / GPU 加速）")
        case .xnnpack: return iosPickText(lang, zhTW: "XNNPACK（ARM NEON 加速）", en: "XNNPACK (ARM NEON)", ja: "XNNPACK（ARM NEON 加速）", ko: "XNNPACK (ARM NEON 가속)", zhCN: "XNNPACK（ARM NEON 加速）")
        }
    }

    func description(in lang: IOSResolvedLanguage) -> String {
        switch self {
        case .cpu: return iosPickText(lang, zhTW: "全機型穩定相容，Nano 與 Full 模型皆可流暢運作", en: "Stable across all devices for Nano and Full models", ja: "全機種で Nano / Full モデルが安定動作", ko: "모든 기기에서 Nano/Full 모델 안정 동작", zhCN: "全机型稳定兼容，Nano 与 Full 模型皆可流畅运行")
        case .coreml: return iosPickText(lang, zhTW: "透過 Neural Engine 加速相容子圖；不支援算子自動回退 CPU", en: "Uses Neural Engine for supported ops with CPU fallback", ja: "Neural Engine 加速（非対応演算は CPU に切替）", ko: "Neural Engine 가속 (미지원 시 CPU 전환)", zhCN: "通过 Neural Engine 加速兼容子图；不支持算子自动回退 CPU")
        case .xnnpack: return iosPickText(lang, zhTW: "使用 ARM SIMD 最佳化算子；若未啟用自動回退 CPU", en: "ARM SIMD optimized kernels with CPU fallback", ja: "ARM SIMD 最適化（非対応時は CPU へ）", ko: "ARM SIMD 최적화 커널 (미지원 시 CPU 전환)", zhCN: "使用 ARM SIMD 优化算子；若未启用自动回退 CPU")
        }
    }
}

public extension IOSTranslatorBackend {
    func displayName(in lang: IOSResolvedLanguage) -> String {
        switch self {
        case .marianMt: return iosPickText(lang, zhTW: "MarianMT 離線神經翻譯（主力推薦 • 極速免網路）", en: "MarianMT Offline MT (Primary • Ultra Fast)", ja: "MarianMT オフライン（推奨・超高速）", ko: "MarianMT 오프라인 (기본 권장 • 초고속)", zhCN: "MarianMT 离线神经翻译（主力推荐 • 极速免网络）")
        case .localQwen: return iosPickText(lang, zhTW: "本機 Qwen3.5 離線 LLM（一鍵下載 • 高準確度・較吃算力）", en: "On-Device Qwen3.5 LLM (Direct Download • Heavy Compute)", ja: "ローカル Qwen3.5 LLM（直接DL・高精度）", ko: "온디바이스 Qwen3.5 LLM (직접 다운로드 • 고정밀)", zhCN: "本地 Qwen3.5 离线 LLM（一键下载 • 高准确度・较吃算力）")
        case .hybridDirect: return iosPickText(lang, zhTW: "混合智慧直譯（Google 線上 + MarianMT / Apple 備援）", en: "Hybrid (Google Direct + MarianMT / Apple fallback)", ja: "ハイブリッド（Google + MarianMT/Apple 予備）", ko: "하이브리드 (Google + MarianMT/Apple 백업)", zhCN: "混合智能直译（Google 在线 + MarianMT / Apple 备用）")
        case .appleOffline: return iosPickText(lang, zhTW: "Apple 原生離線翻譯（iOS 18+ 免網路）", en: "Apple Native Offline Translation (iOS 18+)", ja: "Apple ネイティブオフライン翻訳（iOS 18+）", ko: "Apple 기본 오프라인 번역 (iOS 18+)", zhCN: "Apple 原生离线翻译（iOS 18+ 免网络）")
        case .customApi: return iosPickText(lang, zhTW: "自訂 OpenAI / Ollama API（選用）", en: "Custom OpenAI / Ollama API (Optional)", ja: "カスタム OpenAI / Ollama API（任意）", ko: "사용자 지정 OpenAI / Ollama API (선택)", zhCN: "自定义 OpenAI / Ollama API（选用）")
        }
    }
}

public extension PiPSubtitleAspectPreset {
    func displayName(in lang: IOSResolvedLanguage) -> String {
        switch self {
        case .ultraSlim: return iosPickText(lang, zhTW: "超扁長條（1280×104 • 最小遮擋）", en: "Ultra Slim (1280×104 • Minimal)", ja: "超スリム（1280×104・最小干渉）", ko: "초슬림 와이드 (1280×104 • 최소 가림)", zhCN: "超扁长条（1280×104 • 最小遮挡）")
        case .slimWide: return iosPickText(lang, zhTW: "扁長字幕條（1280×136 • 推薦預設）", en: "Slim Wide (1280×136 • Default)", ja: "スリムワイド（1280×136・推奨）", ko: "슬림 와이드 (1280×136 • 기본 권장)", zhCN: "扁长字幕条（1280×136 • 推荐默认）")
        case .standard: return iosPickText(lang, zhTW: "標準寬條（1080×168 • 雙行寬裕）", en: "Standard Wide (1080×168 • Spacious)", ja: "標準ワイド（1080×168・2行余裕）", ko: "표준 와이드 (1080×168 • 2줄 여유)", zhCN: "标准宽条（1080×168 • 双行宽裕）")
        }
    }
}

public extension IOSMarianModelPack {
    func displayName(in lang: IOSResolvedLanguage) -> String {
        switch self {
        case .enZh: return iosPickText(lang, zhTW: "英文 → 中文（主力推薦）", en: "English → Chinese (Recommended)", ja: "英語 → 中国語（推奨）", ko: "영어 → 중국어 (권장)", zhCN: "英文 → 中文（主力推荐）")
        case .zhEn: return iosPickText(lang, zhTW: "中文 → 英文（主力推薦）", en: "Chinese → English (Recommended)", ja: "中国語 → 英語（推奨）", ko: "중국어 → 영어 (권장)", zhCN: "中文 → 英文（主力推荐）")
        case .mulEn: return iosPickText(lang, zhTW: "多語言 → 英文（樞紐必備）", en: "Multilingual → English (Pivot Hub)", ja: "多言語 → 英語（中継必須）", ko: "다국어 → 영어 (피벗 필수)", zhCN: "多语言 → 英文（枢纽必备）")
        case .enMul: return iosPickText(lang, zhTW: "英文 → 多語言（13 語擴充）", en: "English → Multilingual (13 Languages)", ja: "英語 → 多言語（13言語拡張）", ko: "영어 → 다국어 (13개 언어)", zhCN: "英文 → 多语言（13 语扩展）")
        case .jaEn: return iosPickText(lang, zhTW: "日文 → 英文（日語專精）", en: "Japanese → English (Specialized)", ja: "日本語 → 英語（高精度）", ko: "일본어 → 영어 (특화)", zhCN: "日文 → 英文（日语专精）")
        case .koEn: return iosPickText(lang, zhTW: "韓文 → 英文（韓語專精）", en: "Korean → English (Specialized)", ja: "韓国語 → 英語（高精度）", ko: "한국어 → 영어 (특화)", zhCN: "韩文 → 英文（韩语专精）")
        case .itEn: return iosPickText(lang, zhTW: "義大利文 → 英文（義語專精）", en: "Italian → English (Specialized)", ja: "イタリア語 → 英語（高精度）", ko: "이탈리아어 → 영어 (특화)", zhCN: "意大利文 → 英文（意语专精）")
        case .zhJa: return iosPickText(lang, zhTW: "中文 → 日文（單跳直譯）", en: "Chinese → Japanese (Direct)", ja: "中国語 → 日本語（直訳）", ko: "중국어 → 일본어 (직역)", zhCN: "中文 → 日文（单跳直译）")
        }
    }

    func subtitle(in lang: IOSResolvedLanguage) -> String {
        switch self {
        case .enZh: return iosPickText(lang, zhTW: "約 114 MB • 6 層極速神經翻譯 + OpenCC 繁中", en: "~114 MB • 6-layer fast MT + OpenCC Traditional", ja: "約 114 MB • 6層高速翻訳 + OpenCC 繁体字", ko: "약 114 MB • 6계층 고속 번역 + OpenCC 번체", zhCN: "约 114 MB • 6 层极速神经翻译 + OpenCC 繁中")
        case .zhEn: return iosPickText(lang, zhTW: "約 114 MB • 繁／簡中文極速翻成英文", en: "~114 MB • Fast Chinese to English offline MT", ja: "約 114 MB • 中国語→英語の高速オフライン翻訳", ko: "약 114 MB • 중국어→영어 고속 오프라인 번역", zhCN: "约 114 MB • 繁／简中文极速翻成英文")
        case .mulEn: return iosPickText(lang, zhTW: "約 112 MB • 支援日／韓／歐語翻英並串接英→中", en: "~112 MB • JA/KO/EU to EN (pivots to ZH)", ja: "約 112 MB • 日・韓・欧→英（英→中へ中継可）", ko: "약 112 MB • 일/한/유럽어→영 (영→중 피벗)", zhCN: "约 112 MB • 支持日／韩／欧语翻英并串联英→中")
        case .enMul: return iosPickText(lang, zhTW: "約 112 MB • 英翻日／法／德／西／義／越／阿等 13 語", en: "~112 MB • EN to 13 targets incl. JA/FR/DE/ES/VI/AR", ja: "約 112 MB • 英→日/仏/独/西/伊/越等13言語", ko: "약 112 MB • 영→일/불/독/서/이/베 등 13개 언어", zhCN: "约 112 MB • 英翻日／法／德／西／意／越／阿等 13 语")
        case .jaEn: return iosPickText(lang, zhTW: "約 110 MB • 日語高精度專包，串接英→中日翻中", en: "~110 MB • High-accuracy JA → EN pack", ja: "約 110 MB • 日本語高精度専用パック", ko: "약 110 MB • 일본어 고정밀 전용 팩", zhCN: "约 110 MB • 日语高精度专包，串联英→中日翻中")
        case .koEn: return iosPickText(lang, zhTW: "約 114 MB • 韓語高精度專包，串接英→中韓翻中", en: "~114 MB • High-accuracy KO → EN pack", ja: "約 114 MB • 韓国語高精度専用パック", ko: "약 114 MB • 한국어 고정밀 전용 팩", zhCN: "约 114 MB • 韩语高精度专包，串联英→中韩翻中")
        case .itEn: return iosPickText(lang, zhTW: "約 131 MB • 義語專包（修正 Vaticani 等誤譯），串接英→中", en: "~131 MB • Specialized IT → EN pack (pivots to ZH)", ja: "約 131 MB • イタリア語高精度専用パック", ko: "약 131 MB • 이탈리아어 고정밀 전용 팩", zhCN: "约 131 MB • 意语专包，串联英→中")
        case .zhJa: return iosPickText(lang, zhTW: "約 267 MB • tc-big 單跳直譯中→日，省去英文樞紐", en: "~267 MB • Direct ZH → JA tc-big model (no pivot)", ja: "約 267 MB • 英語中継なしの中→日ダイレクト翻訳", ko: "약 267 MB • 영어 피벗 없는 중→일 직역", zhCN: "约 267 MB • tc-big 单跳直译中→日，省去英文枢纽")
        }
    }

    func shortBadge(in lang: IOSResolvedLanguage) -> String {
        switch self {
        case .enZh: return iosPickText(lang, zhTW: "MarianMT 英→中", en: "MarianMT EN→ZH", ja: "MarianMT 英→中", ko: "MarianMT 영→중", zhCN: "MarianMT 英→中")
        case .zhEn: return iosPickText(lang, zhTW: "MarianMT 中→英", en: "MarianMT ZH→EN", ja: "MarianMT 中→英", ko: "MarianMT 중→영", zhCN: "MarianMT 中→英")
        case .mulEn: return iosPickText(lang, zhTW: "MarianMT 多語→英", en: "MarianMT MUL→EN", ja: "MarianMT 多→英", ko: "MarianMT 다→영", zhCN: "MarianMT 多语→英")
        case .enMul: return iosPickText(lang, zhTW: "MarianMT 英→多語", en: "MarianMT EN→MUL", ja: "MarianMT 英→多", ko: "MarianMT 영→다", zhCN: "MarianMT 英→多语")
        case .jaEn: return iosPickText(lang, zhTW: "MarianMT 日→英", en: "MarianMT JA→EN", ja: "MarianMT 日→英", ko: "MarianMT 일→영", zhCN: "MarianMT 日→英")
        case .koEn: return iosPickText(lang, zhTW: "MarianMT 韓→英", en: "MarianMT KO→EN", ja: "MarianMT 韓→英", ko: "MarianMT 한→영", zhCN: "MarianMT 韩→英")
        case .itEn: return iosPickText(lang, zhTW: "MarianMT 義→英", en: "MarianMT IT→EN", ja: "MarianMT 伊→英", ko: "MarianMT 이→영", zhCN: "MarianMT 意→英")
        case .zhJa: return iosPickText(lang, zhTW: "MarianMT 中→日", en: "MarianMT ZH→JA", ja: "MarianMT 中→日", ko: "MarianMT 중→일", zhCN: "MarianMT 中→日")
        }
    }
}

public extension IOSQwenModelVariant {
    func displayName(in lang: IOSResolvedLanguage) -> String {
        switch self {
        case .qwen35_08B: return iosPickText(lang, zhTW: "Qwen3.5 0.8B (Q4_K_M 輕量精準)", en: "Qwen3.5 0.8B (Q4_K_M Compact)", ja: "Qwen3.5 0.8B (Q4_K_M 軽量・高精度)", ko: "Qwen3.5 0.8B (Q4_K_M 경량 고정밀)", zhCN: "Qwen3.5 0.8B (Q4_K_M 轻量精准)")
        case .qwen35_2B: return iosPickText(lang, zhTW: "Qwen3.5 2B (Q4_K_M 高精準旗艦)", en: "Qwen3.5 2B (Q4_K_M Flagship)", ja: "Qwen3.5 2B (Q4_K_M 最高精度)", ko: "Qwen3.5 2B (Q4_K_M 고정밀 플래그십)", zhCN: "Qwen3.5 2B (Q4_K_M 高精准旗舰)")
        case .customGguf: return iosPickText(lang, zhTW: "自訂本地 GGUF 模型檔案", en: "Custom Local GGUF File", ja: "カスタムローカル GGUF", ko: "사용자 지정 로컬 GGUF", zhCN: "自定义本地 GGUF 模型文件")
        }
    }

    func shortBadge(in lang: IOSResolvedLanguage) -> String {
        switch self {
        case .qwen35_08B: return "Qwen3.5 0.8B"
        case .qwen35_2B: return "Qwen3.5 2B"
        case .customGguf: return iosPickText(lang, zhTW: "自訂 GGUF", en: "Custom GGUF", ja: "カスタム GGUF", ko: "커스텀 GGUF", zhCN: "自定义 GGUF")
        }
    }

    func subtitle(in lang: IOSResolvedLanguage) -> String {
        switch self {
        case .qwen35_08B: return iosPickText(lang, zhTW: "語意準確、支援多語 • 約 508 MB • 較吃算力與電量（支援 Metal GPU）", en: "Accurate multilingual • ~508 MB • Heavy compute/power (Metal GPU)", ja: "高精度・多言語 • 約 508 MB • 高負荷（Metal GPU 対応）", ko: "정확한 다국어 • 약 508 MB • 높은 연산/전력 (Metal GPU)", zhCN: "语义准确、支持多语 • 约 508 MB • 较吃算力与电量（支持 Metal GPU）")
        case .qwen35_2B: return iosPickText(lang, zhTW: "翻譯最自然準確，非常吃算力與記憶體 • 約 1.19 GB（建議 8GB+ RAM iPad）", en: "Most natural accuracy, very heavy compute/RAM • ~1.19 GB (8GB+ iPad)", ja: "最も自然・最高精度、高負荷 • 約 1.19 GB（8GB+ iPad 推奨）", ko: "가장 자연스러운 정확도, 고부하 • 약 1.19 GB (8GB+ iPad 권장)", zhCN: "翻译最自然准确，非常吃算力与内存 • 约 1.19 GB（建议 8GB+ RAM iPad）")
        case .customGguf: return iosPickText(lang, zhTW: "從「檔案」App 匯入自行準備的 .gguf 模型（免設 API）", en: "Import your own .gguf file from Files (no API needed)", ja: "「ファイル」から独自の .gguf をインポート", ko: "'파일' 앱에서 .gguf 모델 가져오기 (API 불필요)", zhCN: "从「文件」App 导入自行准备的 .gguf 模型（免设 API）")
        }
    }
}
