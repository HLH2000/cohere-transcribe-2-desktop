#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#ifndef NOMINMAX
#define NOMINMAX
#endif

#include <windows.h>
#include <mfapi.h>
#include <mfidl.h>
#include <mfreadwrite.h>
#include <mmdeviceapi.h>
#include <audioclient.h>
#include <functiondiscoverykeys_devpkey.h>
#include <mmreg.h>
#include <ks.h>
#include <ksmedia.h>
#include <dxgi.h>
#include <mmsystem.h>
#include <shellapi.h>
#include <fcntl.h>
#include <io.h>

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>

namespace {

constexpr uint32_t kTargetSampleRate = 16000;
constexpr size_t kSilenceTickSamples = 320; // 20 ms at 16 kHz
constexpr double kSilenceTickSeconds = 0.020;
constexpr double kDefaultPollSeconds = 1.0;

// Matches Windows PKEY_Device_FriendlyName ({a45c254e-df1c-4efd-8020-67d146a850e0}, pid=14)
const PROPERTYKEY kPkeyDeviceFriendlyName = {
    {0xa45c254e, 0xdf1c, 0x4efd, {0x80, 0x20, 0x67, 0xd1, 0x46, 0xa8, 0x50, 0xe0}},
    14
};

std::atomic<bool> g_stopRequested{false};

BOOL WINAPI ConsoleCtrlHandler(DWORD ctrlType) {
    switch (ctrlType) {
        case CTRL_C_EVENT:
        case CTRL_BREAK_EVENT:
        case CTRL_CLOSE_EVENT:
        case CTRL_SHUTDOWN_EVENT:
            g_stopRequested.store(true);
            return TRUE;
        default:
            return FALSE;
    }
}

template <typename T>
struct ComPtr {
    T* ptr = nullptr;
    ComPtr() = default;
    explicit ComPtr(T* p) : ptr(p) {}
    ~ComPtr() { Reset(); }
    ComPtr(const ComPtr&) = delete;
    ComPtr& operator=(const ComPtr&) = delete;
    ComPtr(ComPtr&& other) noexcept : ptr(other.ptr) { other.ptr = nullptr; }
    ComPtr& operator=(ComPtr&& other) noexcept {
        if (this != &other) {
            Reset();
            ptr = other.ptr;
            other.ptr = nullptr;
        }
        return *this;
    }
    T* Get() const { return ptr; }
    T** Put() {
        Reset();
        return &ptr;
    }
    T* operator->() const { return ptr; }
    explicit operator bool() const { return ptr != nullptr; }
    void Reset() {
        if (ptr) {
            ptr->Release();
            ptr = nullptr;
        }
    }
};

std::string WideToUtf8(const wchar_t* wide) {
    if (!wide || wide[0] == L'\0') return "";
    int needed = WideCharToMultiByte(CP_UTF8, 0, wide, -1, nullptr, 0, nullptr, nullptr);
    if (needed <= 1) return "";
    std::string out(static_cast<size_t>(needed - 1), '\0');
    WideCharToMultiByte(CP_UTF8, 0, wide, -1, &out[0], needed, nullptr, nullptr);
    return out;
}

std::wstring Utf8ToWide(const std::string& utf8) {
    if (utf8.empty()) return L"";
    int needed = MultiByteToWideChar(CP_UTF8, 0, utf8.c_str(), -1, nullptr, 0);
    if (needed <= 1) return L"";
    std::wstring out(static_cast<size_t>(needed - 1), L'\0');
    MultiByteToWideChar(CP_UTF8, 0, utf8.c_str(), -1, &out[0], needed);
    return out;
}

std::string EscapeJson(const std::string& input) {
    std::string out;
    out.reserve(input.size() + 8);
    for (unsigned char c : input) {
        switch (c) {
            case '\"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\b': out += "\\b"; break;
            case '\f': out += "\\f"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (c < 0x20) {
                    char buf[8];
                    std::snprintf(buf, sizeof(buf), "\\u%04x", c);
                    out += buf;
                } else {
                    out.push_back(static_cast<char>(c));
                }
        }
    }
    return out;
}

void EmitStatus(const char* tag, const std::string& msg) {
    std::fprintf(stderr, "%s %s\n", tag, msg.c_str());
    std::fflush(stderr);
}

bool WritePcmSamples(const int16_t* samples, size_t count) {
    if (count == 0) return true;
    const size_t written = std::fwrite(samples, sizeof(int16_t), count, stdout);
    if (written != count) {
        return false;
    }
    std::fflush(stdout);
    return true;
}

int16_t FloatToPcm16(float sample) {
    if (!std::isfinite(sample)) return 0;
    const float clamped = std::max(-1.0f, std::min(1.0f, sample));
    return static_cast<int16_t>(std::lrintf(clamped * 32767.0f));
}

double QueryNowSeconds() {
    static LARGE_INTEGER freq = []() {
        LARGE_INTEGER f{};
        QueryPerformanceFrequency(&f);
        return f;
    }();
    LARGE_INTEGER counter{};
    QueryPerformanceCounter(&counter);
    if (freq.QuadPart <= 0) return 0.0;
    return static_cast<double>(counter.QuadPart) / static_cast<double>(freq.QuadPart);
}

class LinearResampler {
public:
    explicit LinearResampler(uint32_t inRate = 48000, uint32_t outRate = kTargetSampleRate) {
        Configure(inRate, outRate);
    }

    void Configure(uint32_t inRate, uint32_t outRate) {
        if (inRate == 0) inRate = 48000;
        if (outRate == 0) outRate = kTargetSampleRate;
        step_ = static_cast<double>(inRate) / static_cast<double>(outRate);
        pos_ = 0.0;
        hasPrev_ = false;
        prevSample_ = 0.0f;
    }

    void Process(const float* monoIn, size_t frameCount, std::vector<int16_t>& pcmOut) {
        if (frameCount == 0) return;
        if (std::fabs(step_ - 1.0) < 1e-9) {
            const size_t oldSize = pcmOut.size();
            pcmOut.resize(oldSize + frameCount);
            for (size_t i = 0; i < frameCount; ++i) {
                pcmOut[oldSize + i] = FloatToPcm16(monoIn[i]);
            }
            prevSample_ = monoIn[frameCount - 1];
            hasPrev_ = true;
            return;
        }

        while (pos_ < static_cast<double>(frameCount)) {
            float sample = 0.0f;
            if (pos_ < 0.0) {
                const float frac = static_cast<float>(pos_ + 1.0);
                sample = prevSample_ + (monoIn[0] - prevSample_) * frac;
            } else {
                const size_t idx0 = static_cast<size_t>(pos_);
                const double frac = pos_ - static_cast<double>(idx0);
                if (idx0 + 1 < frameCount) {
                    sample = monoIn[idx0] + (monoIn[idx0 + 1] - monoIn[idx0]) * static_cast<float>(frac);
                } else {
                    // Wait for the next packet to interpolate the boundary sample smoothly.
                    break;
                }
            }
            pcmOut.push_back(FloatToPcm16(sample));
            pos_ += step_;
        }

        pos_ -= static_cast<double>(frameCount);
        prevSample_ = monoIn[frameCount - 1];
        hasPrev_ = true;
    }

private:
    double step_ = 3.0;
    double pos_ = 0.0;
    bool hasPrev_ = false;
    float prevSample_ = 0.0f;
};

struct SampleFormatInfo {
    bool isFloat = false;
    uint16_t bitsPerSample = 32;
    uint16_t channels = 2;
    uint32_t sampleRate = 48000;
};

bool ParseWaveFormat(const WAVEFORMATEX* wf, SampleFormatInfo& info) {
    if (!wf || wf->nChannels == 0 || wf->nSamplesPerSec == 0) return false;
    info.channels = wf->nChannels;
    info.sampleRate = wf->nSamplesPerSec;
    info.bitsPerSample = wf->wBitsPerSample;

    if (wf->wFormatTag == WAVE_FORMAT_IEEE_FLOAT) {
        info.isFloat = true;
        return info.bitsPerSample == 32 || info.bitsPerSample == 64;
    }
    if (wf->wFormatTag == WAVE_FORMAT_PCM) {
        info.isFloat = false;
        return info.bitsPerSample == 16 || info.bitsPerSample == 24 || info.bitsPerSample == 32;
    }
    if (wf->wFormatTag == WAVE_FORMAT_EXTENSIBLE && wf->cbSize >= 22) {
        const auto* ext = reinterpret_cast<const WAVEFORMATEXTENSIBLE*>(wf);
        if (IsEqualGUID(ext->SubFormat, KSDATAFORMAT_SUBTYPE_IEEE_FLOAT)) {
            info.isFloat = true;
            return info.bitsPerSample == 32 || info.bitsPerSample == 64;
        }
        if (IsEqualGUID(ext->SubFormat, KSDATAFORMAT_SUBTYPE_PCM)) {
            info.isFloat = false;
            return info.bitsPerSample == 16 || info.bitsPerSample == 24 || info.bitsPerSample == 32;
        }
    }
    return false;
}

float ReadSingleSample(const BYTE* ptr, const SampleFormatInfo& fmt) {
    if (fmt.isFloat) {
        if (fmt.bitsPerSample == 32) {
            float v = 0.0f;
            std::memcpy(&v, ptr, sizeof(float));
            return v;
        }
        if (fmt.bitsPerSample == 64) {
            double v = 0.0;
            std::memcpy(&v, ptr, sizeof(double));
            return static_cast<float>(v);
        }
        return 0.0f;
    }
    switch (fmt.bitsPerSample) {
        case 16: {
            int16_t v = 0;
            std::memcpy(&v, ptr, sizeof(int16_t));
            return static_cast<float>(v) / 32768.0f;
        }
        case 24: {
            int32_t v = (static_cast<int32_t>(ptr[0])) |
                        (static_cast<int32_t>(ptr[1]) << 8) |
                        (static_cast<int32_t>(static_cast<int8_t>(ptr[2])) << 16);
            return static_cast<float>(v) / 8388608.0f;
        }
        case 32: {
            int32_t v = 0;
            std::memcpy(&v, ptr, sizeof(int32_t));
            return static_cast<float>(static_cast<double>(v) / 2147483648.0);
        }
        default:
            return 0.0f;
    }
}

void DownmixToMono(
    const BYTE* data,
    UINT32 numFrames,
    DWORD flags,
    const SampleFormatInfo& fmt,
    std::vector<float>& monoOut
) {
    monoOut.resize(numFrames);
    if ((flags & AUDCLNT_BUFFERFLAGS_SILENT) != 0 || data == nullptr) {
        std::fill(monoOut.begin(), monoOut.end(), 0.0f);
        return;
    }
    const size_t bytesPerSample = fmt.bitsPerSample / 8;
    const size_t frameStride = bytesPerSample * fmt.channels;
    const float invCh = 1.0f / static_cast<float>(fmt.channels);
    for (UINT32 f = 0; f < numFrames; ++f) {
        const BYTE* framePtr = data + static_cast<size_t>(f) * frameStride;
        float sum = 0.0f;
        for (uint16_t c = 0; c < fmt.channels; ++c) {
            sum += ReadSingleSample(framePtr + static_cast<size_t>(c) * bytesPerSample, fmt);
        }
        monoOut[f] = sum * invCh;
    }
}

std::string GetDeviceIdUtf8(IMMDevice* device) {
    LPWSTR rawId = nullptr;
    if (FAILED(device->GetId(&rawId)) || !rawId) return "";
    std::string id = WideToUtf8(rawId);
    CoTaskMemFree(rawId);
    return id;
}

std::string GetDeviceFriendlyNameUtf8(IMMDevice* device) {
    ComPtr<IPropertyStore> store;
    if (FAILED(device->OpenPropertyStore(STGM_READ, store.Put())) || !store) {
        return "Audio Device";
    }
    PROPVARIANT varName;
    PropVariantInit(&varName);
    std::string result = "Audio Device";
    if (SUCCEEDED(store->GetValue(kPkeyDeviceFriendlyName, &varName)) && varName.vt == VT_LPWSTR && varName.pwszVal) {
        result = WideToUtf8(varName.pwszVal);
    }
    PropVariantClear(&varName);
    return result;
}

std::string GetDefaultEndpointIdUtf8(IMMDeviceEnumerator* enumerator, EDataFlow flow) {
    ComPtr<IMMDevice> defDev;
    if (FAILED(enumerator->GetDefaultAudioEndpoint(flow, eConsole, defDev.Put())) || !defDev) {
        return "";
    }
    return GetDeviceIdUtf8(defDev.Get());
}

void PrintDeviceArray(IMMDeviceEnumerator* enumerator, EDataFlow flow, bool isOutput) {
    const std::string defaultId = GetDefaultEndpointIdUtf8(enumerator, flow);
    ComPtr<IMMDeviceCollection> col;
    std::printf("[");
    if (SUCCEEDED(enumerator->EnumAudioEndpoints(flow, DEVICE_STATE_ACTIVE, col.Put())) && col) {
        UINT count = 0;
        col->GetCount(&count);
        bool first = true;
        for (UINT i = 0; i < count; ++i) {
            ComPtr<IMMDevice> dev;
            if (FAILED(col->Item(i, dev.Put())) || !dev) continue;
            const std::string id = GetDeviceIdUtf8(dev.Get());
            const std::string name = GetDeviceFriendlyNameUtf8(dev.Get());
            const bool isDef = (!defaultId.empty() && id == defaultId);
            if (!first) std::printf(",");
            first = false;
            std::printf(
                "{\"id\":\"%s\",\"name\":\"%s\",\"isOutput\":%s,\"isDefault\":%s}",
                EscapeJson(id).c_str(),
                EscapeJson(name).c_str(),
                isOutput ? "true" : "false",
                isDef ? "true" : "false"
            );
        }
    }
    std::printf("]");
}

int RunListDevices() {
    HRESULT hr = CoInitializeEx(nullptr, COINIT_MULTITHREADED);
    if (FAILED(hr) && hr != RPC_E_CHANGED_MODE) {
        EmitStatus("@ERROR", "COM init failed");
        return 1;
    }
    int exitCode = 0;
    {
        ComPtr<IMMDeviceEnumerator> enumerator;
        hr = CoCreateInstance(
            __uuidof(MMDeviceEnumerator),
            nullptr,
            CLSCTX_ALL,
            __uuidof(IMMDeviceEnumerator),
            reinterpret_cast<void**>(enumerator.Put())
        );
        if (FAILED(hr) || !enumerator) {
            EmitStatus("@ERROR", "IMMDeviceEnumerator creation failed");
            exitCode = 1;
        } else {
            std::printf("{\"outputs\":");
            PrintDeviceArray(enumerator.Get(), eRender, true);
            std::printf(",\"inputs\":");
            PrintDeviceArray(enumerator.Get(), eCapture, false);
            std::printf("}\n");
            std::fflush(stdout);
        }
    }
    CoUninitialize();
    return exitCode;
}

int RunCaptureLoop(bool isLoopback, const std::string& requestedDeviceId) {
    HRESULT hr = CoInitializeEx(nullptr, COINIT_MULTITHREADED);
    if (FAILED(hr) && hr != RPC_E_CHANGED_MODE) {
        EmitStatus("@ERROR", "COM init failed");
        return 1;
    }

    struct TimerResolutionGuard {
        bool active = false;
        TimerResolutionGuard() { active = (timeBeginPeriod(1) == TIMERR_NOERROR); }
        ~TimerResolutionGuard() { if (active) timeEndPeriod(1); }
    } timerGuard;

    const EDataFlow dataFlow = isLoopback ? eRender : eCapture;
    const bool followDefault = requestedDeviceId.empty() || requestedDeviceId == "default";
    const std::vector<int16_t> silenceChunk(kSilenceTickSamples, 0);
    std::vector<float> monoBuffer;
    std::vector<int16_t> pcmOut;
    monoBuffer.reserve(4096);
    pcmOut.reserve(2048);

    int exitCode = 0;
    {
        ComPtr<IMMDeviceEnumerator> enumerator;
        hr = CoCreateInstance(
            __uuidof(MMDeviceEnumerator),
            nullptr,
            CLSCTX_ALL,
            __uuidof(IMMDeviceEnumerator),
            reinterpret_cast<void**>(enumerator.Put())
        );
        if (FAILED(hr) || !enumerator) {
            EmitStatus("@ERROR", "Failed to create IMMDeviceEnumerator");
            CoUninitialize();
            return 1;
        }

        int consecutiveOpenFailures = 0;
        bool pipeBroken = false;

        while (!g_stopRequested.load() && !pipeBroken) {
            ComPtr<IMMDevice> device;
            if (followDefault) {
                hr = enumerator->GetDefaultAudioEndpoint(dataFlow, eConsole, device.Put());
            } else {
                const std::wstring wId = Utf8ToWide(requestedDeviceId);
                hr = enumerator->GetDevice(wId.c_str(), device.Put());
            }

            if (FAILED(hr) || !device) {
                ++consecutiveOpenFailures;
                EmitStatus("@WARN", "Audio endpoint unavailable, retrying...");
                if (consecutiveOpenFailures >= 10) {
                    EmitStatus("@ERROR", "No active Windows audio endpoint available");
                    exitCode = 2;
                    break;
                }
                Sleep(300);
                continue;
            }

            const std::string activeId = GetDeviceIdUtf8(device.Get());
            const std::string activeName = GetDeviceFriendlyNameUtf8(device.Get());

            ComPtr<IAudioClient> audioClient;
            hr = device->Activate(
                __uuidof(IAudioClient),
                CLSCTX_ALL,
                nullptr,
                reinterpret_cast<void**>(audioClient.Put())
            );
            if (FAILED(hr) || !audioClient) {
                EmitStatus("@WARN", "Activate IAudioClient failed, retrying...");
                Sleep(300);
                continue;
            }

            WAVEFORMATEX* mixFormat = nullptr;
            hr = audioClient->GetMixFormat(&mixFormat);
            if (FAILED(hr) || !mixFormat) {
                EmitStatus("@WARN", "GetMixFormat failed, retrying...");
                Sleep(300);
                continue;
            }

            SampleFormatInfo fmt{};
            const bool formatOk = ParseWaveFormat(mixFormat, fmt);
            if (!formatOk) {
                CoTaskMemFree(mixFormat);
                EmitStatus("@ERROR", "Unsupported WASAPI mix format");
                exitCode = 3;
                break;
            }

            const DWORD streamFlags = isLoopback ? AUDCLNT_STREAMFLAGS_LOOPBACK : 0;
            const REFERENCE_TIME bufferDuration = 300000; // 30 ms low-latency ring
            hr = audioClient->Initialize(
                AUDCLNT_SHAREMODE_SHARED,
                streamFlags,
                bufferDuration,
                0,
                mixFormat,
                nullptr
            );
            CoTaskMemFree(mixFormat);
            if (FAILED(hr)) {
                EmitStatus("@WARN", "IAudioClient::Initialize failed (HRESULT=" + std::to_string(static_cast<long>(hr)) + "), retrying...");
                Sleep(300);
                continue;
            }

            ComPtr<IAudioCaptureClient> captureClient;
            hr = audioClient->GetService(
                __uuidof(IAudioCaptureClient),
                reinterpret_cast<void**>(captureClient.Put())
            );
            if (FAILED(hr) || !captureClient) {
                EmitStatus("@WARN", "GetService IAudioCaptureClient failed");
                Sleep(300);
                continue;
            }

            hr = audioClient->Start();
            if (FAILED(hr)) {
                EmitStatus("@WARN", "IAudioClient::Start failed");
                Sleep(300);
                continue;
            }

            consecutiveOpenFailures = 0;
            LinearResampler resampler(fmt.sampleRate, kTargetSampleRate);
            EmitStatus(
                "@READY",
                std::string("backend=") + (isLoopback ? "wasapi_loopback" : "wasapi_mic") +
                    " rate=" + std::to_string(fmt.sampleRate) +
                    " ch=" + std::to_string(fmt.channels)
            );
            EmitStatus("@DEVICE", activeName);

            double lastDataTime = QueryNowSeconds();
            double lastPollTime = lastDataTime;
            bool needReopen = false;

            while (!g_stopRequested.load() && !needReopen && !pipeBroken) {
                UINT32 packetLength = 0;
                hr = captureClient->GetNextPacketSize(&packetLength);
                if (hr == AUDCLNT_E_DEVICE_INVALIDATED || hr == AUDCLNT_E_SERVICE_NOT_RUNNING) {
                    EmitStatus("@WARN", "Audio device invalidated, reconnecting...");
                    needReopen = true;
                    break;
                }
                if (FAILED(hr)) {
                    EmitStatus("@WARN", "GetNextPacketSize error, reconnecting...");
                    needReopen = true;
                    break;
                }

                if (packetLength > 0) {
                    while (packetLength > 0 && !g_stopRequested.load()) {
                        BYTE* data = nullptr;
                        UINT32 numFrames = 0;
                        DWORD flags = 0;
                        hr = captureClient->GetBuffer(&data, &numFrames, &flags, nullptr, nullptr);
                        if (hr == AUDCLNT_E_DEVICE_INVALIDATED || hr == AUDCLNT_E_SERVICE_NOT_RUNNING) {
                            needReopen = true;
                            break;
                        }
                        if (FAILED(hr)) {
                            needReopen = true;
                            break;
                        }

                        if (numFrames > 0) {
                            DownmixToMono(data, numFrames, flags, fmt, monoBuffer);
                            pcmOut.clear();
                            resampler.Process(monoBuffer.data(), monoBuffer.size(), pcmOut);
                            if (!pcmOut.empty()) {
                                if (!WritePcmSamples(pcmOut.data(), pcmOut.size())) {
                                    pipeBroken = true;
                                }
                                lastDataTime = QueryNowSeconds();
                            }
                        }

                        captureClient->ReleaseBuffer(numFrames);
                        if (pipeBroken || needReopen) break;
                        hr = captureClient->GetNextPacketSize(&packetLength);
                        if (FAILED(hr)) {
                            needReopen = true;
                            break;
                        }
                    }
                } else {
                    const double now = QueryNowSeconds();
                    if (now - lastDataTime >= kSilenceTickSeconds) {
                        // Emit silence heartbeat so Silero VAD pause detection never stalls when playback pauses
                        if (!WritePcmSamples(silenceChunk.data(), silenceChunk.size())) {
                            pipeBroken = true;
                            break;
                        }
                        lastDataTime = now;
                    }
                    Sleep(4);
                }

                if (followDefault) {
                    const double now = QueryNowSeconds();
                    if (now - lastPollTime >= kDefaultPollSeconds) {
                        lastPollTime = now;
                        const std::string currentDefId = GetDefaultEndpointIdUtf8(enumerator.Get(), dataFlow);
                        if (!currentDefId.empty() && currentDefId != activeId) {
                            EmitStatus("@WARN", "Default audio output changed, hot-swapping...");
                            needReopen = true;
                        }
                    }
                }
            }

            audioClient->Stop();
        }
    }

    CoUninitialize();
    return exitCode;
}

int RunDecodeFile(const std::string& utf8Path) {
    if (utf8Path.empty()) {
        EmitStatus("@ERROR", "Empty input file path");
        return 1;
    }

    HRESULT hr = CoInitializeEx(nullptr, COINIT_MULTITHREADED);
    if (FAILED(hr) && hr != RPC_E_CHANGED_MODE) {
        EmitStatus("@ERROR", "COM init failed");
        return 1;
    }

    hr = MFStartup(MF_VERSION, MFSTARTUP_NOSOCKET);
    if (FAILED(hr)) {
        EmitStatus("@ERROR", "MFStartup failed");
        CoUninitialize();
        return 1;
    }

    int exitCode = 0;
    {
        const std::wstring wPath = Utf8ToWide(utf8Path);
        ComPtr<IMFSourceReader> reader;
        hr = MFCreateSourceReaderFromURL(wPath.c_str(), nullptr, reader.Put());
        if (FAILED(hr) || !reader) {
            EmitStatus("@ERROR", "Media Foundation cannot open file");
            exitCode = 2;
        } else {
            reader->SetStreamSelection(static_cast<DWORD>(MF_SOURCE_READER_ALL_STREAMS), FALSE);
            hr = reader->SetStreamSelection(static_cast<DWORD>(MF_SOURCE_READER_FIRST_AUDIO_STREAM), TRUE);
            if (FAILED(hr)) {
                EmitStatus("@ERROR", "No audio stream found in file");
                exitCode = 3;
            } else {
                ComPtr<IMFMediaType> pcmType;
                hr = MFCreateMediaType(pcmType.Put());
                if (SUCCEEDED(hr) && pcmType) {
                    pcmType->SetGUID(MF_MT_MAJOR_TYPE, MFMediaType_Audio);
                    pcmType->SetGUID(MF_MT_SUBTYPE, MFAudioFormat_PCM);
                    pcmType->SetUINT32(MF_MT_AUDIO_BITS_PER_SAMPLE, 16);
                    pcmType->SetUINT32(MF_MT_AUDIO_NUM_CHANNELS, 1);
                    pcmType->SetUINT32(MF_MT_AUDIO_SAMPLES_PER_SECOND, kTargetSampleRate);
                    pcmType->SetUINT32(MF_MT_AUDIO_BLOCK_ALIGNMENT, 2);
                    pcmType->SetUINT32(MF_MT_AUDIO_AVG_BYTES_PER_SECOND, kTargetSampleRate * 2);
                    hr = reader->SetCurrentMediaType(
                        static_cast<DWORD>(MF_SOURCE_READER_FIRST_AUDIO_STREAM),
                        nullptr,
                        pcmType.Get()
                    );
                }
                if (FAILED(hr)) {
                    EmitStatus("@ERROR", "Failed to configure 16kHz mono PCM output");
                    exitCode = 4;
                } else {
                    EmitStatus("@READY", "backend=media_foundation rate=16000 ch=1");
                    while (!g_stopRequested.load()) {
                        DWORD streamIndex = 0;
                        DWORD streamFlags = 0;
                        LONGLONG timestamp = 0;
                        ComPtr<IMFSample> sample;
                        hr = reader->ReadSample(
                            static_cast<DWORD>(MF_SOURCE_READER_FIRST_AUDIO_STREAM),
                            0,
                            &streamIndex,
                            &streamFlags,
                            &timestamp,
                            sample.Put()
                        );
                        if (FAILED(hr)) {
                            EmitStatus("@ERROR", "ReadSample failed");
                            exitCode = 5;
                            break;
                        }
                        if ((streamFlags & MF_SOURCE_READERF_ENDOFSTREAM) != 0) {
                            break;
                        }
                        if (!sample) continue;

                        ComPtr<IMFMediaBuffer> buffer;
                        hr = sample->ConvertToContiguousBuffer(buffer.Put());
                        if (FAILED(hr) || !buffer) continue;

                        BYTE* audioBytes = nullptr;
                        DWORD maxLen = 0;
                        DWORD curLen = 0;
                        if (SUCCEEDED(buffer->Lock(&audioBytes, &maxLen, &curLen)) && audioBytes && curLen > 0) {
                            const size_t sampleCount = curLen / sizeof(int16_t);
                            if (sampleCount > 0) {
                                const size_t written = std::fwrite(audioBytes, sizeof(int16_t), sampleCount, stdout);
                                if (written != sampleCount) {
                                    buffer->Unlock();
                                    break;
                                }
                            }
                            buffer->Unlock();
                        }
                    }
                    std::fflush(stdout);
                }
            }
        }
    }

    MFShutdown();
    CoUninitialize();
    return exitCode;
}

const char* ClassifyGpuVendor(UINT vendorId) {
    switch (vendorId) {
        case 0x1002:
        case 0x1022:
            return "AMD";
        case 0x10DE:
            return "NVIDIA";
        case 0x8086:
            return "Intel";
        case 0x1414:
            return "Microsoft";
        default:
            return "Other";
    }
}

int RunListGpus() {
    ComPtr<IDXGIFactory1> factory;
    const HRESULT hr = CreateDXGIFactory1(__uuidof(IDXGIFactory1), reinterpret_cast<void**>(factory.Put()));
    if (FAILED(hr) || !factory) {
        std::printf("{\"gpus\":[]}\n");
        std::fflush(stdout);
        return 0;
    }

    std::printf("{\"gpus\":[");
    bool first = true;
    for (UINT i = 0; ; ++i) {
        ComPtr<IDXGIAdapter1> adapter;
        if (factory->EnumAdapters1(i, adapter.Put()) == DXGI_ERROR_NOT_FOUND) {
            break;
        }
        if (!adapter) continue;
        DXGI_ADAPTER_DESC1 desc{};
        if (FAILED(adapter->GetDesc1(&desc))) {
            continue;
        }
        const std::string name = WideToUtf8(desc.Description);
        const char* vendor = ClassifyGpuVendor(desc.VendorId);
        const uint64_t dedicatedMb = static_cast<uint64_t>(desc.DedicatedVideoMemory) / (1024ULL * 1024ULL);
        const uint64_t sharedMb = static_cast<uint64_t>(desc.SharedSystemMemory) / (1024ULL * 1024ULL);
        const bool isSoftware = (desc.Flags & DXGI_ADAPTER_FLAG_SOFTWARE) != 0;

        if (!first) std::printf(",");
        first = false;
        std::printf(
            "{\"index\":%u,\"name\":\"%s\",\"vendor\":\"%s\",\"vendorId\":%u,\"deviceId\":%u,\"dedicatedVramMb\":%llu,\"sharedMemoryMb\":%llu,\"isSoftware\":%s}",
            i,
            EscapeJson(name).c_str(),
            vendor,
            static_cast<unsigned>(desc.VendorId),
            static_cast<unsigned>(desc.DeviceId),
            static_cast<unsigned long long>(dedicatedMb),
            static_cast<unsigned long long>(sharedMb),
            isSoftware ? "true" : "false"
        );
    }
    std::printf("]}\n");
    std::fflush(stdout);
    return 0;
}

void PrintUsage() {
    std::fprintf(
        stderr,
        "cohere-win-audio v1.1.0\n"
        "Usage:\n"
        "  cohere-win-audio.exe --mode loopback [--device <id|default>]\n"
        "  cohere-win-audio.exe --mode mic [--device <id|default>]\n"
        "  cohere-win-audio.exe --list-devices\n"
        "  cohere-win-audio.exe --list-gpus\n"
        "  cohere-win-audio.exe --decode-file <utf8-path>\n"
        "  cohere-win-audio.exe --version\n"
    );
}

} // namespace

int RunApp(int argc, wchar_t* argv[]) {
    _setmode(_fileno(stdout), _O_BINARY);
    std::setvbuf(stdout, nullptr, _IONBF, 0);
    SetConsoleCtrlHandler(ConsoleCtrlHandler, TRUE);

    if (argc < 2) {
        PrintUsage();
        return 1;
    }

    std::string mode;
    std::string deviceId = "default";
    std::string decodePath;
    bool listDevices = false;
    bool listGpus = false;

    for (int i = 1; i < argc; ++i) {
        const std::string arg = WideToUtf8(argv[i]);
        if (arg == "--version") {
            std::printf("cohere-win-audio 1.1.0\n");
            return 0;
        }
        if (arg == "--help" || arg == "-h") {
            PrintUsage();
            return 0;
        }
        if (arg == "--list-devices") {
            listDevices = true;
        } else if (arg == "--list-gpus") {
            listGpus = true;
        } else if (arg == "--mode" && i + 1 < argc) {
            mode = WideToUtf8(argv[++i]);
        } else if (arg == "--device" && i + 1 < argc) {
            deviceId = WideToUtf8(argv[++i]);
        } else if (arg == "--decode-file" && i + 1 < argc) {
            decodePath = WideToUtf8(argv[++i]);
        } else {
            EmitStatus("@ERROR", "Unknown argument: " + arg);
            PrintUsage();
            return 1;
        }
    }

    if (listDevices) {
        return RunListDevices();
    }
    if (listGpus) {
        return RunListGpus();
    }
    if (!decodePath.empty()) {
        return RunDecodeFile(decodePath);
    }
    if (mode == "loopback" || mode == "system") {
        return RunCaptureLoop(true, deviceId);
    }
    if (mode == "mic" || mode == "microphone") {
        return RunCaptureLoop(false, deviceId);
    }

    EmitStatus("@ERROR", "Missing or invalid --mode");
    PrintUsage();
    return 1;
}

int main() {
    int argc = 0;
    LPWSTR* argv = CommandLineToArgvW(GetCommandLineW(), &argc);
    if (!argv) return 1;
    const int rc = RunApp(argc, argv);
    LocalFree(argv);
    return rc;
}
