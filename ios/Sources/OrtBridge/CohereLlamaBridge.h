#import <Foundation/Foundation.h>

NS_ASSUME_NONNULL_BEGIN

typedef void (^CohereLlamaPartialHandler)(NSString *partialText);
typedef BOOL (^CohereLlamaCancelCheck)(void);

/// Lightweight Objective-C++ wrapper around `llama.cpp` (`llama.xcframework`)
/// for on-device Qwen3.5 (0.8B / 2B) and custom GGUF translation on iOS / iPadOS.
@interface CohereLlamaSession : NSObject

@property (nonatomic, readonly, copy) NSString *backendLabel;
@property (nonatomic, readonly) BOOL usingMetal;

- (nullable instancetype)initWithModelPath:(NSString *)modelPath
                                   threads:(NSInteger)threads
                                  useMetal:(BOOL)useMetal
                               contextSize:(NSInteger)contextSize
                                     error:(NSError * _Nullable * _Nullable)error
    NS_DESIGNATED_INITIALIZER
    NS_SWIFT_NAME(init(modelPath:threads:useMetal:contextSize:));

- (instancetype)init NS_UNAVAILABLE;

- (nullable NSString *)generateWithPrompt:(NSString *)prompt
                                maxTokens:(NSInteger)maxTokens
                                timeoutMs:(NSInteger)timeoutMs
                              stopStrings:(NSArray<NSString *> *)stopStrings
                              cancelCheck:(nullable CohereLlamaCancelCheck)cancelCheck
                           onPartialText:(nullable CohereLlamaPartialHandler)onPartialText
                                    error:(NSError * _Nullable * _Nullable)error
    NS_SWIFT_NAME(generate(prompt:maxTokens:timeoutMs:stopStrings:cancelCheck:onPartialText:));

- (void)close;

@end

NS_ASSUME_NONNULL_END
