#import "CohereOrtBridge.h"
#import "onnxruntime_c_api.h"

#if __has_include("coreml_provider_factory.h")
#import "coreml_provider_factory.h"
#define COHERE_HAS_COREML_EP 1
#else
#define COHERE_HAS_COREML_EP 0
#endif

#include <algorithm>
#include <mutex>
#include <string>
#include <vector>

static NSString * const kCohereOrtErrorDomain = @"com.cohere.transcribe.ort";

static const OrtApi *CohereGetOrtApi(void) {
    static const OrtApi *sApi = nullptr;
    static dispatch_once_t onceToken;
    dispatch_once(&onceToken, ^{
        const OrtApiBase *base = OrtGetApiBase();
        if (base != nullptr) {
            sApi = base->GetApi(ORT_API_VERSION);
        }
    });
    return sApi;
}

static NSError *CohereMakeOrtError(NSString *message, NSInteger code) {
    return [NSError errorWithDomain:kCohereOrtErrorDomain
                               code:code
                           userInfo:@{NSLocalizedDescriptionKey: message ?: @"ONNX Runtime error"}];
}

static BOOL CohereCheckStatus(OrtStatus *status, NSError **error) {
    if (status == nullptr) {
        return YES;
    }
    const OrtApi *api = CohereGetOrtApi();
    const char *msg = api ? api->GetErrorMessage(status) : "ONNX Runtime error";
    int code = api ? (int)api->GetErrorCode(status) : -1;
    NSString *nsMsg = msg ? [NSString stringWithUTF8String:msg] : @"ONNX Runtime error";
    if (api) {
        api->ReleaseStatus(status);
    }
    if (error) {
        *error = CohereMakeOrtError(nsMsg, code);
    }
    return NO;
}

static OrtEnv *CohereGetSharedEnv(NSError **error) {
    static OrtEnv *sEnv = nullptr;
    static NSString *sInitError = nil;
    static dispatch_once_t onceToken;
    dispatch_once(&onceToken, ^{
        const OrtApi *api = CohereGetOrtApi();
        if (!api) {
            sInitError = @"Failed to obtain ONNX Runtime OrtApi";
            return;
        }
        OrtStatus *status = api->CreateEnv(ORT_LOGGING_LEVEL_WARNING, "CohereTranscribeIOS", &sEnv);
        if (status != nullptr) {
            const char *msg = api->GetErrorMessage(status);
            sInitError = msg ? [NSString stringWithUTF8String:msg] : @"CreateEnv failed";
            api->ReleaseStatus(status);
            sEnv = nullptr;
        }
    });
    if (!sEnv && error) {
        *error = CohereMakeOrtError(sInitError ?: @"OrtEnv unavailable", -1);
    }
    return sEnv;
}

static OrtMemoryInfo *CohereGetCpuMemoryInfo(NSError **error) {
    static OrtMemoryInfo *sMemInfo = nullptr;
    static NSString *sMemError = nil;
    static dispatch_once_t onceToken;
    dispatch_once(&onceToken, ^{
        const OrtApi *api = CohereGetOrtApi();
        if (!api) {
            sMemError = @"OrtApi unavailable";
            return;
        }
        OrtStatus *status = api->CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &sMemInfo);
        if (status != nullptr) {
            const char *msg = api->GetErrorMessage(status);
            sMemError = msg ? [NSString stringWithUTF8String:msg] : @"CreateCpuMemoryInfo failed";
            api->ReleaseStatus(status);
            sMemInfo = nullptr;
        }
    });
    if (!sMemInfo && error) {
        *error = CohereMakeOrtError(sMemError ?: @"OrtMemoryInfo unavailable", -1);
    }
    return sMemInfo;
}

@interface CohereOrtTensor () {
@public
    OrtValue *_value;
    NSMutableData *_backingData;
    CohereOrtElementType _elementType;
    NSArray<NSNumber *> *_shape;
    NSInteger _elementCount;
}
- (nullable instancetype)initWithOwnedOrtValue:(OrtValue *)value error:(NSError **)error;
@end

@implementation CohereOrtTensor

- (CohereOrtElementType)elementType {
    return _elementType;
}

- (NSArray<NSNumber *> *)shape {
    return _shape;
}

- (NSInteger)elementCount {
    return _elementCount;
}

- (const float *)floatBytes {
    if (!_value || _elementType != CohereOrtElementTypeFloat32) {
        return nullptr;
    }
    const OrtApi *api = CohereGetOrtApi();
    void *ptr = nullptr;
    OrtStatus *status = api->GetTensorMutableData(_value, &ptr);
    if (status != nullptr) {
        api->ReleaseStatus(status);
        return nullptr;
    }
    return static_cast<const float *>(ptr);
}

- (const int32_t *)int32Bytes {
    if (!_value || _elementType != CohereOrtElementTypeInt32) {
        return nullptr;
    }
    const OrtApi *api = CohereGetOrtApi();
    void *ptr = nullptr;
    OrtStatus *status = api->GetTensorMutableData(_value, &ptr);
    if (status != nullptr) {
        api->ReleaseStatus(status);
        return nullptr;
    }
    return static_cast<const int32_t *>(ptr);
}

- (const int64_t *)int64Bytes {
    if (!_value || _elementType != CohereOrtElementTypeInt64) {
        return nullptr;
    }
    const OrtApi *api = CohereGetOrtApi();
    void *ptr = nullptr;
    OrtStatus *status = api->GetTensorMutableData(_value, &ptr);
    if (status != nullptr) {
        api->ReleaseStatus(status);
        return nullptr;
    }
    return static_cast<const int64_t *>(ptr);
}

+ (nullable instancetype)tensorWithRawData:(NSData *)data
                                     shape:(NSArray<NSNumber *> *)shape
                               onnxTypeInt:(ONNXTensorElementDataType)onnxType
                               elementType:(CohereOrtElementType)elementType
                               elementSize:(size_t)elemSize
                                     error:(NSError **)error {
    const OrtApi *api = CohereGetOrtApi();
    OrtMemoryInfo *memInfo = CohereGetCpuMemoryInfo(error);
    if (!api || !memInfo) {
        return nil;
    }

    std::vector<int64_t> dims;
    dims.reserve(shape.count);
    int64_t expectedCount = 1;
    for (NSNumber *n in shape) {
        int64_t d = n.longLongValue;
        if (d < 0) {
            if (error) {
                *error = CohereMakeOrtError(@"Negative tensor dimension is invalid", -2);
            }
            return nil;
        }
        dims.push_back(d);
        expectedCount *= d;
    }

    size_t expectedBytes = (size_t)expectedCount * elemSize;
    if (data.length < expectedBytes) {
        if (error) {
            NSString *msg = [NSString stringWithFormat:@"Tensor buffer too small: got %lu bytes, expected %zu bytes",
                             (unsigned long)data.length, expectedBytes];
            *error = CohereMakeOrtError(msg, -3);
        }
        return nil;
    }

    NSMutableData *mutableCopy = (expectedBytes > 0) ? [NSMutableData dataWithData:data] : [NSMutableData dataWithLength:1];
    OrtValue *val = nullptr;
    OrtStatus *status = api->CreateTensorWithDataAsOrtValue(
        memInfo,
        mutableCopy.mutableBytes,
        expectedBytes,
        dims.empty() ? nullptr : dims.data(),
        dims.size(),
        onnxType,
        &val
    );
    if (!CohereCheckStatus(status, error)) {
        return nil;
    }

    CohereOrtTensor *tensor = [[CohereOrtTensor alloc] init];
    tensor->_value = val;
    tensor->_backingData = mutableCopy;
    tensor->_elementType = elementType;
    tensor->_shape = [shape copy];
    tensor->_elementCount = (NSInteger)expectedCount;
    return tensor;
}

+ (nullable instancetype)tensorWithFloatData:(NSData *)data
                                       shape:(NSArray<NSNumber *> *)shape
                                       error:(NSError **)error {
    return [self tensorWithRawData:data
                             shape:shape
                       onnxTypeInt:ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT
                       elementType:CohereOrtElementTypeFloat32
                       elementSize:sizeof(float)
                             error:error];
}

+ (nullable instancetype)tensorWithInt32Data:(NSData *)data
                                       shape:(NSArray<NSNumber *> *)shape
                                       error:(NSError **)error {
    return [self tensorWithRawData:data
                             shape:shape
                       onnxTypeInt:ONNX_TENSOR_ELEMENT_DATA_TYPE_INT32
                       elementType:CohereOrtElementTypeInt32
                       elementSize:sizeof(int32_t)
                             error:error];
}

+ (nullable instancetype)tensorWithInt64Data:(NSData *)data
                                       shape:(NSArray<NSNumber *> *)shape
                                       error:(NSError **)error {
    return [self tensorWithRawData:data
                             shape:shape
                       onnxTypeInt:ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64
                       elementType:CohereOrtElementTypeInt64
                       elementSize:sizeof(int64_t)
                             error:error];
}

+ (nullable instancetype)tensorWithBoolData:(NSData *)data
                                      shape:(NSArray<NSNumber *> *)shape
                                      error:(NSError **)error {
    return [self tensorWithRawData:data
                             shape:shape
                       onnxTypeInt:ONNX_TENSOR_ELEMENT_DATA_TYPE_BOOL
                       elementType:CohereOrtElementTypeBool
                       elementSize:sizeof(bool)
                             error:error];
}

- (nullable instancetype)initWithOwnedOrtValue:(OrtValue *)value error:(NSError **)error {
    self = [super init];
    if (!self) {
        return nil;
    }
    _value = value;
    const OrtApi *api = CohereGetOrtApi();
    OrtTensorTypeAndShapeInfo *info = nullptr;
    if (!CohereCheckStatus(api->GetTensorTypeAndShape(value, &info), error)) {
        return nil;
    }

    ONNXTensorElementDataType onnxType = ONNX_TENSOR_ELEMENT_DATA_TYPE_UNDEFINED;
    size_t dimCount = 0;
    size_t elemCount = 0;
    BOOL ok = CohereCheckStatus(api->GetTensorElementType(info, &onnxType), error) &&
              CohereCheckStatus(api->GetDimensionsCount(info, &dimCount), error) &&
              CohereCheckStatus(api->GetTensorShapeElementCount(info, &elemCount), error);
    if (!ok) {
        api->ReleaseTensorTypeAndShapeInfo(info);
        return nil;
    }

    NSMutableArray<NSNumber *> *shapeArr = [NSMutableArray arrayWithCapacity:dimCount];
    if (dimCount > 0) {
        std::vector<int64_t> dims(dimCount, 0);
        if (!CohereCheckStatus(api->GetDimensions(info, dims.data(), dimCount), error)) {
            api->ReleaseTensorTypeAndShapeInfo(info);
            return nil;
        }
        for (size_t i = 0; i < dimCount; ++i) {
            [shapeArr addObject:@(dims[i])];
        }
    }
    api->ReleaseTensorTypeAndShapeInfo(info);

    switch (onnxType) {
        case ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT:
            _elementType = CohereOrtElementTypeFloat32;
            break;
        case ONNX_TENSOR_ELEMENT_DATA_TYPE_INT32:
            _elementType = CohereOrtElementTypeInt32;
            break;
        case ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64:
            _elementType = CohereOrtElementTypeInt64;
            break;
        case ONNX_TENSOR_ELEMENT_DATA_TYPE_BOOL:
            _elementType = CohereOrtElementTypeBool;
            break;
        default:
            _elementType = CohereOrtElementTypeUnknown;
            break;
    }
    _shape = [shapeArr copy];
    _elementCount = (NSInteger)elemCount;
    return self;
}

- (void)dealloc {
    if (_value != nullptr) {
        const OrtApi *api = CohereGetOrtApi();
        if (api) {
            api->ReleaseValue(_value);
        }
        _value = nullptr;
    }
    _backingData = nil;
}

@end

@implementation CohereOrtSession {
    OrtSession *_session;
    std::mutex _mutex;
    BOOL _closed;
    NSArray<NSString *> *_inputNames;
    NSArray<NSString *> *_outputNames;
    NSDictionary<NSString *, NSArray<NSNumber *> *> *_inputShapesByName;
    NSDictionary<NSString *, NSString *> *_customMetadata;
    NSString *_activeProviderLabel;
}

+ (NSString *)ortVersionString {
    const OrtApiBase *base = OrtGetApiBase();
    if (!base || !base->GetVersionString) {
        return @"unknown";
    }
    const char *v = base->GetVersionString();
    return v ? [NSString stringWithUTF8String:v] : @"unknown";
}

- (NSArray<NSString *> *)inputNames {
    return _inputNames;
}

- (NSArray<NSString *> *)outputNames {
    return _outputNames;
}

- (NSDictionary<NSString *, NSArray<NSNumber *> *> *)inputShapesByName {
    return _inputShapesByName;
}

- (NSDictionary<NSString *, NSString *> *)customMetadata {
    return _customMetadata ?: @{};
}

- (NSString *)activeProviderLabel {
    return _activeProviderLabel;
}

static OrtSessionOptions *CohereBuildOptions(NSInteger numThreads,
                                             BOOL allowSpinning,
                                             CohereOrtProvider provider,
                                             NSString **outLabel,
                                             NSError **error) {
    const OrtApi *api = CohereGetOrtApi();
    OrtSessionOptions *opts = nullptr;
    if (!CohereCheckStatus(api->CreateSessionOptions(&opts), error)) {
        return nullptr;
    }

    int clampedThreads = (int)std::max<NSInteger>(1, std::min<NSInteger>(16, numThreads));
    api->SetSessionExecutionMode(opts, ORT_SEQUENTIAL);
    api->SetIntraOpNumThreads(opts, clampedThreads);
    api->SetInterOpNumThreads(opts, 1);
    api->SetSessionGraphOptimizationLevel(opts, ORT_ENABLE_ALL);
    api->EnableMemPattern(opts);
    api->EnableCpuMemArena(opts);

    OrtStatus *s1 = api->AddSessionConfigEntry(opts, "session.intra_op.allow_spinning", allowSpinning ? "1" : "0");
    if (s1) api->ReleaseStatus(s1);
    OrtStatus *s2 = api->AddSessionConfigEntry(opts, "session.set_denormal_as_zero", "1");
    if (s2) api->ReleaseStatus(s2);

    NSString *label = @"CPU";
    if (provider == CohereOrtProviderCoreML) {
#if COHERE_HAS_COREML_EP
        OrtStatus *cmStatus = OrtSessionOptionsAppendExecutionProvider_CoreML(opts, COREML_FLAG_ENABLE_ON_SUBGRAPH);
        if (cmStatus == nullptr) {
            label = @"CoreML (ANE/GPU)";
        } else {
            api->ReleaseStatus(cmStatus);
            label = @"CPU (CoreML 不支援已回退)";
        }
#else
        label = @"CPU (未內建 CoreML EP)";
#endif
    } else if (provider == CohereOrtProviderXNNPACK) {
        std::string threadStr = std::to_string(clampedThreads);
        const char *keys[1] = {"intra_op_num_threads"};
        const char *vals[1] = {threadStr.c_str()};
        OrtStatus *xnStatus = api->SessionOptionsAppendExecutionProvider(opts, "XNNPACK", keys, vals, 1);
        if (xnStatus == nullptr) {
            label = @"XNNPACK";
        } else {
            api->ReleaseStatus(xnStatus);
            label = @"CPU (XNNPACK 不支援已回退)";
        }
    }

    if (outLabel) {
        *outLabel = label;
    }
    return opts;
}

- (nullable instancetype)initWithModelPath:(NSString *)modelPath
                                numThreads:(NSInteger)numThreads
                             allowSpinning:(BOOL)allowSpinning
                                  provider:(CohereOrtProvider)provider
                                     error:(NSError **)error {
    self = [super init];
    if (!self) {
        return nil;
    }
    const OrtApi *api = CohereGetOrtApi();
    OrtEnv *env = CohereGetSharedEnv(error);
    if (!api || !env) {
        return nil;
    }

    const char *cPath = modelPath.fileSystemRepresentation;
    NSString *label = @"CPU";
    OrtSessionOptions *opts = CohereBuildOptions(numThreads, allowSpinning, provider, &label, error);
    if (!opts) {
        return nil;
    }

    OrtSession *session = nullptr;
    NSError *createErr = nil;
    BOOL created = CohereCheckStatus(api->CreateSession(env, cPath, opts, &session), &createErr);
    api->ReleaseSessionOptions(opts);

    if (!created && provider != CohereOrtProviderCPU) {
        // Automatic graceful fallback to CPU
        NSString *fallbackReason = (provider == CohereOrtProviderCoreML) ? @"CPU (CoreML 回退)" : @"CPU (XNNPACK 回退)";
        OrtSessionOptions *cpuOpts = CohereBuildOptions(numThreads, allowSpinning, CohereOrtProviderCPU, nullptr, error);
        if (!cpuOpts) {
            return nil;
        }
        createErr = nil;
        created = CohereCheckStatus(api->CreateSession(env, cPath, cpuOpts, &session), &createErr);
        api->ReleaseSessionOptions(cpuOpts);
        label = fallbackReason;
    }

    if (!created || !session) {
        if (error) {
            *error = createErr ?: CohereMakeOrtError(@"Failed to create ONNX Runtime session", -10);
        }
        return nil;
    }

    _session = session;
    _activeProviderLabel = label;
    _closed = NO;

    if (![self populateMetadata:error]) {
        [self close];
        return nil;
    }
    return self;
}

- (BOOL)populateMetadata:(NSError **)error {
    const OrtApi *api = CohereGetOrtApi();
    OrtAllocator *allocator = nullptr;
    if (!CohereCheckStatus(api->GetAllocatorWithDefaultOptions(&allocator), error)) {
        return NO;
    }

    size_t inCount = 0;
    if (!CohereCheckStatus(api->SessionGetInputCount(_session, &inCount), error)) {
        return NO;
    }
    NSMutableArray<NSString *> *inNames = [NSMutableArray arrayWithCapacity:inCount];
    NSMutableDictionary<NSString *, NSArray<NSNumber *> *> *inShapes = [NSMutableDictionary dictionaryWithCapacity:inCount];

    for (size_t i = 0; i < inCount; ++i) {
        char *rawName = nullptr;
        if (!CohereCheckStatus(api->SessionGetInputName(_session, i, allocator, &rawName), error)) {
            return NO;
        }
        NSString *name = rawName ? [NSString stringWithUTF8String:rawName] : @"";
        if (rawName) {
            OrtStatus *freeStatus = api->AllocatorFree(allocator, rawName);
            if (freeStatus) api->ReleaseStatus(freeStatus);
        }
        [inNames addObject:name];

        OrtTypeInfo *typeInfo = nullptr;
        if (CohereCheckStatus(api->SessionGetInputTypeInfo(_session, i, &typeInfo), nullptr) && typeInfo != nullptr) {
            const OrtTensorTypeAndShapeInfo *tensorInfo = nullptr;
            if (CohereCheckStatus(api->CastTypeInfoToTensorInfo(typeInfo, &tensorInfo), nullptr) && tensorInfo != nullptr) {
                size_t dimCount = 0;
                if (CohereCheckStatus(api->GetDimensionsCount(tensorInfo, &dimCount), nullptr)) {
                    NSMutableArray<NSNumber *> *dimsArr = [NSMutableArray arrayWithCapacity:dimCount];
                    if (dimCount > 0) {
                        std::vector<int64_t> dims(dimCount, -1);
                        if (CohereCheckStatus(api->GetDimensions(tensorInfo, dims.data(), dimCount), nullptr)) {
                            for (size_t d = 0; d < dimCount; ++d) {
                                [dimsArr addObject:@(dims[d])];
                            }
                        }
                    }
                    inShapes[name] = [dimsArr copy];
                }
            }
            api->ReleaseTypeInfo(typeInfo);
        }
    }

    size_t outCount = 0;
    if (!CohereCheckStatus(api->SessionGetOutputCount(_session, &outCount), error)) {
        return NO;
    }
    NSMutableArray<NSString *> *outNames = [NSMutableArray arrayWithCapacity:outCount];
    for (size_t i = 0; i < outCount; ++i) {
        char *rawName = nullptr;
        if (!CohereCheckStatus(api->SessionGetOutputName(_session, i, allocator, &rawName), error)) {
            return NO;
        }
        NSString *name = rawName ? [NSString stringWithUTF8String:rawName] : @"";
        if (rawName) {
            OrtStatus *freeStatus = api->AllocatorFree(allocator, rawName);
            if (freeStatus) api->ReleaseStatus(freeStatus);
        }
        [outNames addObject:name];
    }

    _inputNames = [inNames copy];
    _outputNames = [outNames copy];
    _inputShapesByName = [inShapes copy];

    NSMutableDictionary<NSString *, NSString *> *metaDict = [NSMutableDictionary dictionary];
    OrtModelMetadata *modelMeta = nullptr;
    if (CohereCheckStatus(api->SessionGetModelMetadata(_session, &modelMeta), nullptr) && modelMeta != nullptr) {
        char **metaKeys = nullptr;
        int64_t numKeys = 0;
        if (CohereCheckStatus(api->ModelMetadataGetCustomMetadataMapKeys(modelMeta, allocator, &metaKeys, &numKeys), nullptr) && metaKeys != nullptr) {
            for (int64_t k = 0; k < numKeys; ++k) {
                char *keyStr = metaKeys[k];
                if (keyStr != nullptr) {
                    NSString *nsKey = [NSString stringWithUTF8String:keyStr];
                    char *valStr = nullptr;
                    if (CohereCheckStatus(api->ModelMetadataLookupCustomMetadataMap(modelMeta, allocator, keyStr, &valStr), nullptr) && valStr != nullptr) {
                        NSString *nsVal = [NSString stringWithUTF8String:valStr];
                        if (nsKey && nsVal) {
                            metaDict[nsKey] = nsVal;
                        }
                        OrtStatus *freeVal = api->AllocatorFree(allocator, valStr);
                        if (freeVal) api->ReleaseStatus(freeVal);
                    }
                    OrtStatus *freeKey = api->AllocatorFree(allocator, keyStr);
                    if (freeKey) api->ReleaseStatus(freeKey);
                }
            }
            OrtStatus *freeKeysArr = api->AllocatorFree(allocator, metaKeys);
            if (freeKeysArr) api->ReleaseStatus(freeKeysArr);
        }
        api->ReleaseModelMetadata(modelMeta);
    }
    _customMetadata = [metaDict copy];
    return YES;
}

- (nullable NSArray<CohereOrtTensor *> *)runWithInputs:(NSDictionary<NSString *, CohereOrtTensor *> *)inputs
                                           outputNames:(NSArray<NSString *> *)outputNames
                                                 error:(NSError **)error {
    std::lock_guard<std::mutex> lock(_mutex);
    if (_closed || !_session) {
        if (error) {
            *error = CohereMakeOrtError(@"ONNX Runtime session has been closed", -20);
        }
        return nil;
    }

    const OrtApi *api = CohereGetOrtApi();
    std::vector<std::string> inNameStrings;
    std::vector<const char *> inNamePtrs;
    std::vector<const OrtValue *> inValues;
    inNameStrings.reserve(inputs.count);
    inNamePtrs.reserve(inputs.count);
    inValues.reserve(inputs.count);

    for (NSString *key in inputs) {
        CohereOrtTensor *tensor = inputs[key];
        if (!tensor || !tensor->_value) {
            if (error) {
                *error = CohereMakeOrtError([NSString stringWithFormat:@"Missing tensor value for input '%@'", key], -21);
            }
            return nil;
        }
        inNameStrings.emplace_back(key.UTF8String ?: "");
        inValues.push_back(tensor->_value);
    }
    for (const auto &s : inNameStrings) {
        inNamePtrs.push_back(s.c_str());
    }

    std::vector<std::string> outNameStrings;
    std::vector<const char *> outNamePtrs;
    outNameStrings.reserve(outputNames.count);
    outNamePtrs.reserve(outputNames.count);
    for (NSString *name in outputNames) {
        outNameStrings.emplace_back(name.UTF8String ?: "");
    }
    for (const auto &s : outNameStrings) {
        outNamePtrs.push_back(s.c_str());
    }

    std::vector<OrtValue *> outValues(outputNames.count, nullptr);
    OrtStatus *status = api->Run(
        _session,
        nullptr,
        inNamePtrs.data(),
        inValues.data(),
        inValues.size(),
        outNamePtrs.data(),
        outNamePtrs.size(),
        outValues.data()
    );
    if (!CohereCheckStatus(status, error)) {
        for (OrtValue *v : outValues) {
            if (v) api->ReleaseValue(v);
        }
        return nil;
    }

    NSMutableArray<CohereOrtTensor *> *results = [NSMutableArray arrayWithCapacity:outValues.size()];
    for (size_t i = 0; i < outValues.size(); ++i) {
        OrtValue *v = outValues[i];
        outValues[i] = nullptr;
        if (!v) {
            if (error) {
                *error = CohereMakeOrtError(@"ONNX Runtime returned a null output tensor", -22);
            }
            for (size_t j = i + 1; j < outValues.size(); ++j) {
                if (outValues[j]) api->ReleaseValue(outValues[j]);
            }
            return nil;
        }
        NSError *wrapErr = nil;
        CohereOrtTensor *wrapped = [[CohereOrtTensor alloc] initWithOwnedOrtValue:v error:&wrapErr];
        if (!wrapped) {
            for (size_t j = i + 1; j < outValues.size(); ++j) {
                if (outValues[j]) api->ReleaseValue(outValues[j]);
            }
            if (error) *error = wrapErr;
            return nil;
        }
        [results addObject:wrapped];
    }
    return results;
}

- (void)close {
    std::lock_guard<std::mutex> lock(_mutex);
    if (_closed) {
        return;
    }
    _closed = YES;
    if (_session != nullptr) {
        const OrtApi *api = CohereGetOrtApi();
        if (api) {
            api->ReleaseSession(_session);
        }
        _session = nullptr;
    }
}

- (void)dealloc {
    [self close];
}

@end
