#import "CohereLlamaBridge.h"
#import <TargetConditionals.h>

#if !TARGET_OS_SIMULATOR
#include <llama.h>
#endif

#include <algorithm>
#include <chrono>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>

static NSString * const kCohereLlamaErrorDomain = @"com.cohere.transcribe.llama";

namespace {

NSError *MakeLlamaError(NSInteger code, NSString *message) {
    return [NSError errorWithDomain:kCohereLlamaErrorDomain
                               code:code
                           userInfo:@{ NSLocalizedDescriptionKey: message ?: @"llama.cpp 發生未知錯誤" }];
}

#if !TARGET_OS_SIMULATOR
/// Returns the largest prefix length of `bytes` that ends on a valid UTF-8 codepoint boundary.
size_t ValidUtf8PrefixLength(const std::string &bytes) {
    const size_t n = bytes.size();
    if (n == 0) return 0;

    // Inspect at most the last 4 bytes for a trailing incomplete UTF-8 sequence.
    size_t i = n;
    size_t back = 0;
    while (i > 0 && back < 4) {
        unsigned char c = static_cast<unsigned char>(bytes[i - 1]);
        if ((c & 0x80) == 0) {
            return n; // Ends with ASCII byte
        }
        if ((c & 0xC0) == 0xC0) {
            // Found leading byte of last multi-byte sequence at index i - 1
            size_t expected = 0;
            if ((c & 0xE0) == 0xC0) expected = 2;
            else if ((c & 0xF0) == 0xE0) expected = 3;
            else if ((c & 0xF8) == 0xF0) expected = 4;
            else return i - 1;

            size_t actual = n - (i - 1);
            return (actual >= expected) ? n : (i - 1);
        }
        --i;
        ++back;
    }
    return (n > back) ? (n - back) : 0;
}

NSString *Utf8PrefixToNSString(const std::string &bytes) {
    const size_t validLen = ValidUtf8PrefixLength(bytes);
    if (validLen == 0) return @"";
    NSString *str = [[NSString alloc] initWithBytes:bytes.data()
                                             length:validLen
                                           encoding:NSUTF8StringEncoding];
    return str ?: @"";
}

bool ContainsStopString(const std::string &text, const std::vector<std::string> &stops, size_t &cutPosOut) {
    for (const auto &s : stops) {
        if (s.empty()) continue;
        size_t pos = text.find(s);
        if (pos != std::string::npos) {
            cutPosOut = pos;
            return true;
        }
    }
    return false;
}

bool HasTrailingParagraphBreak(const std::string &text, size_t &cutPosOut) {
    size_t firstNonWs = text.find_first_not_of(" \t\r\n");
    if (firstNonWs == std::string::npos) return false;
    size_t dblNl = text.find("\n\n", firstNonWs);
    if (dblNl != std::string::npos) {
        cutPosOut = dblNl;
        return true;
    }
    size_t dblCrNl = text.find("\r\n\r\n", firstNonWs);
    if (dblCrNl != std::string::npos) {
        cutPosOut = dblCrNl;
        return true;
    }
    return false;
}
#endif

} // namespace

@interface CohereLlamaSession () {
    std::mutex _mutex;
#if !TARGET_OS_SIMULATOR
    struct llama_model *_model;
    struct llama_context *_ctx;
#endif
    BOOL _closed;
    BOOL _usingMetal;
    NSString *_backendLabel;
}
@end

@implementation CohereLlamaSession

@synthesize backendLabel = _backendLabel;
@synthesize usingMetal = _usingMetal;

- (nullable instancetype)initWithModelPath:(NSString *)modelPath
                                   threads:(NSInteger)threads
                                  useMetal:(BOOL)useMetal
                               contextSize:(NSInteger)contextSize
                                     error:(NSError * _Nullable * _Nullable)error {
    self = [super init];
    if (!self) return nil;

#if TARGET_OS_SIMULATOR
    (void)modelPath;
    (void)threads;
    (void)useMetal;
    (void)contextSize;
    if (error) {
        *error = MakeLlamaError(10, @"本機 llama.cpp 推論僅支援實機 arm64 iPhone / iPad");
    }
    return nil;
#else
    static dispatch_once_t onceToken;
    dispatch_once(&onceToken, ^{
        llama_backend_init();
    });

    if (modelPath.length == 0 || ![[NSFileManager defaultManager] fileExistsAtPath:modelPath]) {
        if (error) {
            *error = MakeLlamaError(1, [NSString stringWithFormat:@"找不到 GGUF 模型檔案：%@", modelPath ?: @""]);
        }
        return nil;
    }

    const int32_t safeThreads = static_cast<int32_t>(std::max<NSInteger>(1, std::min<NSInteger>(8, threads)));
    const uint32_t safeCtx = static_cast<uint32_t>(std::max<NSInteger>(256, std::min<NSInteger>(2048, contextSize)));

    auto loadWithGpuLayers = [&](int32_t gpuLayers) -> bool {
        struct llama_model_params mparams = llama_model_default_params();
        mparams.n_gpu_layers = gpuLayers;

        struct llama_model *m = llama_model_load_from_file(modelPath.UTF8String, mparams);
        if (!m) {
            return false;
        }

        struct llama_context_params cparams = llama_context_default_params();
        cparams.n_ctx = safeCtx;
        cparams.n_batch = 256;
        cparams.n_ubatch = 256;
        cparams.n_threads = safeThreads;
        cparams.n_threads_batch = safeThreads;
        cparams.no_perf = true;

        struct llama_context *c = llama_init_from_model(m, cparams);
        if (!c) {
            llama_model_free(m);
            return false;
        }

        _model = m;
        _ctx = c;
        return true;
    };

    BOOL loaded = NO;
    if (useMetal) {
        // Negative value offloads all layers to Metal GPU in llama.cpp b13373+
        loaded = loadWithGpuLayers(-1);
        if (loaded) {
            _usingMetal = YES;
            _backendLabel = [NSString stringWithFormat:@"Metal GPU + %dT", safeThreads];
        }
    }
    if (!loaded) {
        loaded = loadWithGpuLayers(0);
        if (loaded) {
            _usingMetal = NO;
            _backendLabel = [NSString stringWithFormat:@"%dT CPU", safeThreads];
        }
    }

    if (!loaded) {
        if (error) {
            *error = MakeLlamaError(2, @"無法載入 GGUF 模型（可能檔案損毀或裝置記憶體不足）");
        }
        return nil;
    }

    _closed = NO;
    return self;
#endif
}

- (nullable NSString *)generateWithPrompt:(NSString *)prompt
                                maxTokens:(NSInteger)maxTokens
                                timeoutMs:(NSInteger)timeoutMs
                              stopStrings:(NSArray<NSString *> *)stopStrings
                              cancelCheck:(nullable CohereLlamaCancelCheck)cancelCheck
                           onPartialText:(nullable CohereLlamaPartialHandler)onPartialText
                                    error:(NSError * _Nullable * _Nullable)error {
#if TARGET_OS_SIMULATOR
    (void)prompt;
    (void)maxTokens;
    (void)timeoutMs;
    (void)stopStrings;
    (void)cancelCheck;
    (void)onPartialText;
    if (error) *error = MakeLlamaError(10, @"本機 llama.cpp 推論僅支援實機 arm64 iPhone / iPad");
    return nil;
#else
    std::lock_guard<std::mutex> lock(_mutex);
    if (_closed || _model == nullptr || _ctx == nullptr) {
        if (error) *error = MakeLlamaError(3, @"本機 Qwen 模型工作階段已關閉");
        return nil;
    }

    const char *promptUtf8 = prompt.UTF8String;
    if (promptUtf8 == nullptr || promptUtf8[0] == '\0') {
        return @"";
    }
    const int32_t promptLen = static_cast<int32_t>(std::strlen(promptUtf8));
    const struct llama_vocab *vocab = llama_model_get_vocab(_model);

    // Clear KV / recurrent state (important for Qwen3.5 linear-attention / delta-net layers)
    llama_memory_clear(llama_get_memory(_ctx), true);

    // 1. Tokenize prompt (add BOS if model requires it, parse special chat tokens)
    int32_t nTokensNeeded = -llama_tokenize(vocab, promptUtf8, promptLen, nullptr, 0, true, true);
    if (nTokensNeeded <= 0) {
        if (error) *error = MakeLlamaError(4, @"無法對翻譯提示詞進行分詞");
        return nil;
    }

    const int32_t ctxLimit = static_cast<int32_t>(llama_n_ctx(_ctx));
    const int32_t maxPromptTokens = std::max<int32_t>(32, ctxLimit - 48);
    std::vector<llama_token> promptTokens(static_cast<size_t>(nTokensNeeded));
    int32_t nPrompt = llama_tokenize(
        vocab,
        promptUtf8,
        promptLen,
        promptTokens.data(),
        static_cast<int32_t>(promptTokens.size()),
        true,
        true
    );
    if (nPrompt <= 0) {
        if (error) *error = MakeLlamaError(5, @"分詞失敗");
        return nil;
    }
    if (nPrompt > maxPromptTokens) {
        nPrompt = maxPromptTokens;
        promptTokens.resize(static_cast<size_t>(nPrompt));
    }

    // 2. Evaluate prompt in batches
    const int32_t batchSize = std::max<int32_t>(32, static_cast<int32_t>(llama_n_batch(_ctx)));
    for (int32_t offset = 0; offset < nPrompt; offset += batchSize) {
        if (cancelCheck && cancelCheck()) {
            if (error) *error = MakeLlamaError(6, @"翻譯已取消");
            return nil;
        }
        const int32_t chunk = std::min<int32_t>(batchSize, nPrompt - offset);
        struct llama_batch batch = llama_batch_get_one(promptTokens.data() + offset, chunk);
        if (llama_decode(_ctx, batch) != 0) {
            if (error) *error = MakeLlamaError(7, @"模型提示詞預處理（Prefill）失敗");
            return nil;
        }
    }

    // 3. Configure deterministic greedy + mild repetition penalty sampler
    struct llama_sampler *sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(
        sampler,
        llama_sampler_init_penalties(llama_vocab_n_tokens(vocab), 32, 1.05f, 0.0f, 0.0f)
    );
    llama_sampler_chain_add(sampler, llama_sampler_init_greedy());

    std::vector<std::string> stopsUtf8;
    stopsUtf8.reserve(stopStrings.count);
    for (NSString *s in stopStrings) {
        if (s.length > 0 && s.UTF8String != nullptr) {
            stopsUtf8.emplace_back(s.UTF8String);
        }
    }

    const int32_t remainingCtx = std::max<int32_t>(16, ctxLimit - nPrompt - 2);
    const int32_t tokenBudget = std::min<int32_t>(
        remainingCtx,
        static_cast<int32_t>(std::max<NSInteger>(16, std::min<NSInteger>(256, maxTokens)))
    );

    const auto startTime = std::chrono::steady_clock::now();
    const int64_t effectiveTimeoutMs = std::max<int64_t>(500, static_cast<int64_t>(timeoutMs));
    auto lastEmitTime = startTime;
    size_t lastEmittedBytes = 0;

    std::string generated;
    generated.reserve(512);
    char pieceBuf[256];

    for (int32_t step = 0; step < tokenBudget; ++step) {
        if (cancelCheck && cancelCheck()) {
            break;
        }
        const auto now = std::chrono::steady_clock::now();
        const int64_t elapsedMs = std::chrono::duration_cast<std::chrono::milliseconds>(now - startTime).count();
        if (elapsedMs >= effectiveTimeoutMs) {
            break;
        }

        llama_token token = llama_sampler_sample(sampler, _ctx, -1);
        if (llama_vocab_is_eog(vocab, token)) {
            break;
        }
        llama_sampler_accept(sampler, token);

        int32_t pieceLen = llama_token_to_piece(vocab, token, pieceBuf, static_cast<int32_t>(sizeof(pieceBuf)), 0, true);
        if (pieceLen < 0) {
            std::vector<char> largeBuf(static_cast<size_t>(-pieceLen) + 1);
            int32_t retryLen = llama_token_to_piece(vocab, token, largeBuf.data(), static_cast<int32_t>(largeBuf.size()), 0, true);
            if (retryLen > 0) {
                generated.append(largeBuf.data(), static_cast<size_t>(retryLen));
            }
        } else if (pieceLen > 0) {
            generated.append(pieceBuf, static_cast<size_t>(pieceLen));
        }

        size_t stopCut = std::string::npos;
        if (ContainsStopString(generated, stopsUtf8, stopCut)) {
            generated.resize(stopCut);
            break;
        }
        if (HasTrailingParagraphBreak(generated, stopCut)) {
            generated.resize(stopCut);
            break;
        }

        if (onPartialText) {
            const int64_t sinceEmitMs = std::chrono::duration_cast<std::chrono::milliseconds>(now - lastEmitTime).count();
            if (lastEmittedBytes == 0 || generated.size() >= lastEmittedBytes + 6 || sinceEmitMs >= 65) {
                NSString *partial = Utf8PrefixToNSString(generated);
                if (partial.length > 0) {
                    onPartialText(partial);
                    lastEmittedBytes = generated.size();
                    lastEmitTime = now;
                }
            }
        }

        struct llama_batch nextBatch = llama_batch_get_one(&token, 1);
        if (llama_decode(_ctx, nextBatch) != 0) {
            break;
        }
    }

    llama_sampler_free(sampler);

    NSString *finalText = Utf8PrefixToNSString(generated);
    if (onPartialText && finalText.length > 0) {
        onPartialText(finalText);
    }
    return finalText;
#endif
}

- (void)close {
    std::lock_guard<std::mutex> lock(_mutex);
    if (_closed) return;
    _closed = YES;
#if !TARGET_OS_SIMULATOR
    if (_ctx != nullptr) {
        llama_free(_ctx);
        _ctx = nullptr;
    }
    if (_model != nullptr) {
        llama_model_free(_model);
        _model = nullptr;
    }
#endif
}

- (void)dealloc {
    [self close];
}

@end
