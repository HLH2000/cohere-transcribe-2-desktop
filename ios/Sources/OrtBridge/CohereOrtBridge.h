#import <Foundation/Foundation.h>

NS_ASSUME_NONNULL_BEGIN

typedef NS_ENUM(NSInteger, CohereOrtElementType) {
    CohereOrtElementTypeUnknown = 0,
    CohereOrtElementTypeFloat32 = 1,
    CohereOrtElementTypeInt32 = 6,
    CohereOrtElementTypeInt64 = 7,
    CohereOrtElementTypeBool = 9
};

typedef NS_ENUM(NSInteger, CohereOrtProvider) {
    CohereOrtProviderCPU = 0,
    CohereOrtProviderCoreML = 1,
    CohereOrtProviderXNNPACK = 2
};

@interface CohereOrtTensor : NSObject

@property (nonatomic, readonly) CohereOrtElementType elementType;
@property (nonatomic, readonly) NSArray<NSNumber *> *shape;
@property (nonatomic, readonly) NSInteger elementCount;
@property (nonatomic, readonly, nullable) const float *floatBytes;
@property (nonatomic, readonly, nullable) const int32_t *int32Bytes;
@property (nonatomic, readonly, nullable) const int64_t *int64Bytes;

+ (nullable instancetype)tensorWithFloatData:(NSData *)data
                                       shape:(NSArray<NSNumber *> *)shape
                                       error:(NSError * _Nullable * _Nullable)error
    NS_SWIFT_NAME(init(floatData:shape:));

+ (nullable instancetype)tensorWithInt32Data:(NSData *)data
                                       shape:(NSArray<NSNumber *> *)shape
                                       error:(NSError * _Nullable * _Nullable)error
    NS_SWIFT_NAME(init(int32Data:shape:));

+ (nullable instancetype)tensorWithInt64Data:(NSData *)data
                                       shape:(NSArray<NSNumber *> *)shape
                                       error:(NSError * _Nullable * _Nullable)error
    NS_SWIFT_NAME(init(int64Data:shape:));

+ (nullable instancetype)tensorWithBoolData:(NSData *)data
                                      shape:(NSArray<NSNumber *> *)shape
                                      error:(NSError * _Nullable * _Nullable)error
    NS_SWIFT_NAME(init(boolData:shape:));

@end

@interface CohereOrtSession : NSObject

@property (nonatomic, readonly) NSArray<NSString *> *inputNames;
@property (nonatomic, readonly) NSArray<NSString *> *outputNames;
@property (nonatomic, readonly) NSDictionary<NSString *, NSArray<NSNumber *> *> *inputShapesByName;
@property (nonatomic, readonly) NSDictionary<NSString *, NSString *> *customMetadata;
@property (nonatomic, readonly) NSString *activeProviderLabel;

- (nullable instancetype)initWithModelPath:(NSString *)modelPath
                                numThreads:(NSInteger)numThreads
                             allowSpinning:(BOOL)allowSpinning
                                  provider:(CohereOrtProvider)provider
                                     error:(NSError * _Nullable * _Nullable)error;

- (nullable NSArray<CohereOrtTensor *> *)runWithInputs:(NSDictionary<NSString *, CohereOrtTensor *> *)inputs
                                           outputNames:(NSArray<NSString *> *)outputNames
                                                 error:(NSError * _Nullable * _Nullable)error;

- (void)close;

+ (NSString *)ortVersionString;

@end

NS_ASSUME_NONNULL_END
