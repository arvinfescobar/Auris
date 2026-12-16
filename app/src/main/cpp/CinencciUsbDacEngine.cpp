#include "CinencciUsbDacEngine.h"

#include <android/log.h>
#include <pthread.h>
#include <sys/resource.h>
#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <queue>
#include <set>
#include <sstream>
#include <thread>

#define CINENCCI_USB_TAG "CinencciUsbDac"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, CINENCCI_USB_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, CINENCCI_USB_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, CINENCCI_USB_TAG, __VA_ARGS__)

namespace cinencci {

namespace {

constexpr uint8_t USB_DT_CONFIG_DESC = 0x02;
constexpr uint8_t USB_DT_INTERFACE_DESC = 0x04;
constexpr uint8_t USB_DT_ENDPOINT_DESC = 0x05;
constexpr uint8_t USB_DT_CS_INTERFACE = 0x24;
constexpr uint8_t USB_DT_CS_ENDPOINT = 0x25;
constexpr uint8_t USB_DT_SS_EP_COMP = 0x30;

constexpr uint8_t USB_CLASS_AUDIO = 0x01;
constexpr uint8_t USB_SUBCLASS_AUDIOCONTROL = 0x01;
constexpr uint8_t USB_SUBCLASS_AUDIOSTREAMING = 0x02;

constexpr uint8_t UAC_PROTO_1 = 0x00;
constexpr uint8_t UAC_PROTO_2 = 0x20;
constexpr uint8_t UAC_PROTO_3 = 0x30;

constexpr uint8_t AC_HEADER = 0x01;
constexpr uint8_t AC_INPUT_TERMINAL = 0x02;
constexpr uint8_t AC_OUTPUT_TERMINAL = 0x03;
constexpr uint8_t AC_MIXER_UNIT = 0x04;
constexpr uint8_t AC_SELECTOR_UNIT = 0x05;
constexpr uint8_t AC_FEATURE_UNIT = 0x06;
constexpr uint8_t AC_CLOCK_SOURCE = 0x0A;
constexpr uint8_t AC_CLOCK_SELECTOR = 0x0B;
constexpr uint8_t AC_CLOCK_MULTIPLIER = 0x0C;

constexpr uint8_t AS_GENERAL = 0x01;
constexpr uint8_t AS_FORMAT_TYPE = 0x02;

constexpr uint8_t UAC_REQ_SET_CUR = 0x01;
constexpr uint8_t UAC_REQ_GET_CUR = 0x81;
constexpr uint8_t UAC1_REQ_GET_MIN = 0x82;
constexpr uint8_t UAC1_REQ_GET_MAX = 0x83;
constexpr uint8_t UAC1_REQ_GET_RES = 0x84;
constexpr uint8_t UAC2_REQ_CUR = 0x01;
constexpr uint8_t UAC2_REQ_RANGE = 0x02;

constexpr uint8_t CS_SAM_FREQ_CONTROL = 0x01;
constexpr uint8_t CS_CLOCK_VALID_CONTROL = 0x02;
constexpr uint8_t CX_CLOCK_SELECTOR_CONTROL = 0x01;
constexpr uint8_t SU_SELECTOR_CONTROL = 0x01;
constexpr uint8_t FU_MUTE_CONTROL = 0x01;
constexpr uint8_t FU_VOLUME_CONTROL = 0x02;

constexpr uint16_t VID_KTMICRO = 0x31B2;

inline uint16_t readLe16(const uint8_t* p) {
    return static_cast<uint16_t>(p[0]) | (static_cast<uint16_t>(p[1]) << 8);
}

inline int16_t readLeS16(const uint8_t* p) {
    return static_cast<int16_t>(readLe16(p));
}

inline uint32_t readLe24(const uint8_t* p) {
    return static_cast<uint32_t>(p[0]) |
           (static_cast<uint32_t>(p[1]) << 8) |
           (static_cast<uint32_t>(p[2]) << 16);
}

inline uint32_t readLe32(const uint8_t* p) {
    return static_cast<uint32_t>(p[0]) |
           (static_cast<uint32_t>(p[1]) << 8) |
           (static_cast<uint32_t>(p[2]) << 16) |
           (static_cast<uint32_t>(p[3]) << 24);
}

inline void writeLe16(uint8_t* p, uint16_t v) {
    p[0] = static_cast<uint8_t>(v & 0xFF);
    p[1] = static_cast<uint8_t>((v >> 8) & 0xFF);
}

inline void writeLe24(uint8_t* p, uint32_t v) {
    p[0] = static_cast<uint8_t>(v & 0xFF);
    p[1] = static_cast<uint8_t>((v >> 8) & 0xFF);
    p[2] = static_cast<uint8_t>((v >> 16) & 0xFF);
}

inline void writeLe32(uint8_t* p, uint32_t v) {
    p[0] = static_cast<uint8_t>(v & 0xFF);
    p[1] = static_cast<uint8_t>((v >> 8) & 0xFF);
    p[2] = static_cast<uint8_t>((v >> 16) & 0xFF);
    p[3] = static_cast<uint8_t>((v >> 24) & 0xFF);
}

bool isAudiophileOutputTerminal(uint16_t terminalType) {
    // 0x03xx Speaker/Headphone/Desktop/LF/Comm, 0x04xx Headset, 0x06xx Line/SPDIF/RCA
    const uint16_t hi = terminalType & 0xFF00;
    return hi == 0x0300 || hi == 0x0400 || hi == 0x0600;
}

int outputTerminalPriority(uint16_t terminalType) {
    switch (terminalType) {
        case 0x0302: return 100; // Headphones
        case 0x0402: return 95;  // Headset
        case 0x0603: return 90;  // Line connector
        case 0x0301: return 85;  // Speaker
        case 0x0304: return 80;  // Desktop speaker
        case 0x0605: return 75;  // S/PDIF
        default:
            return isAudiophileOutputTerminal(terminalType) ? 50 : 0;
    }
}

const char* usbSpeedName(int speed) {
    switch (speed) {
        case LIBUSB_SPEED_LOW: return "Low-Speed 1.5M";
        case LIBUSB_SPEED_FULL: return "Full-Speed 12M";
        case LIBUSB_SPEED_HIGH: return "High-Speed 480M";
        case LIBUSB_SPEED_SUPER: return "SuperSpeed 5G";
        case LIBUSB_SPEED_SUPER_PLUS: return "SuperSpeed+ 10G";
        default: return "Unknown Speed";
    }
}

} // namespace

CinencciUsbDacEngine::CinencciUsbDacEngine() = default;

CinencciUsbDacEngine::~CinencciUsbDacEngine() {
    stopAndClose();
}

void CinencciUsbDacEngine::appendLog(const std::string& line) {
    std::lock_guard<std::mutex> lock(logMutex_);
    if (logLines_.size() >= 180) {
        logLines_.erase(logLines_.begin());
    }
    logLines_.push_back(line);
    LOGI("%s", line.c_str());
}

std::string CinencciUsbDacEngine::getDiagnosticLog() {
    std::lock_guard<std::mutex> lock(logMutex_);
    std::ostringstream oss;
    for (size_t i = 0; i < logLines_.size(); ++i) {
        if (i > 0) oss << '\n';
        oss << logLines_[i];
    }
    return oss.str();
}

int32_t CinencciUsbDacEngine::computePacketsPerSecond(int32_t usbSpeed, int32_t bInterval) const {
    const int32_t exp = std::max(0, std::min(bInterval - 1, 5));
    const int32_t div = (1 << exp);
    if (usbSpeed == LIBUSB_SPEED_HIGH || usbSpeed == LIBUSB_SPEED_SUPER || usbSpeed == LIBUSB_SPEED_SUPER_PLUS) {
        return std::max(125, 8000 / div);
    }
    return std::max(125, 1000 / div);
}

bool CinencciUsbDacEngine::parseRawConfigurationDescriptors(const uint8_t* raw, int32_t len, ParsedTopology& out) {
    if (!raw || len < 9) return false;

    int32_t pos = 0;
    // If raw starts with Device Descriptor (18 bytes, type 0x01), skip to first Configuration Descriptor (0x02)
    while (pos + 2 <= len) {
        uint8_t dLen = raw[pos];
        uint8_t dType = raw[pos + 1];
        if (dLen < 2 || pos + dLen > len) break;
        if (dType == USB_DT_CONFIG_DESC) break;
        pos += dLen;
    }
    if (pos + 9 > len || raw[pos + 1] != USB_DT_CONFIG_DESC) {
        // Retry scanning from 0 cleanly
        pos = 0;
    }

    int32_t curIntfClass = -1;
    int32_t curIntfSubClass = -1;
    int32_t curIntfProtocol = 0;
    int32_t curIntfNum = -1;
    int32_t curAltSetting = 0;

    bool hasActiveAsAlt = false;
    bool lastEpWasOutIso = false;
    UsbAltSettingProfile curAlt{};

    auto flushCurAlt = [&]() {
        if (hasActiveAsAlt && curAlt.outEndpointAddr != 0 && curAlt.maxPacketBytes > 0) {
            if (curAlt.uacVersion == 0) {
                curAlt.uacVersion = out.uacVersion;
            }
            if (curAlt.channels <= 0) curAlt.channels = 2;
            if (curAlt.subslotSize <= 0) curAlt.subslotSize = 2;
            if (curAlt.bitResolution <= 0) curAlt.bitResolution = curAlt.subslotSize * 8;
            out.outProfiles.push_back(curAlt);
        }
        hasActiveAsAlt = false;
        lastEpWasOutIso = false;
        curAlt = UsbAltSettingProfile{};
    };

    while (pos + 2 <= len) {
        const uint8_t dLen = raw[pos];
        const uint8_t dType = raw[pos + 1];
        if (dLen < 2 || pos + dLen > len) break;
        const uint8_t* d = raw + pos;

        if (dType == USB_DT_INTERFACE_DESC && dLen >= 9) {
            flushCurAlt();
            curIntfNum = d[2];
            curAltSetting = d[3];
            curIntfClass = d[5];
            curIntfSubClass = d[6];
            curIntfProtocol = d[7];

            if (curIntfClass == USB_CLASS_AUDIO && curIntfSubClass == USB_SUBCLASS_AUDIOCONTROL) {
                if (out.acInterface < 0) {
                    out.acInterface = curIntfNum;
                }
                if (curIntfProtocol == UAC_PROTO_3) out.uacVersion = 3;
                else if (curIntfProtocol == UAC_PROTO_2 && out.uacVersion < 2) out.uacVersion = 2;
                else if (curIntfProtocol == UAC_PROTO_1 && out.acInterface == curIntfNum && out.uacVersion != 3) {
                    // Check bcdADC in AC_HEADER if needed; keep UAC1 if protocol=0
                    out.uacVersion = 1;
                }
            } else if (curIntfClass == USB_CLASS_AUDIO && curIntfSubClass == USB_SUBCLASS_AUDIOSTREAMING && curAltSetting > 0) {
                hasActiveAsAlt = true;
                curAlt = UsbAltSettingProfile{};
                curAlt.interfaceNumber = curIntfNum;
                curAlt.altSetting = curAltSetting;
                curAlt.uacVersion = (curIntfProtocol == UAC_PROTO_3) ? 3
                                  : (curIntfProtocol == UAC_PROTO_2) ? 2
                                  : 1;
            }
        } else if (dType == USB_DT_CS_INTERFACE && curIntfClass == USB_CLASS_AUDIO && dLen >= 3) {
            const uint8_t subType = d[2];
            if (curIntfSubClass == USB_SUBCLASS_AUDIOCONTROL) {
                const int32_t acProto = (curIntfProtocol == UAC_PROTO_3) ? 3
                                      : (curIntfProtocol == UAC_PROTO_2) ? 2 : 1;
                if (subType == AC_HEADER && dLen >= 7) {
                    const uint16_t bcdAdc = readLe16(d + 3);
                    if ((bcdAdc >> 8) == 3) out.uacVersion = 3;
                    else if ((bcdAdc >> 8) == 2) out.uacVersion = std::max(out.uacVersion, 2);
                    else if ((bcdAdc >> 8) == 1 && out.uacVersion < 2) out.uacVersion = 1;
                } else if (subType == AC_INPUT_TERMINAL && dLen >= 8) {
                    AcTerminalInfo t;
                    t.id = d[3];
                    t.subtype = AC_INPUT_TERMINAL;
                    t.terminalType = readLe16(d + 4);
                    if (acProto >= 2 && dLen >= 10) {
                        t.clockId = d[8];
                    }
                    out.entities.push_back(std::move(t));
                } else if (subType == AC_OUTPUT_TERMINAL && dLen >= 9) {
                    AcTerminalInfo t;
                    t.id = d[3];
                    t.subtype = AC_OUTPUT_TERMINAL;
                    t.terminalType = readLe16(d + 4);
                    t.sourceId = d[7];
                    if (acProto >= 2 && dLen >= 10) {
                        t.clockId = d[8];
                    }
                    out.entities.push_back(std::move(t));
                } else if (subType == AC_MIXER_UNIT && dLen >= 6) {
                    AcTerminalInfo t;
                    t.id = d[3];
                    t.subtype = AC_MIXER_UNIT;
                    const uint8_t nrIn = d[4];
                    for (uint8_t p = 0; p < nrIn && (5 + p) < dLen; ++p) {
                        t.sourceIds.push_back(d[5 + p]);
                    }
                    if (!t.sourceIds.empty()) t.sourceId = t.sourceIds[0];
                    out.entities.push_back(std::move(t));
                } else if (subType == AC_SELECTOR_UNIT && dLen >= 6) {
                    AcTerminalInfo t;
                    t.id = d[3];
                    t.subtype = AC_SELECTOR_UNIT;
                    const uint8_t nrIn = d[4];
                    for (uint8_t p = 0; p < nrIn && (5 + p) < dLen; ++p) {
                        t.sourceIds.push_back(d[5 + p]);
                    }
                    if (!t.sourceIds.empty()) t.sourceId = t.sourceIds[0];
                    out.entities.push_back(std::move(t));
                } else if (subType == AC_FEATURE_UNIT && dLen >= 6) {
                    AcTerminalInfo t;
                    t.id = d[3];
                    t.subtype = AC_FEATURE_UNIT;
                    t.sourceId = d[4];
                    if (acProto >= 2) {
                        // UAC2/UAC3: 4 bytes per bmaControls entry starting at offset 5
                        const int32_t ctrlEntries = (dLen - 6) / 4;
                        for (int32_t c = 0; c < ctrlEntries; ++c) {
                            const uint32_t bits = readLe32(d + 5 + c * 4);
                            t.controls.push_back(bits);
                            if (c == 0) {
                                if ((bits & 0x03u) != 0) t.hasMasterMute = true;
                                if ((bits & 0x0Cu) != 0) t.hasMasterVolume = true;
                            } else {
                                if ((bits & 0x03u) != 0) t.hasChannelMute = true;
                                if ((bits & 0x0Cu) != 0) t.hasChannelVolume = true;
                            }
                        }
                    } else {
                        // UAC1: bControlSize at d[5], followed by entries up to dLen-1
                        const uint8_t ctrlSize = d[5];
                        if (ctrlSize > 0 && dLen >= 6 + ctrlSize) {
                            const int32_t ctrlEntries = (dLen - 7) / ctrlSize;
                            for (int32_t c = 0; c < ctrlEntries; ++c) {
                                const int off = 6 + c * ctrlSize;
                                const uint32_t bits = (ctrlSize >= 2) ? readLe16(d + off) : d[off];
                                t.controls.push_back(bits);
                                if (c == 0) {
                                    if ((bits & 0x01u) != 0) t.hasMasterMute = true;
                                    if ((bits & 0x02u) != 0) t.hasMasterVolume = true;
                                } else {
                                    if ((bits & 0x01u) != 0) t.hasChannelMute = true;
                                    if ((bits & 0x02u) != 0) t.hasChannelVolume = true;
                                }
                            }
                        }
                    }
                    out.entities.push_back(std::move(t));
                } else if (subType == AC_CLOCK_SOURCE && acProto >= 2 && dLen >= 8) {
                    AcClockInfo c;
                    c.id = d[3];
                    c.subtype = AC_CLOCK_SOURCE;
                    c.bmAttributes = d[4];
                    c.bmControls = d[5];
                    out.clocks.push_back(std::move(c));
                } else if (subType == AC_CLOCK_SELECTOR && acProto >= 2 && dLen >= 6) {
                    AcClockInfo c;
                    c.id = d[3];
                    c.subtype = AC_CLOCK_SELECTOR;
                    const uint8_t nrIn = d[4];
                    for (uint8_t p = 0; p < nrIn && (5 + p) < dLen; ++p) {
                        c.pinClockIds.push_back(d[5 + p]);
                    }
                    out.clocks.push_back(std::move(c));
                } else if (subType == AC_CLOCK_MULTIPLIER && acProto >= 2 && dLen >= 7) {
                    AcClockInfo c;
                    c.id = d[3];
                    c.subtype = AC_CLOCK_MULTIPLIER;
                    c.pinClockIds.push_back(d[6]); // bCSourceID
                    out.clocks.push_back(std::move(c));
                }
            } else if (curIntfSubClass == USB_SUBCLASS_AUDIOSTREAMING && hasActiveAsAlt) {
                if (subType == AS_GENERAL) {
                    if (curAlt.uacVersion >= 2 && dLen >= 16) {
                        curAlt.terminalLink = d[3];
                        const uint8_t fmtType = d[5];
                        const uint32_t bmFormats = readLe32(d + 6);
                        curAlt.channels = d[10];
                        if (fmtType == 1 && (bmFormats & 0x01u) != 0) {
                            curAlt.isRawDsdFormat = false;
                        } else if ((fmtType == 1 && (bmFormats & 0x80000000u) != 0) ||
                                   (fmtType == 4)) {
                            // UAC2/UAC3 TYPE_I_RAW_DATA (bit 31) or Type IV Raw DSD
                            curAlt.isRawDsdFormat = true;
                        } else {
                            hasActiveAsAlt = false;
                        }
                    } else if (curAlt.uacVersion == 1 && dLen >= 7) {
                        curAlt.terminalLink = d[3];
                        const uint16_t wFormatTag = readLe16(d + 5);
                        if (wFormatTag == 0x0001) {
                            curAlt.isRawDsdFormat = false;
                        } else if (wFormatTag == 0x0000 || wFormatTag == 0x1001 || wFormatTag == 0x1002) {
                            curAlt.isRawDsdFormat = true;
                        } else {
                            hasActiveAsAlt = false;
                        }
                    }
                } else if (subType == AS_FORMAT_TYPE && hasActiveAsAlt) {
                    if (curAlt.uacVersion >= 2 && dLen >= 6) {
                        const uint8_t fmtType = d[3];
                        if (fmtType == 1 || fmtType == 4) {
                            curAlt.subslotSize = (d[4] > 0) ? d[4] : 4;
                            curAlt.bitResolution = (d[5] > 0) ? d[5] : 32;
                        } else {
                            hasActiveAsAlt = false;
                        }
                    } else if (curAlt.uacVersion == 1 && dLen >= 11) {
                        const uint8_t fmtType = d[3];
                        if (fmtType == 1 || fmtType == 4) {
                            curAlt.channels = d[4];
                            curAlt.subslotSize = d[5];
                            curAlt.bitResolution = d[6];
                            const uint8_t bSamFreqType = d[7];
                            if (bSamFreqType == 0 && dLen >= 14) {
                                curAlt.continuousMinRate = static_cast<int32_t>(readLe24(d + 8));
                                curAlt.continuousMaxRate = std::min<int32_t>(
                                    MAX_PCM_SAMPLE_RATE, static_cast<int32_t>(readLe24(d + 11)));
                            } else {
                                for (uint8_t r = 0; r < bSamFreqType && (8 + r * 3 + 2) < dLen; ++r) {
                                    const int32_t hz = static_cast<int32_t>(readLe24(d + 8 + r * 3));
                                    if (hz > 0 && hz <= MAX_PCM_SAMPLE_RATE) {
                                        curAlt.discreteRates.push_back(hz);
                                    }
                                }
                            }
                        } else {
                            hasActiveAsAlt = false;
                        }
                    }
                }
            }
        } else if (dType == USB_DT_ENDPOINT_DESC && hasActiveAsAlt && dLen >= 7) {
            lastEpWasOutIso = false;
            const uint8_t epAddr = d[2];
            const uint8_t bmAttr = d[3];
            const uint16_t rawMaxPkt = readLe16(d + 4);
            const uint8_t interval = std::max<uint8_t>(1, d[6]);

            const int32_t basePkt = static_cast<int32_t>(rawMaxPkt & 0x07FFu);
            const int32_t mult = 1 + static_cast<int32_t>((rawMaxPkt >> 11) & 0x03u);
            const int32_t totalMaxPkt = basePkt * mult;
            const uint8_t xferType = bmAttr & 0x03u;
            const uint8_t syncType = (bmAttr >> 2) & 0x03u;
            const uint8_t usageType = (bmAttr >> 4) & 0x03u;

            if (xferType == 0x01u) { // Isochronous
                const bool isIn = (epAddr & 0x80u) != 0;
                if (!isIn && curAlt.outEndpointAddr == 0) {
                    curAlt.outEndpointAddr = epAddr;
                    curAlt.maxPacketBytes = totalMaxPkt;
                    curAlt.isoInterval = interval;
                    curAlt.syncType = syncType;
                    lastEpWasOutIso = true;
                } else if (isIn && (usageType == 0x01u || curAlt.outEndpointAddr != 0) && curAlt.fbEndpointAddr == 0) {
                    curAlt.fbEndpointAddr = epAddr;
                }
            }
        } else if (dType == USB_DT_SS_EP_COMP && hasActiveAsAlt && lastEpWasOutIso && dLen >= 6) {
            // SuperSpeed USB 3.x Endpoint Companion carries wBytesPerInterval (up to 48 KB/interval)
            const int32_t ssBytesPerInterval = static_cast<int32_t>(readLe16(d + 4));
            if (ssBytesPerInterval > curAlt.maxPacketBytes) {
                curAlt.maxPacketBytes = ssBytesPerInterval;
            }
            lastEpWasOutIso = false;
        } else {
            lastEpWasOutIso = false;
        }

        pos += dLen;
    }

    flushCurAlt();
    return out.acInterface >= 0 && !out.outProfiles.empty();
}

int32_t CinencciUsbDacEngine::resolveActualClockSourceId(
    const ParsedTopology& topo,
    int32_t startClockId,
    int32_t& outSelectorId,
    int32_t& outSelectorPin
) {
    outSelectorId = 0;
    outSelectorPin = 1;
    int32_t curId = startClockId;
    std::set<int32_t> visited;
    while (curId > 0 && visited.insert(curId).second) {
        const AcClockInfo* match = nullptr;
        for (const auto& c : topo.clocks) {
            if (c.id == curId) {
                match = &c;
                break;
            }
        }
        if (!match) break;
        if (match->subtype == AC_CLOCK_SOURCE) {
            return match->id;
        }
        if (match->subtype == AC_CLOCK_SELECTOR && !match->pinClockIds.empty()) {
            outSelectorId = match->id;
            outSelectorPin = 1;
            curId = match->pinClockIds[0];
        } else if (!match->pinClockIds.empty()) {
            curId = match->pinClockIds[0];
        } else {
            break;
        }
    }
    for (const auto& c : topo.clocks) {
        if (c.subtype == AC_CLOCK_SOURCE) return c.id;
    }
    return startClockId;
}

void CinencciUsbDacEngine::resolvePathUnits(const ParsedTopology& topo, UsbAltSettingProfile& prof) {
    // Trace InputTerminal (prof.terminalLink) -> FeatureUnits / SelectorUnits -> Best OutputTerminal
    int32_t itClockId = 0;
    for (const auto& e : topo.entities) {
        if (e.id == prof.terminalLink && e.subtype == AC_INPUT_TERMINAL) {
            itClockId = e.clockId;
            break;
        }
    }

    // BFS forward through entity graph to find best playback Output Terminal + path Feature Units
    struct NodePath {
        int32_t id = 0;
        std::vector<int32_t> fUs;
        int32_t selId = 0;
        int32_t selPin = 1;
    };

    std::queue<NodePath> q;
    q.push({prof.terminalLink, {}, 0, 1});
    std::set<int32_t> visited;
    visited.insert(prof.terminalLink);

    int bestScore = -1;
    int32_t bestFu = 0;
    int32_t bestSel = 0;
    int32_t bestSelPin = 1;
    int32_t bestOtClockId = 0;

    while (!q.empty()) {
        NodePath cur = q.front();
        q.pop();

        for (const auto& e : topo.entities) {
            bool feedsFromCur = (e.sourceId == cur.id);
            int matchedPin = 1;
            if (!feedsFromCur && !e.sourceIds.empty()) {
                for (size_t idx = 0; idx < e.sourceIds.size(); ++idx) {
                    if (e.sourceIds[idx] == cur.id) {
                        feedsFromCur = true;
                        matchedPin = static_cast<int>(idx + 1);
                        break;
                    }
                }
            }
            if (!feedsFromCur) continue;

            if (e.subtype == AC_OUTPUT_TERMINAL) {
                const int sc = outputTerminalPriority(e.terminalType);
                if (sc > bestScore) {
                    bestScore = sc;
                    bestFu = cur.fUs.empty() ? 0 : cur.fUs.back();
                    bestSel = cur.selId;
                    bestSelPin = cur.selPin;
                    bestOtClockId = e.clockId;
                }
            } else if (visited.insert(e.id).second) {
                NodePath nxt = cur;
                nxt.id = e.id;
                if (e.subtype == AC_FEATURE_UNIT) {
                    nxt.fUs.push_back(e.id);
                } else if (e.subtype == AC_SELECTOR_UNIT && nxt.selId == 0) {
                    nxt.selId = e.id;
                    nxt.selPin = matchedPin;
                }
                q.push(std::move(nxt));
            }
        }
    }

    if (bestFu == 0) {
        // Fallback: pick any Feature Unit linked to a Headphone/Speaker terminal or first FU
        for (const auto& e : topo.entities) {
            if (e.subtype == AC_FEATURE_UNIT) {
                bestFu = e.id;
                break;
            }
        }
    }

    prof.featureUnitId = bestFu;
    prof.selectorUnitId = bestSel;
    prof.selectorPinIndex = bestSelPin;

    const int32_t rawClk = (itClockId > 0) ? itClockId : bestOtClockId;
    int32_t dummySel = 0;
    int32_t dummyPin = 1;
    prof.clockSourceId = resolveActualClockSourceId(topo, rawClk, dummySel, dummyPin);
}

void CinencciUsbDacEngine::queryUac2ClockRangesLocked(ParsedTopology& topo) {
    if (!devHandle_ || topo.acInterface < 0 || topo.uacVersion < 2) return;

    static const int32_t kStandardRates[] = {
        44100, 48000, 88200, 96000, 176400, 192000, 352800, 384000, 705600, 768000
    };

    for (auto& clk : topo.clocks) {
        if (clk.subtype != AC_CLOCK_SOURCE) continue;
        std::vector<uint8_t> buf(512, 0);
        const uint16_t wValue = (static_cast<uint16_t>(CS_SAM_FREQ_CONTROL) << 8);
        const uint16_t wIndex = (static_cast<uint16_t>(clk.id) << 8) |
                                static_cast<uint16_t>(topo.acInterface & 0xFF);
        const int r = libusb_control_transfer(
            devHandle_,
            LIBUSB_ENDPOINT_IN | LIBUSB_REQUEST_TYPE_CLASS | LIBUSB_RECIPIENT_INTERFACE,
            UAC2_REQ_RANGE,
            wValue,
            wIndex,
            buf.data(),
            static_cast<uint16_t>(buf.size()),
            800
        );
        if (r >= 2) {
            const uint16_t numSubRanges = readLe16(buf.data());
            int offset = 2;
            for (uint16_t s = 0; s < numSubRanges && offset + 12 <= r; ++s) {
                const uint32_t dMin = readLe32(buf.data() + offset);
                const uint32_t dMax = readLe32(buf.data() + offset + 4);
                const uint32_t dRes = readLe32(buf.data() + offset + 8);
                offset += 12;

                if (dRes == 0 || dMin == dMax) {
                    if (dMin > 0 && dMin <= MAX_PCM_SAMPLE_RATE) {
                        clk.supportedRates.push_back(static_cast<int32_t>(dMin));
                    }
                } else {
                    for (int32_t sr : kStandardRates) {
                        if (static_cast<uint32_t>(sr) >= dMin && static_cast<uint32_t>(sr) <= dMax) {
                            clk.supportedRates.push_back(sr);
                        }
                    }
                }
            }
            std::sort(clk.supportedRates.begin(), clk.supportedRates.end());
            clk.supportedRates.erase(
                std::unique(clk.supportedRates.begin(), clk.supportedRates.end()),
                clk.supportedRates.end()
            );
            std::ostringstream oss;
            oss << "UAC2 Clock ID " << clk.id << " GET_RANGE (" << r << "B) rates=[";
            for (size_t i = 0; i < clk.supportedRates.size(); ++i) {
                if (i > 0) oss << ",";
                oss << clk.supportedRates[i];
            }
            oss << "]";
            appendLog(oss.str());
        } else {
            appendLog("UAC2 Clock ID " + std::to_string(clk.id) +
                      " GET_RANGE rc=" + std::to_string(r) + " (" + libusb_error_name(r) + ")");
        }
    }

    for (auto& prof : topo.outProfiles) {
        if (prof.uacVersion >= 2 && prof.discreteRates.empty() && prof.continuousMaxRate == 0) {
            for (const auto& clk : topo.clocks) {
                if (clk.id == prof.clockSourceId && !clk.supportedRates.empty()) {
                    prof.discreteRates = clk.supportedRates;
                    break;
                }
            }
            if (prof.discreteRates.empty()) {
                for (const auto& clk : topo.clocks) {
                    if (!clk.supportedRates.empty()) {
                        prof.discreteRates = clk.supportedRates;
                        break;
                    }
                }
            }
        }
    }
}

const UsbAltSettingProfile* CinencciUsbDacEngine::selectBestProfile(
    const ParsedTopology& topo,
    int32_t reqRate,
    int32_t reqChannels,
    int32_t reqBits,
    int32_t reqStreamMode,
    int32_t& outSelectedRate
) {
    const int32_t safeReqRate = std::max(8000, std::min(reqRate, MAX_PCM_SAMPLE_RATE));
    const int32_t safeReqBits = std::max(16, std::min(reqBits, 32));
    const int32_t safeReqCh = std::max(1, std::min(reqChannels, 2));
    const bool wantRawDsd = (reqStreamMode == USB_STREAM_NATIVE_DSD);

    const UsbAltSettingProfile* bestProf = nullptr;
    int bestScore = -1000000;
    int32_t bestRate = 48000;

    for (const auto& prof : topo.outProfiles) {
        if (prof.outEndpointAddr == 0 || prof.maxPacketBytes <= 0) continue;
        if (wantRawDsd && !prof.isRawDsdFormat) continue;
        if (!wantRawDsd && prof.isRawDsdFormat) continue;

        // Determine closest supported rate on this altSetting
        int32_t candidateRate = safeReqRate;
        bool exactRate = false;
        if (prof.supportsRate(safeReqRate)) {
            candidateRate = safeReqRate;
            exactRate = true;
        } else if (!prof.discreteRates.empty()) {
            // Prefer lowest rate >= reqRate, else highest rate <= 768k
            int32_t above = 0;
            int32_t below = 0;
            for (int32_t r : prof.discreteRates) {
                if (r > MAX_PCM_SAMPLE_RATE) continue;
                if (r >= safeReqRate && (above == 0 || r < above)) above = r;
                if (r <= safeReqRate && r > below) below = r;
            }
            candidateRate = (above > 0) ? above : ((below > 0) ? below : prof.discreteRates.front());
        } else if (prof.continuousMaxRate > 0) {
            candidateRate = std::max(prof.continuousMinRate, std::min(safeReqRate, prof.continuousMaxRate));
            exactRate = (candidateRate == safeReqRate);
        }

        // Compute USB bandwidth capacity check for candidateRate
        const int32_t pktsPerSec = computePacketsPerSecond(usbSpeedCode_.load(), prof.isoInterval);
        const int32_t frameBytes = prof.channels * prof.subslotSize;
        const int32_t maxSamplesPerPkt = (frameBytes > 0) ? (prof.maxPacketBytes / frameBytes) : 0;
        const int32_t neededSamplesCeil = (candidateRate + pktsPerSec - 1) / pktsPerSec;
        if (neededSamplesCeil > maxSamplesPerPkt && prof.continuousMaxRate == 0 && prof.discreteRates.empty()) {
            continue;
        }

        int score = 0;
        if (maxSamplesPerPkt > 0 && neededSamplesCeil <= maxSamplesPerPkt) {
            score += 1500; // Prefer alt-settings whose ISO wMaxPacketSize accommodates full bandwidth (e.g. 768kHz/32-bit)
        }
        if (prof.channels == safeReqCh) score += 2000;
        else if (prof.channels == 2) score += 1500;

        if (exactRate) score += 5000;
        else if (candidateRate > safeReqRate) score += 1000;

        if (prof.bitResolution == safeReqBits) {
            score += 3000;
            // For 24-bit source / DoP-24: slightly prefer native 3-byte subslot if available, else 4-byte container
            if (safeReqBits == 24 && prof.subslotSize == 3) score += 200;
            else if (safeReqBits == 32 && prof.subslotSize == 4) score += 200;
        } else if (prof.bitResolution > safeReqBits) {
            score += 2000 - (prof.bitResolution - safeReqBits) * 10;
        } else {
            score += 500 + prof.bitResolution * 10;
        }

        if (prof.fbEndpointAddr != 0) score += 50; // Async explicit feedback
        if (prof.featureUnitId > 0) score += 20;

        if (score > bestScore) {
            bestScore = score;
            bestProf = &prof;
            bestRate = candidateRate;
        }
    }

    outSelectedRate = bestRate;
    return bestProf;
}

bool CinencciUsbDacEngine::claimAudioInterfacesLocked(int32_t acIf, int32_t asIf) {
    if (!devHandle_) return false;
    int r = libusb_set_auto_detach_kernel_driver(devHandle_, 1);
    appendLog("libusb_set_auto_detach_kernel_driver(1) rc=" + std::to_string(r));

    auto claimOne = [&](int32_t ifNum, const char* tag) -> bool {
        if (ifNum < 0) return true;
        int cr = libusb_claim_interface(devHandle_, ifNum);
        if (cr == LIBUSB_ERROR_BUSY || cr == LIBUSB_ERROR_ACCESS) {
            const int dr = libusb_detach_kernel_driver(devHandle_, ifNum);
            appendLog(std::string("Explicit detach kernel ") + tag + " if#" + std::to_string(ifNum) +
                      " rc=" + std::to_string(dr) + " (" + libusb_error_name(dr) + ")");
            cr = libusb_claim_interface(devHandle_, ifNum);
        }
        appendLog(std::string("Claim ") + tag + " if#" + std::to_string(ifNum) +
                  " rc=" + std::to_string(cr) + " (" + libusb_error_name(cr) + ")");
        if (cr != LIBUSB_SUCCESS) {
            lastLibusbError_.store(cr);
            return false;
        }
        return true;
    };

    if (!claimOne(acIf, "AC")) return false;
    acClaimed_ = true;
    claimedAcIntf_ = acIf;

    if (asIf != acIf) {
        if (!claimOne(asIf, "AS_OUT")) return false;
        asClaimed_ = true;
        claimedAsIntf_ = asIf;
    }
    return true;
}

bool CinencciUsbDacEngine::configureClockLocked(const UsbAltSettingProfile& prof, int32_t sampleRate) {
    if (!devHandle_) return false;

    if (prof.uacVersion >= 2 && prof.clockSourceId > 0) {
        // If there is a Clock Selector, verify or select pin 1
        // Set Clock Source frequency via UAC2 SET_CUR (4 bytes LE)
        uint8_t freqBuf[4];
        writeLe32(freqBuf, static_cast<uint32_t>(sampleRate));
        const uint16_t wValue = (static_cast<uint16_t>(CS_SAM_FREQ_CONTROL) << 8);
        const uint16_t wIndex = (static_cast<uint16_t>(prof.clockSourceId) << 8) |
                                static_cast<uint16_t>(claimedAcIntf_ & 0xFF);
        int rc = libusb_control_transfer(
            devHandle_,
            LIBUSB_ENDPOINT_OUT | LIBUSB_REQUEST_TYPE_CLASS | LIBUSB_RECIPIENT_INTERFACE,
            UAC2_REQ_CUR,
            wValue,
            wIndex,
            freqBuf,
            4,
            1000
        );
        appendLog("UAC2 Clock Source ID " + std::to_string(prof.clockSourceId) +
                  " SET_CUR " + std::to_string(sampleRate) + " Hz -> rc=" +
                  std::to_string(rc) + " (" + libusb_error_name(rc) + ")");

        // Check actual readback + optional Clock Valid Control (non-fatal on STALL for KT02H20/budget bridges)
        uint8_t readFreq[4] = {0};
        int rr = libusb_control_transfer(
            devHandle_,
            LIBUSB_ENDPOINT_IN | LIBUSB_REQUEST_TYPE_CLASS | LIBUSB_RECIPIENT_INTERFACE,
            UAC2_REQ_CUR,
            wValue,
            wIndex,
            readFreq,
            4,
            600
        );
        if (rr == 4) {
            appendLog("UAC2 Clock Source GET_CUR verified: " + std::to_string(readLe32(readFreq)) + " Hz");
        }

        uint8_t clkValid = 1;
        const uint16_t valWValue = (static_cast<uint16_t>(CS_CLOCK_VALID_CONTROL) << 8);
        int vr = libusb_control_transfer(
            devHandle_,
            LIBUSB_ENDPOINT_IN | LIBUSB_REQUEST_TYPE_CLASS | LIBUSB_RECIPIENT_INTERFACE,
            UAC2_REQ_CUR,
            valWValue,
            wIndex,
            &clkValid,
            1,
            400
        );
        if (vr == 1) {
            appendLog("UAC2 Clock Valid=" + std::to_string(static_cast<int>(clkValid)));
        }
        return rc >= 0 || rc == LIBUSB_ERROR_PIPE;
    }

    if (prof.uacVersion == 1 && prof.outEndpointAddr != 0) {
        uint8_t freqBuf[3];
        writeLe24(freqBuf, static_cast<uint32_t>(sampleRate));
        const uint16_t wValue = (static_cast<uint16_t>(CS_SAM_FREQ_CONTROL) << 8);
        const uint16_t wIndex = prof.outEndpointAddr;
        int rc = libusb_control_transfer(
            devHandle_,
            LIBUSB_ENDPOINT_OUT | LIBUSB_REQUEST_TYPE_CLASS | LIBUSB_RECIPIENT_ENDPOINT,
            UAC_REQ_SET_CUR,
            wValue,
            wIndex,
            freqBuf,
            3,
            800
        );
        appendLog("UAC1 Endpoint 0x" +
                  ([&]() { char b[8]; std::snprintf(b, sizeof(b), "%02x", wIndex); return std::string(b); })() +
                  " SET_CUR " + std::to_string(sampleRate) + " Hz -> rc=" +
                  std::to_string(rc) + " (" + libusb_error_name(rc) + ")");
        return rc >= 0 || rc == LIBUSB_ERROR_PIPE;
    }

    return true;
}

void CinencciUsbDacEngine::setFeatureUnitMuteLocked(bool mute, int32_t channels) {
    if (!devHandle_ || featureUnitId_ <= 0 || claimedAcIntf_ < 0) {
        featureUnitMuted_.store(false, std::memory_order_release);
        return;
    }
    const uint16_t wIndex = (static_cast<uint16_t>(featureUnitId_) << 8) |
                            static_cast<uint16_t>(claimedAcIntf_ & 0xFF);
    const uint8_t reqSet = (uacVersion_.load() >= 2) ? UAC2_REQ_CUR : UAC_REQ_SET_CUR;
    const int maxCh = isKtMicro_.load() ? std::max(2, channels) : std::max(1, channels);
    for (int ch = 0; ch <= maxCh; ++ch) {
        uint8_t muteVal = mute ? 1u : 0u;
        const uint16_t wVal = (static_cast<uint16_t>(FU_MUTE_CONTROL) << 8) | static_cast<uint16_t>(ch);
        int mr = libusb_control_transfer(
            devHandle_,
            LIBUSB_ENDPOINT_OUT | LIBUSB_REQUEST_TYPE_CLASS | LIBUSB_RECIPIENT_INTERFACE,
            reqSet,
            wVal,
            wIndex,
            &muteVal,
            1,
            350
        );
        if (!mute && (mr >= 0 || ch == 0)) {
            appendLog("Feature Unit ID " + std::to_string(featureUnitId_) +
                      " ch=" + std::to_string(ch) + " UNMUTE rc=" + std::to_string(mr));
        }
    }
    featureUnitMuted_.store(mute, std::memory_order_release);
}

void CinencciUsbDacEngine::configureFeatureUnitLocked(
    const UsbAltSettingProfile& prof,
    bool enableHwVolume,
    float hwVolFrac,
    bool isKtMicro,
    bool startMuted
) {
    (void)isKtMicro;
    if (!devHandle_ || claimedAcIntf_ < 0) return;

    // 1. Ensure Selector Unit (if any on Playback chain) is switched to USB Streaming pin
    if (prof.selectorUnitId > 0) {
        uint8_t pin = static_cast<uint8_t>(std::max(1, prof.selectorPinIndex));
        const uint16_t wValue = (static_cast<uint16_t>(SU_SELECTOR_CONTROL) << 8);
        const uint16_t wIndex = (static_cast<uint16_t>(prof.selectorUnitId) << 8) |
                                static_cast<uint16_t>(claimedAcIntf_ & 0xFF);
        const uint8_t bReq = (prof.uacVersion >= 2) ? UAC2_REQ_CUR : UAC_REQ_SET_CUR;
        int sr = libusb_control_transfer(
            devHandle_,
            LIBUSB_ENDPOINT_OUT | LIBUSB_REQUEST_TYPE_CLASS | LIBUSB_RECIPIENT_INTERFACE,
            bReq,
            wValue,
            wIndex,
            &pin,
            1,
            400
        );
        appendLog("Selector Unit ID " + std::to_string(prof.selectorUnitId) + " pin=" +
                  std::to_string(pin) + " rc=" + std::to_string(sr));
    }

    if (prof.featureUnitId <= 0) {
        featureUnitId_ = 0;
        featureUnitMuted_.store(false, std::memory_order_release);
        appendLog("No Feature Unit on playback path (direct DAC output)");
        return;
    }

    featureUnitId_ = prof.featureUnitId;
    const uint16_t wIndex = (static_cast<uint16_t>(prof.featureUnitId) << 8) |
                            static_cast<uint16_t>(claimedAcIntf_ & 0xFF);

    // 2. Query Volume Min/Max/Res (in 1/256 dB) before applying mute/volume
    bool foundRange = false;
    for (int ch = 0; ch <= std::min(prof.channels, 2) && !foundRange; ++ch) {
        const uint16_t wVal = (static_cast<uint16_t>(FU_VOLUME_CONTROL) << 8) | static_cast<uint16_t>(ch);
        if (prof.uacVersion >= 2) {
            uint8_t rng[16] = {0};
            int rr = libusb_control_transfer(
                devHandle_,
                LIBUSB_ENDPOINT_IN | LIBUSB_REQUEST_TYPE_CLASS | LIBUSB_RECIPIENT_INTERFACE,
                UAC2_REQ_RANGE,
                wVal,
                wIndex,
                rng,
                sizeof(rng),
                500
            );
            if (rr >= 8) {
                volMinDb256_ = readLeS16(rng + 2);
                volMaxDb256_ = readLeS16(rng + 4);
                volResDb256_ = std::max<int16_t>(1, readLeS16(rng + 6));
                foundRange = true;
            }
        } else {
            uint8_t vMin[2] = {0}, vMax[2] = {0}, vRes[2] = {0};
            int r1 = libusb_control_transfer(devHandle_, 0xA1, UAC1_REQ_GET_MIN, wVal, wIndex, vMin, 2, 400);
            int r2 = libusb_control_transfer(devHandle_, 0xA1, UAC1_REQ_GET_MAX, wVal, wIndex, vMax, 2, 400);
            int r3 = libusb_control_transfer(devHandle_, 0xA1, UAC1_REQ_GET_RES, wVal, wIndex, vRes, 2, 400);
            if (r1 == 2 && r2 == 2) {
                volMinDb256_ = readLeS16(vMin);
                volMaxDb256_ = readLeS16(vMax);
                volResDb256_ = (r3 == 2) ? std::max<int16_t>(1, readLeS16(vRes)) : 256;
                foundRange = true;
            }
        }
    }

    hasHardwareVol_ = foundRange;
    if (foundRange) {
        appendLog("Feature Unit ID " + std::to_string(prof.featureUnitId) +
                  " volume range [" + std::to_string(volMinDb256_ / 256.0f) + " dB .. " +
                  std::to_string(volMaxDb256_ / 256.0f) + " dB]");
    }

    // 3. Apply MUTE during interface/clock lock if requested (eliminates startup electrical pop),
    // or UNMUTE immediately if resuming live playback.
    setFeatureUnitMuteLocked(startMuted, prof.channels);

    // 4. Set hardware volume: 0 dBFS unity for strict bit-perfect / DoP / Native DSD, or user fraction
    const bool isDsdOrDop = activeStreamMode_.load() != USB_STREAM_PCM;
    hwVolumeEnabled_.store(enableHwVolume && !isDsdOrDop);
    hwVolumeFraction_.store(isDsdOrDop ? 1.0f : std::max(0.0f, std::min(1.0f, hwVolFrac)));
    setHardwareVolume((enableHwVolume && !isDsdOrDop) ? hwVolFrac : 1.0f);
}

void CinencciUsbDacEngine::setHardwareVolume(float fraction) {
    const float clamped = std::max(0.0f, std::min(1.0f, fraction));
    hwVolumeFraction_.store(clamped, std::memory_order_release);
    if (!devHandle_ || featureUnitId_ <= 0 || claimedAcIntf_ < 0) return;

    const int16_t unityMax = (volMaxDb256_ > 0 && volMinDb256_ < 0) ? 0 : volMaxDb256_;
    int16_t targetRaw = unityMax;
    if (clamped < 0.999f) {
        const float span = static_cast<float>(unityMax - volMinDb256_);
        targetRaw = static_cast<int16_t>(std::round(static_cast<float>(volMinDb256_) + span * clamped));
        if (volResDb256_ > 1) {
            const int32_t offset = targetRaw - volMinDb256_;
            targetRaw = static_cast<int16_t>(volMinDb256_ + (offset / volResDb256_) * volResDb256_);
        }
        targetRaw = std::max(volMinDb256_, std::min(unityMax, targetRaw));
    }
    hwVolumeRaw16_.store(targetRaw, std::memory_order_release);

    uint8_t volBytes[2];
    writeLe16(volBytes, static_cast<uint16_t>(targetRaw));
    const uint16_t wIndex = (static_cast<uint16_t>(featureUnitId_) << 8) |
                            static_cast<uint16_t>(claimedAcIntf_ & 0xFF);
    const uint8_t reqSet = (uacVersion_.load() >= 2) ? UAC2_REQ_CUR : UAC_REQ_SET_CUR;
    const int maxCh = std::max(2, actualChannels_.load());
    for (int ch = 0; ch <= maxCh; ++ch) {
        const uint16_t wVal = (static_cast<uint16_t>(FU_VOLUME_CONTROL) << 8) | static_cast<uint16_t>(ch);
        libusb_control_transfer(
            devHandle_,
            LIBUSB_ENDPOINT_OUT | LIBUSB_REQUEST_TYPE_CLASS | LIBUSB_RECIPIENT_INTERFACE,
            reqSet,
            wVal,
            wIndex,
            volBytes,
            2,
            250
        );
    }
}

void CinencciUsbDacEngine::setDuckGain(float gain) {
    duckGain_.store(std::max(0.0f, std::min(1.0f, gain)), std::memory_order_release);
}

bool CinencciUsbDacEngine::openAndStart(
    int32_t sysFd,
    const uint8_t* rawDescriptors,
    int32_t rawDescLen,
    int32_t vendorId,
    int32_t productId,
    int32_t requestedSampleRate,
    int32_t requestedChannels,
    int32_t requestedBits,
    bool hardwareVolumeMode,
    float initialVolumeFraction,
    int32_t streamMode,
    bool startPaused
) {
    stopAndClose();

    std::lock_guard<std::mutex> lock(apiMutex_);
    {
        std::lock_guard<std::mutex> lck(logMutex_);
        logLines_.clear();
    }

    if (sysFd < 0) {
        appendLog("ERROR: Invalid Android USB file descriptor");
        return false;
    }

    const int32_t safeStreamMode = (streamMode == USB_STREAM_DOP || streamMode == USB_STREAM_NATIVE_DSD)
        ? streamMode
        : USB_STREAM_PCM;
    activeStreamMode_.store(safeStreamMode, std::memory_order_release);
    dopIdleOddFrame_.store(false, std::memory_order_release);

    vendorId_.store(vendorId);
    productId_.store(productId);
    const bool ktMicro = (static_cast<uint16_t>(vendorId) == VID_KTMICRO);
    isKtMicro_.store(ktMicro);

    {
        char hdr[192];
        std::snprintf(hdr, sizeof(hdr),
                      "Opening Generic Driver (libusb) VID=%04X PID=%04X fd=%d req=%dHz/%dch/%dbit mode=%d%s",
                      vendorId & 0xFFFF, productId & 0xFFFF, sysFd,
                      requestedSampleRate, requestedChannels, requestedBits, safeStreamMode,
                      ktMicro ? " [Extended DAC Quirk Mode]" : "");
        appendLog(hdr);
    }

    int rc = libusb_set_option(nullptr, LIBUSB_OPTION_NO_DEVICE_DISCOVERY, nullptr);
    if (rc != LIBUSB_SUCCESS && rc != LIBUSB_ERROR_NOT_SUPPORTED) {
        appendLog("libusb_set_option(NO_DEVICE_DISCOVERY) rc=" + std::to_string(rc));
    }

    rc = libusb_init(&usbCtx_);
    if (rc != LIBUSB_SUCCESS || !usbCtx_) {
        lastLibusbError_.store(rc);
        appendLog("ERROR: libusb_init failed rc=" + std::to_string(rc));
        return false;
    }

    rc = libusb_wrap_sys_device(usbCtx_, static_cast<intptr_t>(sysFd), &devHandle_);
    if (rc != LIBUSB_SUCCESS || !devHandle_) {
        lastLibusbError_.store(rc);
        appendLog("ERROR: libusb_wrap_sys_device failed rc=" + std::to_string(rc) +
                  " (" + libusb_error_name(rc) + ")");
        libusb_exit(usbCtx_);
        usbCtx_ = nullptr;
        return false;
    }

    libusb_device* dev = libusb_get_device(devHandle_);
    const int speed = dev ? libusb_get_device_speed(dev) : LIBUSB_SPEED_UNKNOWN;
    usbSpeedCode_.store(speed);
    appendLog(std::string("Wrapped USB FD cleanly • Link: ") + usbSpeedName(speed));

    ParsedTopology topo;
    bool parsedOk = false;
    if (rawDescriptors && rawDescLen >= 9) {
        parsedOk = parseRawConfigurationDescriptors(rawDescriptors, rawDescLen, topo);
        appendLog("Raw descriptors from UsbDeviceConnection: len=" + std::to_string(rawDescLen) +
                  " parsed=" + (parsedOk ? "OK" : "FAIL"));
    }

    if (!parsedOk) {
        appendLog("ERROR: Failed to locate valid UAC1/2/3 AudioControl + Playback AudioStreaming descriptors");
        libusb_close(devHandle_);
        devHandle_ = nullptr;
        libusb_exit(usbCtx_);
        usbCtx_ = nullptr;
        return false;
    }

    for (auto& p : topo.outProfiles) {
        resolvePathUnits(topo, p);
    }

    // Important: Query UAC2 Clock Source GET_RANGE before picking final altSetting + sampleRate
    queryUac2ClockRangesLocked(topo);

    int32_t chosenRate = 48000;
    const UsbAltSettingProfile* chosen = selectBestProfile(
        topo, requestedSampleRate, requestedChannels, requestedBits, safeStreamMode, chosenRate);
    if (!chosen) {
        appendLog("ERROR: No matching Playback AudioStreaming endpoint found for requested mode");
        libusb_close(devHandle_);
        devHandle_ = nullptr;
        libusb_exit(usbCtx_);
        usbCtx_ = nullptr;
        return false;
    }

    UsbAltSettingProfile profile = *chosen;
    uacVersion_.store(profile.uacVersion);
    selectedAltSetting_.store(profile.altSetting);
    actualSampleRate_.store(chosenRate);
    actualChannels_.store(profile.channels);
    actualSubslotBytes_.store(profile.subslotSize);
    actualBitResolution_.store(profile.bitResolution);
    maxPacketBytes_.store(profile.maxPacketBytes);
    outEndpointAddr_ = profile.outEndpointAddr;
    fbEndpointAddr_ = profile.fbEndpointAddr;
    isAsyncMode_ = (profile.syncType == 1);

    const int32_t pktsPerSec = computePacketsPerSecond(speed, profile.isoInterval);
    packetsPerSecond_.store(pktsPerSec);
    packetsPerTransfer_.store(std::max(4, std::min(32, pktsPerSec / 250)));

    {
        char msg[240];
        std::snprintf(msg, sizeof(msg),
                      "Selected UAC%d AC#%d AS#%d Alt#%d • %dHz %dch %dbit (subslot=%dB rawDsd=%d) epOut=0x%02X epFb=0x%02X sync=%d maxPkt=%dB pkt/s=%d",
                      profile.uacVersion, topo.acInterface, profile.interfaceNumber, profile.altSetting,
                      chosenRate, profile.channels, profile.bitResolution, profile.subslotSize,
                      profile.isRawDsdFormat ? 1 : 0,
                      profile.outEndpointAddr, profile.fbEndpointAddr, profile.syncType,
                      profile.maxPacketBytes, pktsPerSec);
        appendLog(msg);
    }

    // 1. Detach snd-usb-audio & claim AC + Playback AS
    if (!claimAudioInterfacesLocked(topo.acInterface, profile.interfaceNumber)) {
        stopAndClose();
        return false;
    }

    // 2. Keep Feature Unit MUTED cleanly BEFORE touching altSetting or clock PLL (eliminates electrical startup pop)
    configureFeatureUnitLocked(profile, hardwareVolumeMode, initialVolumeFraction, ktMicro, true);

    // 3. Force zero-bandwidth alt 0 cleanly (without libusb_reset_device!)
    int zrc = libusb_set_interface_alt_setting(devHandle_, profile.interfaceNumber, 0);
    appendLog("Reset AS if#" + std::to_string(profile.interfaceNumber) + " alt=0 rc=" + std::to_string(zrc));

    // 4. Configure UAC2/UAC3 Clock Source before switching active altSetting
    if (profile.uacVersion >= 2) {
        configureClockLocked(profile, chosenRate);
    }

    // 5. Switch to active Isochronous AudioStreaming altSetting (> 0)
    int arc = libusb_set_interface_alt_setting(devHandle_, profile.interfaceNumber, profile.altSetting);
    appendLog("Set AS if#" + std::to_string(profile.interfaceNumber) +
              " alt=" + std::to_string(profile.altSetting) + " rc=" + std::to_string(arc) +
              " (" + libusb_error_name(arc) + ")");
    if (arc != LIBUSB_SUCCESS) {
        lastLibusbError_.store(arc);
        stopAndClose();
        return false;
    }

    // 6. UAC1 endpoint rate control (must run AFTER active altSetting is selected)
    if (profile.uacVersion == 1 || ktMicro) {
        configureClockLocked(profile, chosenRate);
    }
    // Brief PLL clock lock settle before ISO streaming / unmuting
    std::this_thread::sleep_for(std::chrono::milliseconds(20));

    // 7. Compute Q16.16 nominal feedback parameters
    const uint64_t nomQ16 = (static_cast<uint64_t>(chosenRate) << 16) / static_cast<uint64_t>(pktsPerSec);
    const uint32_t nom32 = static_cast<uint32_t>(std::max<uint64_t>(1ULL << 16, nomQ16));
    nominalSamplesPerPktQ16_.store(nom32);
    currentSamplesPerPktQ16_.store(nom32);
    minSamplesPerPktQ16_.store(static_cast<uint32_t>((static_cast<uint64_t>(nom32) * 95ULL) / 100ULL));
    maxSamplesPerPktQ16_.store(static_cast<uint32_t>((static_cast<uint64_t>(nom32) * 105ULL) / 100ULL));
    phaseAccumulatorQ16_ = 0;

    ringBuffer_.reset();
    const size_t frameBytes = static_cast<size_t>(std::max(2, profile.channels * profile.subslotSize));
    const size_t prefillFrames = static_cast<size_t>(std::clamp((chosenRate * 14) / 1000, 128, 16384));
    prefillThresholdBytes_.store(prefillFrames * frameBytes, std::memory_order_release);
    awaitingPrefill_.store(true, std::memory_order_release);
    unmutePending_.store(!startPaused, std::memory_order_release);

    isOpen_.store(true);
    isPaused_.store(startPaused);
    isDisconnected_.store(false);
    abortWrites_.store(false);
    stopRequested_.store(false);
    isoSubmitted_.store(0);
    isoCompleted_.store(0);
    isoErrors_.store(0);
    underruns_.store(0);
    framesWrittenRing_.store(0);
    framesSentUsb_.store(0);
    lastLibusbError_.store(0);
    pcmFadeTotalFrames_.store(0, std::memory_order_release);
    pcmFadeRemainingFrames_.store(0, std::memory_order_release);

    if (!startIsoTransfersLocked()) {
        stopAndClose();
        return false;
    }

    // Keep Feature Unit muted until Kotlin writes >= 14 ms prefill into ringBuffer_ (unmuted in writeRawBytes/drain)
    isStreaming_.store(true);
    appendLog("Generic Driver ISO playback started cleanly (startPaused=" + std::to_string(startPaused ? 1 : 0) +
              ", prefillGate=" + std::to_string(prefillFrames) + "f)");
    return true;
}

bool CinencciUsbDacEngine::startIsoTransfersLocked() {
    if (!devHandle_ || !usbCtx_) return false;

    const int32_t numPkts = packetsPerTransfer_.load();
    const int32_t maxPktBytes = maxPacketBytes_.load();
    const size_t xferBufBytes = static_cast<size_t>(numPkts) * static_cast<size_t>(maxPktBytes);
    scratchChunk_.assign(static_cast<size_t>(maxPktBytes), 0);

    stopRequested_.store(false);
    activeInflightTransfers_.store(0);

    // Allocate & submit Feedback IN transfers first if async endpoint present
    if (fbEndpointAddr_ != 0 && isAsyncMode_) {
        const int32_t fbPktBytes = (usbSpeedCode_.load() >= LIBUSB_SPEED_HIGH) ? 4 : 3;
        fbTransfers_.resize(NUM_ISO_FB_TRANSFERS, nullptr);
        fbTransferBuffers_.resize(NUM_ISO_FB_TRANSFERS);
        for (int i = 0; i < NUM_ISO_FB_TRANSFERS; ++i) {
            fbTransferBuffers_[i].assign(static_cast<size_t>(fbPktBytes), 0);
            libusb_transfer* t = libusb_alloc_transfer(1);
            if (!t) continue;
            libusb_fill_iso_transfer(
                t, devHandle_, fbEndpointAddr_,
                fbTransferBuffers_[i].data(), fbPktBytes, 1,
                &CinencciUsbDacEngine::onIsoFbTransferComplete, this, 1000
            );
            libusb_set_iso_packet_lengths(t, static_cast<unsigned int>(fbPktBytes));
            fbTransfers_[i] = t;
            activeInflightTransfers_.fetch_add(1, std::memory_order_acq_rel);
            const int sr = libusb_submit_transfer(t);
            if (sr != LIBUSB_SUCCESS) {
                activeInflightTransfers_.fetch_sub(1, std::memory_order_acq_rel);
                appendLog("Async Feedback IN submit warning rc=" + std::to_string(sr));
                break;
            }
        }
    }

    // Allocate & submit Isochronous OUT transfer ring
    outTransfers_.resize(NUM_ISO_OUT_TRANSFERS, nullptr);
    outTransferBuffers_.resize(NUM_ISO_OUT_TRANSFERS);
    int submittedCount = 0;

    for (int i = 0; i < NUM_ISO_OUT_TRANSFERS; ++i) {
        outTransferBuffers_[i].assign(xferBufBytes, 0);
        libusb_transfer* t = libusb_alloc_transfer(numPkts);
        if (!t) {
            appendLog("ERROR: libusb_alloc_transfer failed at index " + std::to_string(i));
            return false;
        }
        outTransfers_[i] = t;

        uint8_t* ptr = outTransferBuffers_[i].data();
        int totalLen = 0;
        for (int p = 0; p < numPkts; ++p) {
            int32_t pktLen = 0;
            fillIsoOutPacket(ptr + totalLen, pktLen);
            t->iso_packet_desc[p].length = static_cast<unsigned int>(pktLen);
            totalLen += pktLen;
        }

        libusb_fill_iso_transfer(
            t, devHandle_, outEndpointAddr_,
            ptr, totalLen, numPkts,
            &CinencciUsbDacEngine::onIsoOutTransferComplete, this, 1500
        );

        activeInflightTransfers_.fetch_add(1, std::memory_order_acq_rel);
        const int sr = libusb_submit_transfer(t);
        if (sr != LIBUSB_SUCCESS) {
            activeInflightTransfers_.fetch_sub(1, std::memory_order_acq_rel);
            lastLibusbError_.store(sr);
            appendLog("ERROR: ISO OUT submit failed rc=" + std::to_string(sr) +
                      " (" + libusb_error_name(sr) + ")");
            if (submittedCount == 0) return false;
            break;
        }
        submittedCount++;
        isoSubmitted_.fetch_add(1, std::memory_order_relaxed);
    }

    eventThreadRunning_.store(true);
    eventThread_ = std::thread(&CinencciUsbDacEngine::eventLoopThreadFn, this);
    return submittedCount > 0;
}

void CinencciUsbDacEngine::eventLoopThreadFn() {
#if defined(__ANDROID__) || defined(__linux__)
    pthread_setname_np(pthread_self(), "cinencci_usb_iso");
#endif
    setpriority(PRIO_PROCESS, 0, -19);
    int consecutiveErrors = 0;
    while (eventThreadRunning_.load(std::memory_order_acquire)) {
        if (!usbCtx_) break;
        struct timeval tv{0, 10000}; // 10 ms poll window
        int r = libusb_handle_events_timeout_completed(usbCtx_, &tv, nullptr);
        if (r == LIBUSB_SUCCESS || r == LIBUSB_ERROR_INTERRUPTED) {
            consecutiveErrors = 0;
        } else {
            if (r == LIBUSB_ERROR_NO_DEVICE || r == LIBUSB_ERROR_NOT_FOUND) {
                isDisconnected_.store(true, std::memory_order_release);
                lastLibusbError_.store(r);
                break;
            }
            if (stopRequested_.load(std::memory_order_acquire)) {
                lastLibusbError_.store(r);
                break;
            }
            consecutiveErrors++;
            lastLibusbError_.store(r);
            if (consecutiveErrors == 1) {
                appendLog("WARN: transient libusb event error rc=" + std::to_string(r) + " (" + libusb_error_name(r) + ")");
            }
            if (consecutiveErrors > 15) {
                break;
            }
            std::this_thread::sleep_for(std::chrono::milliseconds(5));
        }
        if (stopRequested_.load(std::memory_order_acquire) &&
            activeInflightTransfers_.load(std::memory_order_acquire) <= 0) {
            break;
        }
    }
}

void LIBUSB_CALL CinencciUsbDacEngine::onIsoOutTransferComplete(struct libusb_transfer* transfer) {
    auto* self = reinterpret_cast<CinencciUsbDacEngine*>(transfer ? transfer->user_data : nullptr);
    if (self) self->handleIsoOutTransfer(transfer);
}

void LIBUSB_CALL CinencciUsbDacEngine::onIsoFbTransferComplete(struct libusb_transfer* transfer) {
    auto* self = reinterpret_cast<CinencciUsbDacEngine*>(transfer ? transfer->user_data : nullptr);
    if (self) self->handleIsoFbTransfer(transfer);
}

void CinencciUsbDacEngine::handleIsoFbTransfer(struct libusb_transfer* transfer) {
    if (!transfer) return;
    if (stopRequested_.load(std::memory_order_acquire) || isDisconnected_.load(std::memory_order_acquire)) {
        activeInflightTransfers_.fetch_sub(1, std::memory_order_acq_rel);
        return;
    }

    if (transfer->status == LIBUSB_TRANSFER_COMPLETED && transfer->num_iso_packets > 0) {
        const auto& desc = transfer->iso_packet_desc[0];
        if (desc.status == LIBUSB_TRANSFER_COMPLETED && desc.actual_length >= 3) {
            const uint8_t* p = transfer->buffer;
            uint32_t q16 = 0;
            if (desc.actual_length >= 4 && usbSpeedCode_.load(std::memory_order_relaxed) >= LIBUSB_SPEED_HIGH) {
                // UAC2 HS 16.16 format (value in lower bits: integer = bits[31:16], frac = bits[15:0])
                q16 = readLe32(p);
            } else {
                // FS 10.14 format -> shift left 2 bits to Q16.16
                q16 = readLe24(p) << 2;
            }
            const uint32_t minQ = minSamplesPerPktQ16_.load(std::memory_order_relaxed);
            const uint32_t maxQ = maxSamplesPerPktQ16_.load(std::memory_order_relaxed);
            if (q16 >= minQ && q16 <= maxQ) {
                // Smooth single-packet async SOF jitter with 3/4 damping
                const uint32_t prevQ = currentSamplesPerPktQ16_.load(std::memory_order_relaxed);
                const uint32_t smoothedQ = (prevQ > 0)
                    ? static_cast<uint32_t>(((static_cast<uint64_t>(prevQ) * 3ULL) + static_cast<uint64_t>(q16)) >> 2)
                    : q16;
                currentSamplesPerPktQ16_.store(smoothedQ, std::memory_order_release);
            }
        }
    } else if (transfer->status == LIBUSB_TRANSFER_NO_DEVICE) {
        isDisconnected_.store(true, std::memory_order_release);
        activeInflightTransfers_.fetch_sub(1, std::memory_order_acq_rel);
        return;
    }

    const int sr = libusb_submit_transfer(transfer);
    if (sr != LIBUSB_SUCCESS) {
        if (sr == LIBUSB_ERROR_NO_DEVICE) {
            isDisconnected_.store(true, std::memory_order_release);
        }
        activeInflightTransfers_.fetch_sub(1, std::memory_order_acq_rel);
    }
}

void CinencciUsbDacEngine::fillIsoOutPacket(uint8_t* dst, int32_t& outLenBytes) {
    const uint32_t q16Rate = currentSamplesPerPktQ16_.load(std::memory_order_acquire);
    const int32_t ch = actualChannels_.load(std::memory_order_relaxed);
    const int32_t subslot = actualSubslotBytes_.load(std::memory_order_relaxed);
    const int32_t frameBytes = std::max(2, ch * subslot);
    const int32_t maxPkt = maxPacketBytes_.load(std::memory_order_relaxed);
    const int32_t maxFramesInPkt = (frameBytes > 0) ? (maxPkt / frameBytes) : 0;
    const int32_t mode = activeStreamMode_.load(std::memory_order_relaxed);

    phaseAccumulatorQ16_ += q16Rate;
    int32_t framesNeeded = static_cast<int32_t>(phaseAccumulatorQ16_ >> 16);
    phaseAccumulatorQ16_ &= 0xFFFFu;
    framesNeeded = std::max(1, std::min(framesNeeded, maxFramesInPkt));

    const size_t wantedBytes = static_cast<size_t>(framesNeeded) * static_cast<size_t>(frameBytes);
    outLenBytes = static_cast<int32_t>(wantedBytes);

    auto fillUsbSilence = [&](uint8_t* buf, size_t len) {
        if (len == 0) return;
        if (mode == USB_STREAM_NATIVE_DSD) {
            std::memset(buf, 0x69, len);
        } else if (mode == USB_STREAM_DOP) {
            const size_t stride = static_cast<size_t>(std::max(1, ch)) * static_cast<size_t>(subslot);
            bool odd = dopIdleOddFrame_.load(std::memory_order_relaxed);
            size_t pos = 0;
            while (pos + stride <= len) {
                const uint8_t marker = odd ? 0xFAu : 0x05u;
                odd = !odd;
                for (int32_t c = 0; c < ch; ++c) {
                    if (subslot >= 4) {
                        buf[pos + 0] = 0x00u;
                        buf[pos + 1] = 0x69u;
                        buf[pos + 2] = 0x69u;
                        buf[pos + 3] = marker;
                    } else if (subslot == 3) {
                        buf[pos + 0] = 0x69u;
                        buf[pos + 1] = 0x69u;
                        buf[pos + 2] = marker;
                    } else {
                        buf[pos + 0] = 0x69u;
                        buf[pos + 1] = marker;
                    }
                    pos += static_cast<size_t>(subslot);
                }
            }
            if (pos < len) std::memset(buf + pos, 0x69, len - pos);
            dopIdleOddFrame_.store(odd, std::memory_order_relaxed);
        } else {
            std::memset(buf, 0, len);
        }
    };

    if (isPaused_.load(std::memory_order_acquire) ||
        stopRequested_.load(std::memory_order_acquire) ||
        awaitingPrefill_.load(std::memory_order_acquire)) {
        fillUsbSilence(dst, wantedBytes);
        return;
    }

    const size_t got = ringBuffer_.readAligned(dst, wantedBytes, static_cast<size_t>(frameBytes));
    if (got > 0 && mode == USB_STREAM_PCM) {
        int32_t remFade = pcmFadeRemainingFrames_.load(std::memory_order_acquire);
        const int32_t totFade = pcmFadeTotalFrames_.load(std::memory_order_relaxed);
        if (remFade > 0 && totFade > 0) {
            const int32_t gotFrames = static_cast<int32_t>(got / static_cast<size_t>(frameBytes));
            const int32_t framesToFade = std::min(gotFrames, remFade);
            for (int32_t f = 0; f < framesToFade; ++f) {
                const int32_t doneIdx = totFade - (remFade - f);
                const float gain = static_cast<float>(doneIdx + 1) / static_cast<float>(totFade);
                const size_t frameBase = static_cast<size_t>(f) * static_cast<size_t>(frameBytes);
                for (int32_t c = 0; c < ch; ++c) {
                    const size_t sOff = frameBase + static_cast<size_t>(c) * static_cast<size_t>(subslot);
                    if (subslot == 2) {
                        const int16_t s = static_cast<int16_t>(
                            static_cast<uint16_t>(dst[sOff]) |
                            (static_cast<uint16_t>(dst[sOff + 1]) << 8));
                        const int32_t scaled = static_cast<int32_t>(static_cast<float>(s) * gain);
                        const int16_t out = static_cast<int16_t>(std::clamp(scaled, -32768, 32767));
                        dst[sOff] = static_cast<uint8_t>(out & 0xFF);
                        dst[sOff + 1] = static_cast<uint8_t>((out >> 8) & 0xFF);
                    } else if (subslot == 3) {
                        uint32_t u = static_cast<uint32_t>(dst[sOff]) |
                                     (static_cast<uint32_t>(dst[sOff + 1]) << 8) |
                                     (static_cast<uint32_t>(dst[sOff + 2]) << 16);
                        if (u & 0x800000u) u |= 0xFF000000u;
                        const int32_t s24 = static_cast<int32_t>(u);
                        const int32_t out = std::clamp(
                            static_cast<int32_t>(static_cast<double>(s24) * static_cast<double>(gain)),
                            -8388608, 8388607);
                        dst[sOff] = static_cast<uint8_t>(out & 0xFF);
                        dst[sOff + 1] = static_cast<uint8_t>((out >> 8) & 0xFF);
                        dst[sOff + 2] = static_cast<uint8_t>((out >> 16) & 0xFF);
                    } else if (subslot >= 4) {
                        const int32_t s32 = static_cast<int32_t>(
                            static_cast<uint32_t>(dst[sOff]) |
                            (static_cast<uint32_t>(dst[sOff + 1]) << 8) |
                            (static_cast<uint32_t>(dst[sOff + 2]) << 16) |
                            (static_cast<uint32_t>(dst[sOff + 3]) << 24));
                        const double scaled = static_cast<double>(s32) * static_cast<double>(gain);
                        const int32_t out = (scaled >= 2147483647.0)
                            ? INT32_MAX
                            : (scaled <= -2147483648.0 ? INT32_MIN : static_cast<int32_t>(scaled));
                        dst[sOff] = static_cast<uint8_t>(out & 0xFF);
                        dst[sOff + 1] = static_cast<uint8_t>((out >> 8) & 0xFF);
                        dst[sOff + 2] = static_cast<uint8_t>((out >> 16) & 0xFF);
                        dst[sOff + 3] = static_cast<uint8_t>((out >> 24) & 0xFF);
                    }
                }
            }
            pcmFadeRemainingFrames_.store(std::max(0, remFade - framesToFade), std::memory_order_release);
        }
    }
    if (got < wantedBytes) {
        fillUsbSilence(dst + got, wantedBytes - got);
        if (got == 0 && framesWrittenRing_.load(std::memory_order_relaxed) > 0) {
            underruns_.fetch_add(1, std::memory_order_relaxed);
        }
    }
    framesSentUsb_.fetch_add(static_cast<uint64_t>(got / static_cast<size_t>(frameBytes)), std::memory_order_relaxed);
}

void CinencciUsbDacEngine::handleIsoOutTransfer(struct libusb_transfer* transfer) {
    if (!transfer) return;

    if (transfer->status == LIBUSB_TRANSFER_COMPLETED) {
        isoCompleted_.fetch_add(1, std::memory_order_relaxed);
    } else if (transfer->status == LIBUSB_TRANSFER_NO_DEVICE) {
        isDisconnected_.store(true, std::memory_order_release);
        activeInflightTransfers_.fetch_sub(1, std::memory_order_acq_rel);
        ringSpaceCv_.notify_all();
        ringDrainCv_.notify_all();
        return;
    } else if (transfer->status != LIBUSB_TRANSFER_CANCELLED) {
        isoErrors_.fetch_add(1, std::memory_order_relaxed);
        lastLibusbError_.store(transfer->status);
    }

    if (stopRequested_.load(std::memory_order_acquire) || isDisconnected_.load(std::memory_order_acquire)) {
        activeInflightTransfers_.fetch_sub(1, std::memory_order_acq_rel);
        ringSpaceCv_.notify_all();
        ringDrainCv_.notify_all();
        return;
    }

    uint8_t* base = transfer->buffer;
    int totalBytes = 0;
    for (int p = 0; p < transfer->num_iso_packets; ++p) {
        int32_t pktLen = 0;
        fillIsoOutPacket(base + totalBytes, pktLen);
        transfer->iso_packet_desc[p].length = static_cast<unsigned int>(pktLen);
        totalBytes += pktLen;
    }
    transfer->length = totalBytes;

    const int sr = libusb_submit_transfer(transfer);
    if (sr == LIBUSB_SUCCESS) {
        isoSubmitted_.fetch_add(1, std::memory_order_relaxed);
    } else {
        if (sr == LIBUSB_ERROR_NO_DEVICE) {
            isDisconnected_.store(true, std::memory_order_release);
        }
        lastLibusbError_.store(sr);
        activeInflightTransfers_.fetch_sub(1, std::memory_order_acq_rel);
    }
    if (writeWaiters_.load(std::memory_order_relaxed) > 0) {
        ringSpaceCv_.notify_one();
    }
    if (drainWaiters_.load(std::memory_order_relaxed) > 0 && ringBuffer_.availableRead() == 0) {
        ringDrainCv_.notify_all();
    }
}

int32_t CinencciUsbDacEngine::writeRawBytes(const uint8_t* data, int32_t byteCount) {
    if (!data || byteCount <= 0) return 0;
    if (!isOpen_.load(std::memory_order_acquire) || !isStreaming_.load(std::memory_order_acquire)) {
        return -1;
    }
    if (isDisconnected_.load(std::memory_order_acquire)) {
        return -32;
    }
    if (abortWrites_.load(std::memory_order_acquire)) {
        return 0;
    }

    const int32_t ch = actualChannels_.load(std::memory_order_relaxed);
    const int32_t subslot = actualSubslotBytes_.load(std::memory_order_relaxed);
    const size_t frameBytes = static_cast<size_t>(std::max(2, ch * subslot));

    int32_t totalWritten = 0;
    int spinIdle = 0;
    while (totalWritten < byteCount) {
        if (abortWrites_.load(std::memory_order_acquire) ||
            stopRequested_.load(std::memory_order_acquire) ||
            isDisconnected_.load(std::memory_order_acquire)) {
            break;
        }
        const size_t remaining = static_cast<size_t>(byteCount - totalWritten);
        const size_t w = ringBuffer_.write(data + totalWritten, remaining);
        if (w > 0) {
            totalWritten += static_cast<int32_t>(w);
            framesWrittenRing_.fetch_add(static_cast<uint64_t>(w / frameBytes), std::memory_order_relaxed);
            spinIdle = 0;
            if (awaitingPrefill_.load(std::memory_order_acquire) &&
                !isPaused_.load(std::memory_order_acquire)) {
                const size_t threshold = prefillThresholdBytes_.load(std::memory_order_relaxed);
                if (ringBuffer_.availableRead() >= threshold) {
                    if (activeStreamMode_.load(std::memory_order_acquire) == USB_STREAM_PCM) {
                        const int32_t sr = std::max(8000, actualSampleRate_.load(std::memory_order_relaxed));
                        const int32_t rampFrames = std::clamp(sr / 60, 128, 2048);
                        pcmFadeTotalFrames_.store(rampFrames, std::memory_order_release);
                        pcmFadeRemainingFrames_.store(rampFrames, std::memory_order_release);
                    }
                    if (unmutePending_.exchange(false, std::memory_order_acq_rel) ||
                        featureUnitMuted_.load(std::memory_order_acquire)) {
                        std::lock_guard<std::mutex> lk(apiMutex_);
                        if (featureUnitMuted_.load(std::memory_order_acquire)) {
                            setFeatureUnitMuteLocked(false, ch);
                        }
                    }
                    awaitingPrefill_.store(false, std::memory_order_release);
                }
            }
        } else {
            const bool paused = isPaused_.load(std::memory_order_acquire);
            if (paused) {
                spinIdle = 0;
            } else {
                spinIdle++;
                if (spinIdle > 380) {
                    // 380 * ~12ms = ~4.5s stalled USB ring -> treat as disconnect/stall
                    return -110;
                }
            }
            writeWaiters_.fetch_add(1, std::memory_order_relaxed);
            {
                std::unique_lock<std::mutex> lk(ringNotifyMutex_);
                ringSpaceCv_.wait_for(lk, std::chrono::milliseconds(paused ? 50 : 12), [&]() {
                    return abortWrites_.load(std::memory_order_acquire) ||
                           stopRequested_.load(std::memory_order_acquire) ||
                           isDisconnected_.load(std::memory_order_acquire) ||
                           (!isPaused_.load(std::memory_order_acquire) &&
                            ringBuffer_.availableWrite() >= std::min<size_t>(remaining, frameBytes));
                });
            }
            writeWaiters_.fetch_sub(1, std::memory_order_relaxed);
        }
    }
    return isDisconnected_.load(std::memory_order_acquire) ? -32 : totalWritten;
}

bool CinencciUsbDacEngine::pause() {
    isPaused_.store(true, std::memory_order_release);
    ringSpaceCv_.notify_all();
    ringDrainCv_.notify_all();
    return true;
}

bool CinencciUsbDacEngine::resume() {
    const int32_t ch = actualChannels_.load(std::memory_order_relaxed);
    if (ringBuffer_.availableRead() == 0) {
        awaitingPrefill_.store(true, std::memory_order_release);
        unmutePending_.store(true, std::memory_order_release);
    } else {
        if (unmutePending_.exchange(false, std::memory_order_acq_rel) ||
            featureUnitMuted_.load(std::memory_order_acquire)) {
            std::lock_guard<std::mutex> lock(apiMutex_);
            if (featureUnitMuted_.load(std::memory_order_acquire)) {
                setFeatureUnitMuteLocked(false, ch);
            }
        }
        awaitingPrefill_.store(false, std::memory_order_release);
    }
    if (activeStreamMode_.load(std::memory_order_acquire) == USB_STREAM_PCM) {
        const int32_t sr = std::max(8000, actualSampleRate_.load(std::memory_order_relaxed));
        const int32_t rampFrames = std::clamp(sr / 60, 128, 2048);
        pcmFadeTotalFrames_.store(rampFrames, std::memory_order_release);
        pcmFadeRemainingFrames_.store(rampFrames, std::memory_order_release);
    } else {
        pcmFadeTotalFrames_.store(0, std::memory_order_release);
        pcmFadeRemainingFrames_.store(0, std::memory_order_release);
    }
    isPaused_.store(false, std::memory_order_release);
    ringSpaceCv_.notify_all();
    return true;
}

bool CinencciUsbDacEngine::flush() {
    ringBuffer_.reset();
    pcmFadeTotalFrames_.store(0, std::memory_order_release);
    pcmFadeRemainingFrames_.store(0, std::memory_order_release);
    awaitingPrefill_.store(true, std::memory_order_release);
    ringSpaceCv_.notify_all();
    ringDrainCv_.notify_all();
    return true;
}

bool CinencciUsbDacEngine::drain(int32_t timeoutMs) {
    // Ensure super-short streams (< prefill threshold) still unmute & drain cleanly at EOS
    if (awaitingPrefill_.exchange(false, std::memory_order_acq_rel)) {
        if (unmutePending_.exchange(false, std::memory_order_acq_rel) ||
            featureUnitMuted_.load(std::memory_order_acquire)) {
            std::lock_guard<std::mutex> lock(apiMutex_);
            if (featureUnitMuted_.load(std::memory_order_acquire)) {
                setFeatureUnitMuteLocked(false, actualChannels_.load(std::memory_order_relaxed));
            }
        }
    }
    const auto deadline = std::chrono::steady_clock::now() + std::chrono::milliseconds(std::max(50, timeoutMs));
    drainWaiters_.fetch_add(1, std::memory_order_relaxed);
    while (std::chrono::steady_clock::now() < deadline) {
        if (stopRequested_.load(std::memory_order_acquire) ||
            isDisconnected_.load(std::memory_order_acquire) ||
            abortWrites_.load(std::memory_order_acquire)) {
            drainWaiters_.fetch_sub(1, std::memory_order_relaxed);
            return true;
        }
        if (ringBuffer_.availableRead() == 0) {
            drainWaiters_.fetch_sub(1, std::memory_order_relaxed);
            const int32_t pktsPerSec = std::max(1, packetsPerSecond_.load(std::memory_order_relaxed));
            const int32_t pktsPerXfer = std::max(1, packetsPerTransfer_.load(std::memory_order_relaxed));
            const int32_t inflight = std::max(1, activeInflightTransfers_.load(std::memory_order_relaxed));
            const int64_t inflightMs = std::clamp(
                (static_cast<int64_t>(inflight) * static_cast<int64_t>(pktsPerXfer) * 1000LL) / pktsPerSec,
                12LL, 64LL);
            std::this_thread::sleep_for(std::chrono::milliseconds(inflightMs));
            return true;
        }
        std::unique_lock<std::mutex> lk(ringNotifyMutex_);
        ringDrainCv_.wait_until(lk, deadline, [&]() {
            return stopRequested_.load(std::memory_order_acquire) ||
                   isDisconnected_.load(std::memory_order_acquire) ||
                   abortWrites_.load(std::memory_order_acquire) ||
                   ringBuffer_.availableRead() == 0;
        });
    }
    drainWaiters_.fetch_sub(1, std::memory_order_relaxed);
    return true;
}

void CinencciUsbDacEngine::abortWrites() {
    abortWrites_.store(true, std::memory_order_release);
    ringSpaceCv_.notify_all();
    ringDrainCv_.notify_all();
}

void CinencciUsbDacEngine::stopIsoTransfersAndThreads() {
    stopRequested_.store(true, std::memory_order_release);
    isStreaming_.store(false, std::memory_order_release);

    for (auto* t : outTransfers_) {
        if (t) libusb_cancel_transfer(t);
    }
    for (auto* t : fbTransfers_) {
        if (t) libusb_cancel_transfer(t);
    }

    const auto deadline = std::chrono::steady_clock::now() + std::chrono::milliseconds(500);
    while (activeInflightTransfers_.load(std::memory_order_acquire) > 0 &&
           std::chrono::steady_clock::now() < deadline) {
        std::this_thread::sleep_for(std::chrono::milliseconds(4));
    }

    eventThreadRunning_.store(false, std::memory_order_release);
    if (eventThread_.joinable()) {
        eventThread_.join();
    }

    for (auto* t : outTransfers_) {
        if (t) libusb_free_transfer(t);
    }
    outTransfers_.clear();
    outTransferBuffers_.clear();

    for (auto* t : fbTransfers_) {
        if (t) libusb_free_transfer(t);
    }
    fbTransfers_.clear();
    fbTransferBuffers_.clear();
}

void CinencciUsbDacEngine::stopAndClose() {
    std::lock_guard<std::mutex> lock(apiMutex_);
    abortWrites_.store(true, std::memory_order_release);
    stopIsoTransfersAndThreads();

    if (devHandle_) {
        if (asClaimed_ && claimedAsIntf_ >= 0 && !isDisconnected_.load(std::memory_order_acquire)) {
            libusb_set_interface_alt_setting(devHandle_, claimedAsIntf_, 0);
            libusb_release_interface(devHandle_, claimedAsIntf_);
        }
        if (acClaimed_ && claimedAcIntf_ >= 0 && !isDisconnected_.load(std::memory_order_acquire)) {
            libusb_release_interface(devHandle_, claimedAcIntf_);
        }
        libusb_close(devHandle_);
        devHandle_ = nullptr;
    }

    acClaimed_ = false;
    asClaimed_ = false;
    claimedAcIntf_ = -1;
    claimedAsIntf_ = -1;

    if (usbCtx_) {
        libusb_exit(usbCtx_);
        usbCtx_ = nullptr;
    }

    isOpen_.store(false, std::memory_order_release);
    isPaused_.store(false, std::memory_order_release);
    ringBuffer_.reset();
}

UsbDacTelemetrySnapshot CinencciUsbDacEngine::getTelemetry() {
    UsbDacTelemetrySnapshot s;
    s.isDeviceOpen = isOpen_.load(std::memory_order_acquire);
    s.isStreaming = isStreaming_.load(std::memory_order_acquire);
    s.isPaused = isPaused_.load(std::memory_order_acquire);
    s.isDisconnected = isDisconnected_.load(std::memory_order_acquire);
    s.vendorId = vendorId_.load(std::memory_order_relaxed);
    s.productId = productId_.load(std::memory_order_relaxed);
    s.uacVersion = uacVersion_.load(std::memory_order_relaxed);
    s.usbSpeedCode = usbSpeedCode_.load(std::memory_order_relaxed);
    s.acInterface = claimedAcIntf_;
    s.asInterface = claimedAsIntf_;
    s.altSetting = selectedAltSetting_.load(std::memory_order_relaxed);
    s.sampleRate = actualSampleRate_.load(std::memory_order_relaxed);
    s.channels = actualChannels_.load(std::memory_order_relaxed);
    s.subslotBytes = actualSubslotBytes_.load(std::memory_order_relaxed);
    s.bitResolution = actualBitResolution_.load(std::memory_order_relaxed);
    s.maxPacketBytes = maxPacketBytes_.load(std::memory_order_relaxed);
    s.packetsPerSecond = packetsPerSecond_.load(std::memory_order_relaxed);
    s.hasFeedbackEndpoint = (fbEndpointAddr_ != 0);
    s.isAsyncMode = isAsyncMode_;
    s.feedbackFreqQ16 = currentSamplesPerPktQ16_.load(std::memory_order_relaxed);
    s.featureUnitId = featureUnitId_;
    s.hasHardwareVolume = hasHardwareVol_;
    s.hardwareVolumeFraction = hwVolumeFraction_.load(std::memory_order_relaxed);
    s.hardwareVolumeRaw16 = hwVolumeRaw16_.load(std::memory_order_relaxed);
    s.isKtMicroQuirkApplied = isKtMicro_.load(std::memory_order_relaxed);
    s.isoTransfersSubmitted = isoSubmitted_.load(std::memory_order_relaxed);
    s.isoTransfersCompleted = isoCompleted_.load(std::memory_order_relaxed);
    s.isoTransferErrors = isoErrors_.load(std::memory_order_relaxed);
    s.underrunEvents = underruns_.load(std::memory_order_relaxed);
    s.framesWrittenToRing = framesWrittenRing_.load(std::memory_order_relaxed);
    s.framesSentToUsb = framesSentUsb_.load(std::memory_order_relaxed);
    s.lastLibusbError = lastLibusbError_.load(std::memory_order_relaxed);

    const int32_t mode = activeStreamMode_.load(std::memory_order_relaxed);
    s.isRawDsdActive = (mode == USB_STREAM_NATIVE_DSD);
    s.isDopActive = (mode == USB_STREAM_DOP);

    const int32_t frameBytes = std::max(2, s.channels * s.subslotBytes);
    s.ringFilledFrames = static_cast<int32_t>(ringBuffer_.availableRead() / static_cast<size_t>(frameBytes));
    if (s.sampleRate > 0) {
        const int32_t pktsPerSec = std::max(1, s.packetsPerSecond);
        const int32_t pktsPerXfer = std::max(1, packetsPerTransfer_.load(std::memory_order_relaxed));
        const int32_t inflight = std::max(0, activeInflightTransfers_.load(std::memory_order_relaxed));
        const int64_t ringMs = (static_cast<int64_t>(s.ringFilledFrames) * 1000LL) / s.sampleRate;
        const int64_t inflightMs = (inflight > 0)
            ? std::clamp(
                (static_cast<int64_t>(inflight) * static_cast<int64_t>(pktsPerXfer) * 1000LL) / pktsPerSec,
                4LL, 64LL)
            : 0LL;
        s.estimatedLatencyMs = static_cast<int32_t>(ringMs + inflightMs);
    }
    return s;
}

} // namespace cinencci
