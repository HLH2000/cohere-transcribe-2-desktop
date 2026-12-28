#include <algorithm>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <deque>
#include <iostream>
#include <map>
#include <memory>
#include <sstream>
#include <string>
#include <vector>

#ifdef _WIN32
#  include <fcntl.h>
#  include <io.h>
#  include <windows.h>
#endif

#include <ctranslate2/translator.h>
#include <sentencepiece_processor.h>

namespace {

static constexpr const char* kWorkerVersion = "2.0.0";

// Minimal RFC 8259 JSON object parser (supports strings with \uXXXX + surrogate pairs, ints, bools, null).
struct JsonValue {
    enum class Type { Null, Bool, Int, String };
    Type type = Type::Null;
    bool boolVal = false;
    int64_t intVal = 0;
    std::string strVal;
};

static void appendUtf8(std::string& out, uint32_t cp) {
    if (cp <= 0x7Fu) {
        out.push_back(static_cast<char>(cp));
    } else if (cp <= 0x7FFu) {
        out.push_back(static_cast<char>(0xC0u | (cp >> 6)));
        out.push_back(static_cast<char>(0x80u | (cp & 0x3Fu)));
    } else if (cp <= 0xFFFFu) {
        out.push_back(static_cast<char>(0xE0u | (cp >> 12)));
        out.push_back(static_cast<char>(0x80u | ((cp >> 6) & 0x3Fu)));
        out.push_back(static_cast<char>(0x80u | (cp & 0x3Fu)));
    } else if (cp <= 0x10FFFFu) {
        out.push_back(static_cast<char>(0xF0u | (cp >> 18)));
        out.push_back(static_cast<char>(0x80u | ((cp >> 12) & 0x3Fu)));
        out.push_back(static_cast<char>(0x80u | ((cp >> 6) & 0x3Fu)));
        out.push_back(static_cast<char>(0x80u | (cp & 0x3Fu)));
    }
}

static bool parseHex4(const std::string& s, size_t pos, uint32_t& out) {
    if (pos + 4 > s.size()) return false;
    uint32_t val = 0;
    for (int i = 0; i < 4; ++i) {
        char c = s[pos + i];
        val <<= 4;
        if (c >= '0' && c <= '9') val |= static_cast<uint32_t>(c - '0');
        else if (c >= 'a' && c <= 'f') val |= static_cast<uint32_t>(c - 'a' + 10);
        else if (c >= 'A' && c <= 'F') val |= static_cast<uint32_t>(c - 'A' + 10);
        else return false;
    }
    out = val;
    return true;
}

static void skipWs(const std::string& s, size_t& pos) {
    while (pos < s.size() && (s[pos] == ' ' || s[pos] == '\t' || s[pos] == '\r' || s[pos] == '\n')) {
        ++pos;
    }
}

static bool parseJsonString(const std::string& s, size_t& pos, std::string& out) {
    if (pos >= s.size() || s[pos] != '"') return false;
    ++pos;
    out.clear();
    while (pos < s.size()) {
        unsigned char c = static_cast<unsigned char>(s[pos++]);
        if (c == '"') return true;
        if (c == '\\') {
            if (pos >= s.size()) return false;
            char esc = s[pos++];
            switch (esc) {
                case '"': out.push_back('"'); break;
                case '\\': out.push_back('\\'); break;
                case '/': out.push_back('/'); break;
                case 'b': out.push_back('\b'); break;
                case 'f': out.push_back('\f'); break;
                case 'n': out.push_back('\n'); break;
                case 'r': out.push_back('\r'); break;
                case 't': out.push_back('\t'); break;
                case 'u': {
                    uint32_t cp = 0;
                    if (!parseHex4(s, pos, cp)) return false;
                    pos += 4;
                    if (cp >= 0xD800u && cp <= 0xDBFFu) {
                        if (pos + 2 <= s.size() && s[pos] == '\\' && s[pos + 1] == 'u') {
                            uint32_t low = 0;
                            if (parseHex4(s, pos + 2, low) && low >= 0xDC00u && low <= 0xDFFFu) {
                                pos += 6;
                                cp = 0x10000u + (((cp - 0xD800u) << 10) | (low - 0xDC00u));
                            }
                        }
                    }
                    appendUtf8(out, cp);
                    break;
                }
                default: return false;
            }
        } else {
            out.push_back(static_cast<char>(c));
        }
    }
    return false;
}

static bool skipNestedJson(const std::string& s, size_t& pos) {
    char open = s[pos];
    char close = (open == '{') ? '}' : ']';
    int depth = 1;
    ++pos;
    while (pos < s.size() && depth > 0) {
        if (s[pos] == '"') {
            std::string tmp;
            if (!parseJsonString(s, pos, tmp)) return false;
        } else if (s[pos] == open) {
            ++depth; ++pos;
        } else if (s[pos] == close) {
            --depth; ++pos;
        } else {
            ++pos;
        }
    }
    return depth == 0;
}

static bool parseJsonObject(const std::string& line, std::map<std::string, JsonValue>& out) {
    out.clear();
    size_t pos = 0;
    skipWs(line, pos);
    if (pos >= line.size() || line[pos] != '{') return false;
    ++pos;
    skipWs(line, pos);
    if (pos < line.size() && line[pos] == '}') return true;

    while (pos < line.size()) {
        skipWs(line, pos);
        std::string key;
        if (!parseJsonString(line, pos, key)) return false;
        skipWs(line, pos);
        if (pos >= line.size() || line[pos] != ':') return false;
        ++pos;
        skipWs(line, pos);
        if (pos >= line.size()) return false;

        JsonValue val;
        if (line[pos] == '"') {
            val.type = JsonValue::Type::String;
            if (!parseJsonString(line, pos, val.strVal)) return false;
        } else if (line[pos] == 't' && line.compare(pos, 4, "true") == 0) {
            val.type = JsonValue::Type::Bool;
            val.boolVal = true;
            pos += 4;
        } else if (line[pos] == 'f' && line.compare(pos, 5, "false") == 0) {
            val.type = JsonValue::Type::Bool;
            val.boolVal = false;
            pos += 5;
        } else if (line[pos] == 'n' && line.compare(pos, 4, "null") == 0) {
            val.type = JsonValue::Type::Null;
            pos += 4;
        } else if (line[pos] == '{' || line[pos] == '[') {
            if (!skipNestedJson(line, pos)) return false;
            val.type = JsonValue::Type::Null;
        } else {
            size_t start = pos;
            if (line[pos] == '-') ++pos;
            while (pos < line.size() && ((line[pos] >= '0' && line[pos] <= '9') || line[pos] == '.' || line[pos] == 'e' || line[pos] == 'E' || line[pos] == '+' || line[pos] == '-')) {
                ++pos;
            }
            if (pos == start) return false;
            val.type = JsonValue::Type::Int;
            val.intVal = std::strtoll(line.substr(start, pos - start).c_str(), nullptr, 10);
        }
        out[key] = val;
        skipWs(line, pos);
        if (pos >= line.size()) return false;
        if (line[pos] == '}') return true;
        if (line[pos] != ',') return false;
        ++pos;
    }
    return false;
}

static std::string getStr(const std::map<std::string, JsonValue>& obj, const std::string& key, const std::string& def = "") {
    auto it = obj.find(key);
    if (it == obj.end() || it->second.type != JsonValue::Type::String) return def;
    return it->second.strVal;
}

static int64_t getInt(const std::map<std::string, JsonValue>& obj, const std::string& key, int64_t def = 0) {
    auto it = obj.find(key);
    if (it == obj.end() || it->second.type != JsonValue::Type::Int) return def;
    return it->second.intVal;
}

static std::string escapeJson(const std::string& s) {
    std::string out;
    out.reserve(s.size() + 8);
    for (unsigned char c : s) {
        switch (c) {
            case '"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\b': out += "\\b"; break;
            case '\f': out += "\\f"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (c < 0x20u) {
                    char buf[8];
                    std::snprintf(buf, sizeof(buf), "\\u%04x", static_cast<unsigned int>(c));
                    out += buf;
                } else {
                    out.push_back(static_cast<char>(c));
                }
        }
    }
    return out;
}

static void emitJson(const std::string& json) {
    std::fwrite(json.data(), 1, json.size(), stdout);
    std::fputc('\n', stdout);
    std::fflush(stdout);
}

static void emitError(const std::string& msg) {
    emitJson(std::string("{\"ok\":false,\"error\":\"") + escapeJson(msg) + "\"}");
}

static ctranslate2::ComputeType parseComputeType(const std::string& s) {
    if (s == "int8") return ctranslate2::ComputeType::INT8;
    if (s == "int8_float32") return ctranslate2::ComputeType::INT8_FLOAT32;
    if (s == "float32") return ctranslate2::ComputeType::FLOAT32;
    if (s == "auto") return ctranslate2::ComputeType::AUTO;
    if (s == "default") return ctranslate2::ComputeType::DEFAULT;
    return ctranslate2::ComputeType::INT8;
}

#ifdef _WIN32
static bool setWorkingDirUtf8(const std::string& utf8Path, std::string& errOut) {
    if (utf8Path.empty()) {
        errOut = "Empty model directory path";
        return false;
    }
    int wideLen = MultiByteToWideChar(CP_UTF8, 0, utf8Path.c_str(), -1, nullptr, 0);
    if (wideLen <= 0) {
        errOut = "Invalid UTF-8 model directory path";
        return false;
    }
    std::wstring wPath(static_cast<size_t>(wideLen), L'\0');
    MultiByteToWideChar(CP_UTF8, 0, utf8Path.c_str(), -1, wPath.data(), wideLen);
    if (!SetCurrentDirectoryW(wPath.c_str())) {
        errOut = "Failed to enter model directory (Win32 error " + std::to_string(GetLastError()) + ")";
        return false;
    }
    return true;
}
#endif

static std::string joinPath(const std::string& dir, const std::string& name) {
    if (dir.empty()) return name;
    char last = dir.back();
    if (last == '/' || last == '\\') return dir + name;
    return dir + "/" + name;
}

} // namespace

int main(int argc, char* argv[]) {
#ifdef _WIN32
    _setmode(_fileno(stdin), _O_BINARY);
    _setmode(_fileno(stdout), _O_BINARY);
#endif

    for (int i = 1; i < argc; ++i) {
        if (std::strcmp(argv[i], "--version") == 0 || std::strcmp(argv[i], "-v") == 0) {
            emitJson(std::string("{\"ok\":true,\"version\":\"") + kWorkerVersion + "\",\"engine\":\"ctranslate2\"}");
            return 0;
        }
    }

    struct LoadedSlot {
        std::string key;
        std::string modelDir;
        std::string modelType;
        std::unique_ptr<ctranslate2::Translator> translator;
        std::unique_ptr<sentencepiece::SentencePieceProcessor> spSrc;
        std::unique_ptr<sentencepiece::SentencePieceProcessor> spTgt;
    };

    static constexpr size_t kMaxOpusSlots = 2;
    std::deque<LoadedSlot> slots;

    auto unloadAll = [&]() {
        slots.clear();
    };

    emitJson(
        std::string("{\"ok\":true,\"ready\":true,\"version\":\"") + kWorkerVersion +
        "\",\"engine\":\"ctranslate2\",\"devices\":[\"cpu\"],\"maxOpusSlots\":2}"
    );

    std::string line;
    while (std::getline(std::cin, line)) {
        if (!line.empty() && line.back() == '\r') line.pop_back();
        if (line.empty()) continue;

        std::map<std::string, JsonValue> req;
        if (!parseJsonObject(line, req)) {
            emitError("Malformed JSON request");
            continue;
        }

        const std::string cmd = getStr(req, "cmd");
        if (cmd == "quit") {
            unloadAll();
            emitJson("{\"ok\":true,\"bye\":true}");
            return 0;
        } else if (cmd == "unload") {
            unloadAll();
            emitJson("{\"ok\":true,\"unloaded\":true}");
        } else if (cmd == "ping") {
            const std::string activeDir = slots.empty() ? "" : slots.back().modelDir;
            emitJson(
                std::string("{\"ok\":true,\"loaded\":") + (!slots.empty() ? "true" : "false") +
                ",\"modelDir\":\"" + escapeJson(activeDir) +
                "\",\"cachedSlots\":" + std::to_string(slots.size()) + "}"
            );
        } else if (cmd == "load") {
            const std::string modelDir = getStr(req, "modelDir");
            const std::string modelType = getStr(req, "modelType", "opus_mt");
            const std::string computeTypeStr = getStr(req, "computeType", "int8");
            const int threads = std::clamp(static_cast<int>(getInt(req, "threads", 4)), 1, 16);
            const std::string slotKey = modelDir + "|" + modelType + "|" + computeTypeStr + "|" + std::to_string(threads);

            // Fast path: promote already-loaded slot to MRU without touching disk.
            auto foundIt = std::find_if(slots.begin(), slots.end(), [&](const LoadedSlot& s) {
                return s.key == slotKey;
            });
            if (foundIt != slots.end()) {
                if (foundIt != slots.end() - 1) {
                    LoadedSlot promoted = std::move(*foundIt);
                    slots.erase(foundIt);
                    slots.push_back(std::move(promoted));
                }
                emitJson(
                    std::string("{\"ok\":true,\"loaded\":true,\"cached\":true,\"modelDir\":\"") + escapeJson(modelDir) +
                    "\",\"device\":\"cpu\",\"computeType\":\"" + escapeJson(computeTypeStr) +
                    "\",\"cachedSlots\":" + std::to_string(slots.size()) + "}"
                );
                continue;
            }

            // Memory hygiene: M2M100 stays exclusive; OPUS-MT keeps up to 2 hot slots for 2-hop pivot.
            if (modelType == "m2m100") {
                slots.clear();
            } else {
                slots.erase(
                    std::remove_if(slots.begin(), slots.end(), [](const LoadedSlot& s) {
                        return s.modelType == "m2m100";
                    }),
                    slots.end()
                );
                while (slots.size() >= kMaxOpusSlots) {
                    slots.pop_front();
                }
            }

            try {
                std::string loadDir = modelDir;
                std::string srcSpmPath;
                std::string tgtSpmPath;
#ifdef _WIN32
                std::string chdirErr;
                if (!setWorkingDirUtf8(modelDir, chdirErr)) {
                    emitError(chdirErr);
                    continue;
                }
                loadDir = ".";
                if (modelType == "m2m100") {
                    srcSpmPath = "sentencepiece.bpe.model";
                    tgtSpmPath = "sentencepiece.bpe.model";
                } else {
                    srcSpmPath = "source.spm";
                    tgtSpmPath = "target.spm";
                }
#else
                if (modelType == "m2m100") {
                    srcSpmPath = joinPath(modelDir, "sentencepiece.bpe.model");
                    tgtSpmPath = srcSpmPath;
                } else {
                    srcSpmPath = joinPath(modelDir, "source.spm");
                    tgtSpmPath = joinPath(modelDir, "target.spm");
                }
#endif

                auto newSrc = std::make_unique<sentencepiece::SentencePieceProcessor>();
                auto stSrc = newSrc->Load(srcSpmPath);
                if (!stSrc.ok()) {
                    emitError("Failed to load source SentencePiece model: " + stSrc.ToString());
                    continue;
                }

                std::unique_ptr<sentencepiece::SentencePieceProcessor> newTgt;
                if (modelType != "m2m100") {
                    newTgt = std::make_unique<sentencepiece::SentencePieceProcessor>();
                    auto stTgt = newTgt->Load(tgtSpmPath);
                    if (!stTgt.ok()) {
                        emitError("Failed to load target SentencePiece model: " + stTgt.ToString());
                        continue;
                    }
                }

                ctranslate2::ReplicaPoolConfig poolCfg;
                poolCfg.num_threads_per_replica = static_cast<size_t>(threads);
                poolCfg.max_queued_batches = 0;

                ctranslate2::ComputeType computeType = parseComputeType(computeTypeStr);
                auto newTranslator = std::make_unique<ctranslate2::Translator>(
                    loadDir,
                    ctranslate2::Device::CPU,
                    computeType,
                    std::vector<int>{0},
                    false,
                    poolCfg
                );

                LoadedSlot slot;
                slot.key = slotKey;
                slot.modelDir = modelDir;
                slot.modelType = modelType;
                slot.translator = std::move(newTranslator);
                slot.spSrc = std::move(newSrc);
                slot.spTgt = std::move(newTgt);
                slots.push_back(std::move(slot));

                emitJson(
                    std::string("{\"ok\":true,\"loaded\":true,\"cached\":false,\"modelDir\":\"") + escapeJson(modelDir) +
                    "\",\"device\":\"cpu\",\"computeType\":\"" + escapeJson(computeTypeStr) +
                    "\",\"cachedSlots\":" + std::to_string(slots.size()) + "}"
                );
            } catch (const std::exception& e) {
                emitError(std::string("Load failed: ") + e.what());
            } catch (...) {
                emitError("Load failed with unknown native error");
            }
        } else if (cmd == "translate") {
            if (slots.empty()) {
                emitError("No CTranslate2 model loaded");
                continue;
            }
            const std::string reqModelDir = getStr(req, "modelDir");
            LoadedSlot* activePtr = &slots.back();
            if (!reqModelDir.empty()) {
                auto foundIt = std::find_if(slots.begin(), slots.end(), [&](const LoadedSlot& s) {
                    return s.modelDir == reqModelDir;
                });
                if (foundIt == slots.end()) {
                    emitError("Requested CTranslate2 model slot is not loaded: " + reqModelDir);
                    continue;
                }
                if (foundIt + 1 != slots.end()) {
                    std::rotate(foundIt, foundIt + 1, slots.end());
                }
                activePtr = &slots.back();
            }
            LoadedSlot& active = *activePtr;
            if (!active.translator || !active.spSrc) {
                emitError("No CTranslate2 model loaded");
                continue;
            }
            const std::string text = getStr(req, "text");
            if (text.empty()) {
                emitJson("{\"ok\":true,\"text\":\"\"}");
                continue;
            }
            const std::string sourceLang = getStr(req, "sourceLang");
            const std::string targetPrefix = getStr(req, "targetPrefix");
            const std::string prefixTag = getStr(req, "prefixTag");
            const int beamSize = std::clamp(static_cast<int>(getInt(req, "beamSize", 2)), 1, 4);
            const int maxDecodingLength = std::clamp(static_cast<int>(getInt(req, "maxDecodingLength", 160)), 16, 512);

            try {
                std::vector<std::string> pieces;
                auto encStatus = active.spSrc->Encode(text, &pieces);
                if (!encStatus.ok()) {
                    emitError("SentencePiece encode failed: " + encStatus.ToString());
                    continue;
                }

                std::vector<std::string> srcTokens;
                srcTokens.reserve(pieces.size() + 3);
                if (active.modelType == "m2m100") {
                    if (!sourceLang.empty()) srcTokens.push_back(sourceLang);
                    srcTokens.insert(srcTokens.end(), pieces.begin(), pieces.end());
                    srcTokens.push_back("</s>");
                } else {
                    if (!prefixTag.empty()) srcTokens.push_back(prefixTag);
                    srcTokens.insert(srcTokens.end(), pieces.begin(), pieces.end());
                    srcTokens.push_back("</s>");
                }

                ctranslate2::TranslationOptions opts;
                opts.beam_size = static_cast<size_t>(beamSize);
                opts.max_decoding_length = static_cast<size_t>(maxDecodingLength);
                opts.repetition_penalty = (beamSize == 1) ? 1.12f : 1.15f;
                opts.no_repeat_ngram_size = 3;
                opts.disable_unk = true;

                std::vector<ctranslate2::TranslationResult> results;
                if (active.modelType == "m2m100" && !targetPrefix.empty()) {
                    results = active.translator->translate_batch({srcTokens}, {{targetPrefix}}, opts);
                } else {
                    results = active.translator->translate_batch({srcTokens}, opts);
                }

                if (results.empty() || results[0].hypotheses.empty()) {
                    emitJson("{\"ok\":true,\"text\":\"\"}");
                    continue;
                }

                std::vector<std::string> outPieces;
                const auto& hyp = results[0].hypotheses[0];
                outPieces.reserve(hyp.size());
                for (size_t i = 0; i < hyp.size(); ++i) {
                    const std::string& tok = hyp[i];
                    if (i == 0 && !targetPrefix.empty() && tok == targetPrefix) continue;
                    if (tok == "</s>" || tok == "<s>" || tok == "<pad>" || tok == "<unk>") continue;
                    outPieces.push_back(tok);
                }

                std::string decoded;
                sentencepiece::SentencePieceProcessor* decoderSp = active.spTgt ? active.spTgt.get() : active.spSrc.get();
                auto decStatus = decoderSp->Decode(outPieces, &decoded);
                if (!decStatus.ok()) {
                    emitError("SentencePiece decode failed: " + decStatus.ToString());
                    continue;
                }

                emitJson(std::string("{\"ok\":true,\"text\":\"") + escapeJson(decoded) + "\"}");
            } catch (const std::exception& e) {
                emitError(std::string("Translate failed: ") + e.what());
            } catch (...) {
                emitError("Translate failed with unknown native error");
            }
        } else {
            emitError("Unknown command: " + cmd);
        }
    }

    unloadAll();
    return 0;
}
