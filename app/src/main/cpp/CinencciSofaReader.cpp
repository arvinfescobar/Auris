#define _FILE_OFFSET_BITS 64
#include "CinencciSofaReader.h"

#include "kiss_fftr.h"
#include "zlib.h"

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <fcntl.h>
#include <limits>
#include <map>
#include <sys/stat.h>
#include <unistd.h>
#include <utility>
#include <vector>

namespace cinencci {

namespace {

constexpr float kPi = 3.14159265358979323846f;
constexpr float kRadToDeg = 180.0f / kPi;
constexpr uint64_t kInvalidAddr = 0xFFFFFFFFFFFFFFFFULL;
constexpr size_t kMaxMetaReadBytes = 32u * 1024u * 1024u; // Safety cap for non-IR metadata/coords
constexpr size_t kMaxChunkBytes = 64u * 1024u * 1024u;    // Safety cap per compressed/raw chunk

inline float clampf(float v, float lo, float hi) {
    return std::max(lo, std::min(hi, v));
}

inline float wrapDeg(float deg) {
    float r = std::fmod(deg + 180.0f, 360.0f);
    if (r < 0.0f) r += 360.0f;
    return r - 180.0f;
}

inline std::string toLowerAscii(std::string s) {
    for (char& ch : s) {
        if (ch >= 'A' && ch <= 'Z') ch = static_cast<char>(ch - 'A' + 'a');
    }
    return s;
}

inline std::string trimString(const char* data, size_t len) {
    size_t actual = 0;
    while (actual < len && data[actual] != '\0') ++actual;
    while (actual > 0 && (data[actual - 1] == ' ' || data[actual - 1] == '\r' ||
                          data[actual - 1] == '\n' || data[actual - 1] == '\t')) {
        --actual;
    }
    size_t start = 0;
    while (start < actual && (data[start] == ' ' || data[start] == '\t')) {
        ++start;
    }
    return std::string(data + start, actual - start);
}

inline int bytesNeededForMax(uint64_t maxVal) {
    int b = 1;
    uint64_t v = maxVal >> 8;
    while (v > 0 && b < 8) {
        v >>= 8;
        ++b;
    }
    return b;
}

// ============================================================================
// 64-bit File Reader Abstraction
// ============================================================================

class BinaryFileReader {
public:
    BinaryFileReader() = default;
    ~BinaryFileReader() { close(); }

    BinaryFileReader(const BinaryFileReader&) = delete;
    BinaryFileReader& operator=(const BinaryFileReader&) = delete;

    bool open(const std::string& path) {
        close();
        fd_ = ::open(path.c_str(), O_RDONLY);
        if (fd_ < 0) return false;
        struct stat st{};
        if (::fstat(fd_, &st) != 0 || st.st_size <= 0) {
            close();
            return false;
        }
        size_ = static_cast<uint64_t>(st.st_size);
        return true;
    }

    void close() {
        if (fd_ >= 0) {
            ::close(fd_);
            fd_ = -1;
        }
        size_ = 0;
    }

    uint64_t size() const { return size_; }

    bool readAt(uint64_t offset, void* dst, size_t len) const {
        if (fd_ < 0 || offset > size_ || len > size_ - offset) return false;
        uint8_t* p = static_cast<uint8_t*>(dst);
        size_t remaining = len;
        uint64_t cur = offset;
        while (remaining > 0) {
            const ssize_t n = ::pread(fd_, p, remaining, static_cast<off_t>(cur));
            if (n <= 0) return false;
            p += n;
            cur += static_cast<uint64_t>(n);
            remaining -= static_cast<size_t>(n);
        }
        return true;
    }

    bool readU8(uint64_t& pos, uint8_t& out) const {
        if (!readAt(pos, &out, 1)) return false;
        pos += 1;
        return true;
    }

    bool readLE(uint64_t& pos, int nbytes, uint64_t& out) const {
        if (nbytes <= 0 || nbytes > 8) return false;
        uint8_t buf[8]{};
        if (!readAt(pos, buf, static_cast<size_t>(nbytes))) return false;
        pos += static_cast<uint64_t>(nbytes);
        uint64_t v = 0;
        for (int i = nbytes - 1; i >= 0; --i) {
            v = (v << 8) | buf[i];
        }
        out = v;
        return true;
    }

    bool readBE(uint64_t& pos, int nbytes, uint64_t& out) const {
        if (nbytes <= 0 || nbytes > 8) return false;
        uint8_t buf[8]{};
        if (!readAt(pos, buf, static_cast<size_t>(nbytes))) return false;
        pos += static_cast<uint64_t>(nbytes);
        uint64_t v = 0;
        for (int i = 0; i < nbytes; ++i) {
            v = (v << 8) | buf[i];
        }
        out = v;
        return true;
    }

    bool readCString(uint64_t& pos, size_t maxLen, std::string& out) const {
        out.clear();
        std::vector<char> chunk(256);
        uint64_t cur = pos;
        while (out.size() < maxLen && cur < size_) {
            const size_t toRead = std::min<size_t>(chunk.size(), std::min<uint64_t>(maxLen - out.size(), size_ - cur));
            if (!readAt(cur, chunk.data(), toRead)) return false;
            for (size_t i = 0; i < toRead; ++i) {
                if (chunk[i] == '\0') {
                    pos = cur + i + 1;
                    return true;
                }
                out.push_back(chunk[i]);
            }
            cur += toRead;
        }
        pos = cur;
        return false;
    }

private:
    int fd_ = -1;
    uint64_t size_ = 0;
};

// ============================================================================
// Typed Value Unpacking (LE/BE Float64, Float32, Int16/32/64)
// ============================================================================

enum class NumericKind {
    Unknown,
    Float32,
    Float64,
    Int8,
    UInt8,
    Int16,
    UInt16,
    Int32,
    UInt32,
    Int64,
    UInt64
};

struct DataTypeDesc {
    uint8_t classId = 0;
    uint32_t bitField = 0;
    uint32_t size = 0;
    bool bigEndian = false;
    bool isSigned = true;
    NumericKind kind = NumericKind::Unknown;
    bool isString = false;
    bool isVarLen = false;
    bool isVarLenString = false;
};

inline float unpackNumeric(const uint8_t* ptr, const DataTypeDesc& dt) {
    const uint32_t s = dt.size;
    if (dt.kind == NumericKind::Float64 && s == 8) {
        uint64_t bits = 0;
        if (!dt.bigEndian) {
            std::memcpy(&bits, ptr, 8);
        } else {
            for (int i = 0; i < 8; ++i) bits = (bits << 8) | ptr[i];
        }
        double d = 0.0;
        std::memcpy(&d, &bits, 8);
        return static_cast<float>(d);
    }
    if (dt.kind == NumericKind::Float32 && s == 4) {
        uint32_t bits = 0;
        if (!dt.bigEndian) {
            std::memcpy(&bits, ptr, 4);
        } else {
            for (int i = 0; i < 4; ++i) bits = (bits << 8) | ptr[i];
        }
        float f = 0.0f;
        std::memcpy(&f, &bits, 4);
        return f;
    }
    if (s == 1) {
        return dt.isSigned ? static_cast<float>(static_cast<int8_t>(ptr[0]))
                           : static_cast<float>(ptr[0]);
    }
    if (s == 2) {
        uint16_t raw = dt.bigEndian
            ? static_cast<uint16_t>((ptr[0] << 8) | ptr[1])
            : static_cast<uint16_t>(ptr[0] | (ptr[1] << 8));
        return dt.isSigned ? static_cast<float>(static_cast<int16_t>(raw))
                           : static_cast<float>(raw);
    }
    if (s == 3) {
        int32_t raw = dt.bigEndian
            ? ((static_cast<int32_t>(ptr[0]) << 16) | (static_cast<int32_t>(ptr[1]) << 8) | ptr[2])
            : (static_cast<int32_t>(ptr[0]) | (static_cast<int32_t>(ptr[1]) << 8) | (static_cast<int32_t>(ptr[2]) << 16));
        if (dt.isSigned && (raw & 0x00800000)) raw |= ~0x00FFFFFF;
        return static_cast<float>(raw);
    }
    if (s == 4) {
        uint32_t raw = dt.bigEndian
            ? (static_cast<uint32_t>(ptr[0]) << 24) | (static_cast<uint32_t>(ptr[1]) << 16) |
              (static_cast<uint32_t>(ptr[2]) << 8) | ptr[3]
            : static_cast<uint32_t>(ptr[0]) | (static_cast<uint32_t>(ptr[1]) << 8) |
              (static_cast<uint32_t>(ptr[2]) << 16) | (static_cast<uint32_t>(ptr[3]) << 24);
        return dt.isSigned ? static_cast<float>(static_cast<int32_t>(raw))
                           : static_cast<float>(raw);
    }
    if (s == 8) {
        uint64_t raw = 0;
        if (!dt.bigEndian) {
            std::memcpy(&raw, ptr, 8);
        } else {
            for (int i = 0; i < 8; ++i) raw = (raw << 8) | ptr[i];
        }
        return dt.isSigned ? static_cast<float>(static_cast<int64_t>(raw))
                           : static_cast<float>(raw);
    }
    return 0.0f;
}

// ============================================================================
// Generic Parsed Dataset & Attribute Model (Shared between HDF5 & NetCDF-3)
// ============================================================================

struct Hdf5Filter {
    uint16_t id = 0;      // 1 = deflate, 2 = shuffle, 3 = fletcher32
    uint32_t shuffleWidth = 0;
};

struct Hdf5Chunk {
    std::array<uint64_t, 4> start{};
    uint64_t fileOffset = 0;
    uint64_t compressedSize = 0;
    uint32_t filterMask = 0;
};

struct DatasetVar {
    std::string name;
    DataTypeDesc dt{};
    int32_t ndims = 0;
    std::array<uint64_t, 4> dims{1, 1, 1, 1};
    std::map<std::string, std::string> stringAttrs;
    std::map<std::string, std::vector<float>> numericAttrs;

    // Storage descriptor
    enum class Storage {
        None,
        Compact,
        Contiguous,
        Hdf5ChunkedV3,
        Hdf5ChunkedV4Single,
        Hdf5ChunkedV4Implicit,
        Hdf5ChunkedV4FixedArray,
        Hdf5ChunkedV4ExtensibleArray,
        Hdf5ChunkedV4BTree2,
        NetCdf3Contiguous,
        NetCdf3Record
    };
    Storage storage = Storage::None;
    std::vector<uint8_t> compactBytes;
    uint64_t contiguousOffset = 0;
    uint64_t contiguousSize = 0;

    // Chunked metadata
    uint8_t layoutFlags = 0;
    uint8_t chunkIndexingType = 0;
    uint64_t chunkIndexAddr = kInvalidAddr;
    std::array<uint32_t, 4> chunkDims{1, 1, 1, 1};
    uint32_t chunkElemBytes = 0;
    uint64_t singleChunkFilteredSize = 0;
    uint32_t singleChunkFilterMask = 0;
    uint8_t arrayPageBits = 0;
    uint8_t eaMaxBits = 0;
    uint8_t eaIdxElems = 0;
    uint8_t eaMinPtrs = 0;
    uint8_t eaMinElems = 0;
    uint32_t btree2NodeSize = 0;
    std::vector<Hdf5Filter> filters;

    // NetCDF-3 record stepping
    uint64_t netcdfRecordStride = 0;
};

// ============================================================================
// HDF5 Container Parser (v0/v1/v2/v3 Superblocks, v1/v2 Object Headers, Dense)
// ============================================================================

class Hdf5Parser {
public:
    Hdf5Parser(const BinaryFileReader& file, uint64_t baseHeaderOffset)
        : file_(file), sigOffset_(baseHeaderOffset) {}

    bool parse(
        std::map<std::string, std::string>& globalStringAttrs,
        std::map<std::string, DatasetVar>& datasets,
        std::string& outError
    ) {
        if (!parseSuperblock(outError)) return false;

        uint64_t rootAddr = rootOhdrAddr_;
        if (!isValidAddr(rootAddr)) {
            outError = "HDF5 superblock missing root group address";
            return false;
        }

        // Parse Root Group Object Header (global attributes + child links)
        ParsedObject rootObj;
        if (!parseObjectHeader(rootAddr, rootObj, outError)) {
            return false;
        }
        globalStringAttrs = std::move(rootObj.stringAttrs);

        // Collect all datasets from root (and /Data or nested SOFA subgroup if present)
        std::vector<GroupChild> rootEntries;
        if (!collectGroupChildren(rootObj, rootEntries)) {
            char diag[256]{};
            std::snprintf(
                diag,
                sizeof(diag),
                "Unable to enumerate HDF5 root group datasets (sb=v%u, root=0x%llx, direct=%zu, linkFH=0x%llx, linkBT=0x%llx, v1BT=0x%llx, v1Heap=0x%llx)",
                static_cast<unsigned>(sbVersion_),
                static_cast<unsigned long long>(rootAddr),
                rootObj.directLinks.size(),
                static_cast<unsigned long long>(rootObj.linkFractalHeapAddr),
                static_cast<unsigned long long>(rootObj.linkBtree2Addr),
                static_cast<unsigned long long>(rootObj.v1BtreeAddr),
                static_cast<unsigned long long>(rootObj.v1HeapAddr)
            );
            outError = diag;
            return false;
        }

        // Resolve hard links + root soft links recursively with cycle protection
        std::vector<uint64_t> visitedGroups{rootAddr};
        std::vector<std::pair<std::string, uint64_t>> topNamedObjects;
        auto resolveChildrenInto = [&](const std::vector<GroupChild>& children, const std::string& prefix,
                                       auto& selfRef, int grpDepth) -> void {
            if (grpDepth > 4) return;
            for (const auto& entry : children) {
                uint64_t targetAddr = entry.objAddr;
                if (!entry.softLinkTarget.empty()) {
                    // Resolve absolute/relative soft links like "/Data.IR" or "Data/IR"
                    std::string path = entry.softLinkTarget;
                    while (!path.empty() && path.front() == '/') path.erase(path.begin());
                    for (const auto& tn : topNamedObjects) {
                        if (toLowerAscii(tn.first) == toLowerAscii(path)) {
                            targetAddr = tn.second;
                            break;
                        }
                    }
                }
                if (!isValidAddr(targetAddr)) continue;
                const std::string fullName = prefix.empty() ? entry.name : (prefix + "." + entry.name);
                if (prefix.empty()) topNamedObjects.emplace_back(entry.name, targetAddr);

                ParsedObject obj;
                std::string subErr;
                if (!parseObjectHeader(targetAddr, obj, subErr)) {
                    continue;
                }
                if (obj.isGroup) {
                    if (std::find(visitedGroups.begin(), visitedGroups.end(), targetAddr) != visitedGroups.end()) {
                        continue;
                    }
                    visitedGroups.push_back(targetAddr);
                    std::vector<GroupChild> subEntries;
                    if (collectGroupChildren(obj, subEntries)) {
                        const std::string nextPrefix = (toLowerAscii(entry.name) == "data" && prefix.empty())
                            ? "Data"
                            : ((grpDepth == 0 && toLowerAscii(entry.name) != "data") ? "" : fullName);
                        selfRef(subEntries, nextPrefix, selfRef, grpDepth + 1);
                    }
                } else if (obj.hasDataset) {
                    obj.dataset.name = fullName;
                    datasets[fullName] = std::move(obj.dataset);
                }
            }
        };
        resolveChildrenInto(rootEntries, "", resolveChildrenInto, 0);
        return true;
    }

    // Stream selected rows [colOffset, colOffset + colCount) across dimension 0 (or flat if 1D).
    // Supports arbitrary 1D/2D/3D shapes mapped via rowStride = product(dims[1..]).
    bool readDatasetRows(
        const DatasetVar& ds,
        const std::vector<int32_t>& selectedRows, // empty = read all rows
        int32_t innerSliceOffset,                 // offset in last/flat per-row columns
        int32_t innerSliceCount,                  // -1 = all columns per row
        std::vector<float>& outValues,
        std::string& outError
    ) const {
        if (ds.ndims <= 0 || ds.dt.size == 0) {
            outError = "Invalid dataset dimensions/type for " + ds.name;
            return false;
        }
        const uint64_t totalRows = ds.dims[0];
        if (totalRows == 0 || totalRows > 50000000ULL) {
            outError = "Unsupported measurement count in " + ds.name;
            return false;
        }

        uint64_t colsPerRow = 1;
        for (int i = 1; i < ds.ndims; ++i) {
            colsPerRow *= ds.dims[i];
        }
        if (colsPerRow == 0) {
            outError = "Zero columns in " + ds.name;
            return false;
        }

        const uint64_t sliceOff = static_cast<uint64_t>(std::max<int32_t>(0, innerSliceOffset));
        const uint64_t sliceCnt = (innerSliceCount < 0)
            ? (colsPerRow > sliceOff ? colsPerRow - sliceOff : 0)
            : std::min<uint64_t>(static_cast<uint64_t>(innerSliceCount),
                                 colsPerRow > sliceOff ? colsPerRow - sliceOff : 0);
        if (sliceCnt == 0) {
            outError = "Empty slice range in " + ds.name;
            return false;
        }

        const size_t numOutRows = selectedRows.empty()
            ? static_cast<size_t>(totalRows)
            : selectedRows.size();
        const size_t totalOutFloats = numOutRows * static_cast<size_t>(sliceCnt);
        if (totalOutFloats > 32u * 1024u * 1024u) {
            outError = "Requested dataset buffer exceeds memory cap for " + ds.name;
            return false;
        }
        outValues.assign(totalOutFloats, 0.0f);

        // Map original row index -> output slot (-1 if skipped)
        std::vector<int32_t> rowToSlot;
        if (!selectedRows.empty()) {
            rowToSlot.assign(static_cast<size_t>(totalRows), -1);
            for (size_t i = 0; i < selectedRows.size(); ++i) {
                const int32_t r = selectedRows[i];
                if (r >= 0 && static_cast<uint64_t>(r) < totalRows) {
                    rowToSlot[static_cast<size_t>(r)] = static_cast<int32_t>(i);
                }
            }
        }

        const uint32_t elemBytes = ds.dt.size;
        if (ds.storage == DatasetVar::Storage::Compact) {
            const uint64_t rowBytes = colsPerRow * elemBytes;
            for (uint64_t r = 0; r < totalRows; ++r) {
                const int32_t slot = rowToSlot.empty() ? static_cast<int32_t>(r) : rowToSlot[static_cast<size_t>(r)];
                if (slot < 0) continue;
                for (uint64_t c = 0; c < sliceCnt; ++c) {
                    const uint64_t byteIdx = r * rowBytes + (sliceOff + c) * elemBytes;
                    if (byteIdx + elemBytes <= ds.compactBytes.size()) {
                        outValues[static_cast<size_t>(slot) * sliceCnt + c] =
                            unpackNumeric(ds.compactBytes.data() + byteIdx, ds.dt);
                    }
                }
            }
            return true;
        }

        if (ds.storage == DatasetVar::Storage::Contiguous) {
            if (!isValidAddr(ds.contiguousOffset)) {
                return true; // Unallocated HDF5 dataset -> fill value (0)
            }
            const uint64_t baseOff = toFileOffset(ds.contiguousOffset);
            const uint64_t rowBytes = colsPerRow * elemBytes;
            const uint64_t readBytesPerRow = sliceCnt * elemBytes;
            if (readBytesPerRow > kMaxChunkBytes) {
                outError = "Row byte width too large in " + ds.name;
                return false;
            }
            std::vector<uint8_t> rowBuf(static_cast<size_t>(readBytesPerRow));
            for (uint64_t r = 0; r < totalRows; ++r) {
                const int32_t slot = rowToSlot.empty() ? static_cast<int32_t>(r) : rowToSlot[static_cast<size_t>(r)];
                if (slot < 0) continue;
                const uint64_t rowOff = baseOff + r * rowBytes + sliceOff * elemBytes;
                if (!file_.readAt(rowOff, rowBuf.data(), rowBuf.size())) {
                    outError = "Unexpected EOF reading contiguous dataset " + ds.name;
                    return false;
                }
                for (uint64_t c = 0; c < sliceCnt; ++c) {
                    outValues[static_cast<size_t>(slot) * sliceCnt + c] =
                        unpackNumeric(rowBuf.data() + c * elemBytes, ds.dt);
                }
            }
            return true;
        }

        // Chunked layouts: collect chunk descriptors, then stream one chunk at a time
        std::vector<Hdf5Chunk> chunks;
        if (!collectDatasetChunks(ds, chunks, outError)) {
            return false;
        }
        if (chunks.empty()) {
            return true; // Sparse/empty dataset -> zeros
        }

        const int nd = ds.ndims;
        uint64_t chunkElements = 1;
        for (int i = 0; i < nd; ++i) {
            if (ds.chunkDims[i] == 0) {
                outError = "Invalid zero chunk dimension in " + ds.name;
                return false;
            }
            chunkElements *= ds.chunkDims[i];
        }
        const uint64_t rawChunkBytes = chunkElements * elemBytes;
        if (rawChunkBytes == 0 || rawChunkBytes > kMaxChunkBytes) {
            outError = "HDF5 chunk size exceeds safe buffer limit in " + ds.name;
            return false;
        }

        // Precompute element strides inside one uncompressed chunk
        std::array<uint64_t, 4> chunkElemStrides{};
        chunkElemStrides[nd - 1] = 1;
        for (int i = nd - 2; i >= 0; --i) {
            chunkElemStrides[i] = chunkElemStrides[i + 1] * ds.chunkDims[i + 1];
        }
        // Precompute logical element strides in dataset after dim0
        std::array<uint64_t, 4> dsColStrides{};
        dsColStrides[nd - 1] = 1;
        for (int i = nd - 2; i >= 1; --i) {
            dsColStrides[i] = dsColStrides[i + 1] * ds.dims[i + 1];
        }

        std::vector<uint8_t> compBuf;
        std::vector<uint8_t> rawBuf;
        std::vector<uint8_t> scratchBuf;

        for (const auto& ch : chunks) {
            if (!isValidAddr(ch.fileOffset) || ch.compressedSize == 0 || ch.compressedSize > kMaxChunkBytes) {
                continue;
            }
            // Fast bounding-box skip: check if ANY selected row overlaps [ch.start[0], ch.start[0] + chunkDims[0])
            const uint64_t r0 = ch.start[0];
            const uint64_t r1 = std::min<uint64_t>(totalRows, r0 + ds.chunkDims[0]);
            if (r0 >= r1) continue;

            if (!rowToSlot.empty()) {
                bool anyRowNeeded = false;
                for (uint64_t r = r0; r < r1; ++r) {
                    if (rowToSlot[static_cast<size_t>(r)] >= 0) {
                        anyRowNeeded = true;
                        break;
                    }
                }
                if (!anyRowNeeded) continue;
            }

            // Fast column bounding-box skip if inner slice is subset (e.g. only reading one receiver / onset window)
            if (nd == 2) {
                const uint64_t c0 = ch.start[1];
                const uint64_t c1 = std::min<uint64_t>(ds.dims[1], c0 + ds.chunkDims[1]);
                if (c1 <= sliceOff || c0 >= sliceOff + sliceCnt) continue;
            } else if (nd == 3) {
                const uint64_t d1_0 = ch.start[1];
                const uint64_t d1_1 = std::min<uint64_t>(ds.dims[1], d1_0 + ds.chunkDims[1]);
                const uint64_t d2_0 = ch.start[2];
                const uint64_t d2_1 = std::min<uint64_t>(ds.dims[2], d2_0 + ds.chunkDims[2]);
                if (d1_1 > d1_0 && (d1_1 - d1_0) <= 64ULL) {
                    bool anyColNeeded = false;
                    for (uint64_t d1 = d1_0; d1 < d1_1; ++d1) {
                        const uint64_t seg0 = d1 * dsColStrides[1] + d2_0;
                        const uint64_t seg1 = d1 * dsColStrides[1] + d2_1;
                        if (seg1 > sliceOff && seg0 < sliceOff + sliceCnt) {
                            anyColNeeded = true;
                            break;
                        }
                    }
                    if (!anyColNeeded) continue;
                }
            }

            compBuf.resize(static_cast<size_t>(ch.compressedSize));
            if (!file_.readAt(toFileOffset(ch.fileOffset), compBuf.data(), compBuf.size())) {
                outError = "Failed reading HDF5 chunk in " + ds.name;
                return false;
            }

            if (!decodeChunkFilters(compBuf, rawBuf, scratchBuf, ds.filters, ch.filterMask, rawChunkBytes, elemBytes, outError)) {
                return false;
            }
            if (rawBuf.size() < rawChunkBytes) {
                outError = "Decompressed HDF5 chunk size mismatch in " + ds.name;
                return false;
            }

            // Copy overlapping selected elements directly into output buffer
            if (nd == 1) {
                for (uint64_t r = r0; r < r1; ++r) {
                    const int32_t slot = rowToSlot.empty() ? static_cast<int32_t>(r) : rowToSlot[static_cast<size_t>(r)];
                    if (slot < 0) continue;
                    const uint64_t elemIdx = r - r0;
                    outValues[static_cast<size_t>(slot)] =
                        unpackNumeric(rawBuf.data() + elemIdx * elemBytes, ds.dt);
                }
            } else if (nd == 2) {
                const uint64_t c0 = std::max<uint64_t>(ch.start[1], sliceOff);
                const uint64_t c1 = std::min<uint64_t>(
                    std::min<uint64_t>(ds.dims[1], ch.start[1] + ds.chunkDims[1]),
                    sliceOff + sliceCnt
                );
                for (uint64_t r = r0; r < r1; ++r) {
                    const int32_t slot = rowToSlot.empty() ? static_cast<int32_t>(r) : rowToSlot[static_cast<size_t>(r)];
                    if (slot < 0) continue;
                    const uint64_t lr = r - r0;
                    const uint64_t rowElemBase = lr * chunkElemStrides[0];
                    for (uint64_t c = c0; c < c1; ++c) {
                        const uint64_t elemIdx = rowElemBase + (c - ch.start[1]);
                        outValues[static_cast<size_t>(slot) * sliceCnt + (c - sliceOff)] =
                            unpackNumeric(rawBuf.data() + elemIdx * elemBytes, ds.dt);
                    }
                }
            } else if (nd == 3) {
                const uint64_t d1_0 = ch.start[1];
                const uint64_t d1_1 = std::min<uint64_t>(ds.dims[1], d1_0 + ds.chunkDims[1]);
                const uint64_t d2_0 = ch.start[2];
                const uint64_t d2_1 = std::min<uint64_t>(ds.dims[2], d2_0 + ds.chunkDims[2]);
                for (uint64_t r = r0; r < r1; ++r) {
                    const int32_t slot = rowToSlot.empty() ? static_cast<int32_t>(r) : rowToSlot[static_cast<size_t>(r)];
                    if (slot < 0) continue;
                    const uint64_t lr = r - r0;
                    for (uint64_t d1 = d1_0; d1 < d1_1; ++d1) {
                        const uint64_t colBase1 = d1 * dsColStrides[1];
                        const uint64_t ld1 = d1 - d1_0;
                        for (uint64_t d2 = d2_0; d2 < d2_1; ++d2) {
                            const uint64_t col = colBase1 + d2;
                            if (col < sliceOff || col >= sliceOff + sliceCnt) continue;
                            const uint64_t ld2 = d2 - d2_0;
                            const uint64_t elemIdx = lr * chunkElemStrides[0] + ld1 * chunkElemStrides[1] + ld2;
                            outValues[static_cast<size_t>(slot) * sliceCnt + (col - sliceOff)] =
                                unpackNumeric(rawBuf.data() + elemIdx * elemBytes, ds.dt);
                        }
                    }
                }
            } else if (nd == 4) {
                const uint64_t d1_0 = ch.start[1], d1_1 = std::min<uint64_t>(ds.dims[1], d1_0 + ds.chunkDims[1]);
                const uint64_t d2_0 = ch.start[2], d2_1 = std::min<uint64_t>(ds.dims[2], d2_0 + ds.chunkDims[2]);
                const uint64_t d3_0 = ch.start[3], d3_1 = std::min<uint64_t>(ds.dims[3], d3_0 + ds.chunkDims[3]);
                for (uint64_t r = r0; r < r1; ++r) {
                    const int32_t slot = rowToSlot.empty() ? static_cast<int32_t>(r) : rowToSlot[static_cast<size_t>(r)];
                    if (slot < 0) continue;
                    const uint64_t lr = r - r0;
                    for (uint64_t d1 = d1_0; d1 < d1_1; ++d1) {
                        for (uint64_t d2 = d2_0; d2 < d2_1; ++d2) {
                            for (uint64_t d3 = d3_0; d3 < d3_1; ++d3) {
                                const uint64_t col = d1 * dsColStrides[1] + d2 * dsColStrides[2] + d3;
                                if (col < sliceOff || col >= sliceOff + sliceCnt) continue;
                                const uint64_t elemIdx = lr * chunkElemStrides[0] +
                                    (d1 - d1_0) * chunkElemStrides[1] +
                                    (d2 - d2_0) * chunkElemStrides[2] + (d3 - d3_0);
                                outValues[static_cast<size_t>(slot) * sliceCnt + (col - sliceOff)] =
                                    unpackNumeric(rawBuf.data() + elemIdx * elemBytes, ds.dt);
                            }
                        }
                    }
                }
            }
        }
        return true;
    }

private:
    struct GroupChild {
        std::string name;
        uint64_t objAddr = kInvalidAddr;
        std::string softLinkTarget;
    };

    struct ParsedObject {
        bool isGroup = false;
        bool hasDataset = false;
        DatasetVar dataset{};
        std::map<std::string, std::string> stringAttrs;
        std::map<std::string, std::vector<float>> numericAttrs;

        // Group links (v1 symbol table & v2 link info)
        uint64_t v1BtreeAddr = kInvalidAddr;
        uint64_t v1HeapAddr = kInvalidAddr;
        uint64_t linkFractalHeapAddr = kInvalidAddr;
        uint64_t linkBtree2Addr = kInvalidAddr;
        uint64_t attrFractalHeapAddr = kInvalidAddr;
        uint64_t attrBtree2Addr = kInvalidAddr;
        std::vector<GroupChild> directLinks;

        bool hasDataspace = false;
        bool hasDatatype = false;
        bool hasLayout = false;
    };

    struct FractalHeap {
        uint16_t idLen = 0;
        uint16_t ioFiltersLen = 0;
        uint8_t flags = 0;
        uint32_t maxManagedSize = 0;
        uint64_t btreeHugeAddr = kInvalidAddr;
        uint64_t tableWidth = 0;
        uint64_t startBlockSize = 0;
        uint64_t maxDirectBlockSize = 0;
        uint16_t maxHeapBits = 0;
        uint16_t curRowsInRootIndirect = 0;
        uint64_t rootBlockAddr = kInvalidAddr;
        uint64_t filteredRootSize = 0;
        uint32_t filteredRootMask = 0;
        std::vector<Hdf5Filter> filters;

        struct DirectBlock {
            uint64_t offsetInHeap = 0;
            uint64_t blockSize = 0;
            uint64_t fileAddr = kInvalidAddr;
            uint64_t filteredSize = 0;
            uint32_t filterMask = 0;
            uint32_t dataStartDelta = 0;
            mutable std::vector<uint8_t> cachedDecompressed;
        };
        std::vector<DirectBlock> blocks;
    };

    const BinaryFileReader& file_;
    uint64_t sigOffset_ = 0;
    uint8_t sbVersion_ = 0;
    int sizeOfOffsets_ = 8;
    int sizeOfLengths_ = 8;
    uint64_t baseAddress_ = 0;
    uint64_t rootOhdrAddr_ = kInvalidAddr;
    uint64_t rootBtreeAddr_ = kInvalidAddr;
    uint64_t rootHeapAddr_ = kInvalidAddr;

    bool isValidAddr(uint64_t addr) const {
        if (addr == kInvalidAddr) return false;
        if (sizeOfOffsets_ < 8) {
            const uint64_t undef = (1ULL << (sizeOfOffsets_ * 8)) - 1ULL;
            if (addr == undef) return false;
        }
        return (baseAddress_ + addr) < file_.size();
    }

    uint64_t toFileOffset(uint64_t hdfAddr) const {
        return baseAddress_ + hdfAddr;
    }

    bool parseSuperblock(std::string& outError) {
        uint64_t pos = sigOffset_ + 8;
        if (!file_.readU8(pos, sbVersion_)) {
            outError = "Truncated HDF5 superblock";
            return false;
        }
        if (sbVersion_ == 0 || sbVersion_ == 1) {
            pos += 4; // freeSpaceVer, rootSymVer, reserved, sharedHdrVer
            uint8_t offSz = 0, lenSz = 0;
            if (!file_.readU8(pos, offSz) || !file_.readU8(pos, lenSz)) return false;
            sizeOfOffsets_ = offSz;
            sizeOfLengths_ = lenSz;
            if ((sizeOfOffsets_ != 2 && sizeOfOffsets_ != 4 && sizeOfOffsets_ != 8) ||
                (sizeOfLengths_ != 2 && sizeOfLengths_ != 4 && sizeOfLengths_ != 8)) {
                outError = "Invalid HDF5 offset/length widths";
                return false;
            }
            pos += 1; // reserved
            pos += 2 + 2 + 4; // leaf_k, internal_k, consistency_flags
            if (sbVersion_ == 1) {
                pos += 4; // indexed_storage_internal_node_k + reserved
            }
            uint64_t freeAddr = 0, eofAddr = 0, drvAddr = 0;
            if (!file_.readLE(pos, sizeOfOffsets_, baseAddress_) ||
                !file_.readLE(pos, sizeOfOffsets_, freeAddr) ||
                !file_.readLE(pos, sizeOfOffsets_, eofAddr) ||
                !file_.readLE(pos, sizeOfOffsets_, drvAddr)) {
                outError = "Truncated HDF5 superblock addresses";
                return false;
            }
            (void)freeAddr; (void)eofAddr; (void)drvAddr;
            if (baseAddress_ == kInvalidAddr ||
                (sizeOfOffsets_ < 8 && baseAddress_ == ((1ULL << (sizeOfOffsets_ * 8)) - 1ULL))) {
                baseAddress_ = sigOffset_;
            }
            // Root Group Symbol Table Entry
            uint64_t linkNameOff = 0, ohdrAddr = 0, cacheType = 0, reserved = 0;
            if (!file_.readLE(pos, sizeOfOffsets_, linkNameOff) ||
                !file_.readLE(pos, sizeOfOffsets_, ohdrAddr) ||
                !file_.readLE(pos, 4, cacheType) ||
                !file_.readLE(pos, 4, reserved)) {
                return false;
            }
            (void)linkNameOff; (void)reserved;
            rootOhdrAddr_ = ohdrAddr;
            if (cacheType == 1) {
                file_.readLE(pos, sizeOfOffsets_, rootBtreeAddr_);
                file_.readLE(pos, sizeOfOffsets_, rootHeapAddr_);
            }
            return true;
        }
        if (sbVersion_ == 2 || sbVersion_ == 3) {
            uint8_t offSz = 0, lenSz = 0, flags = 0;
            if (!file_.readU8(pos, offSz) || !file_.readU8(pos, lenSz) || !file_.readU8(pos, flags)) {
                return false;
            }
            (void)flags;
            sizeOfOffsets_ = offSz;
            sizeOfLengths_ = lenSz;
            if ((sizeOfOffsets_ != 2 && sizeOfOffsets_ != 4 && sizeOfOffsets_ != 8) ||
                (sizeOfLengths_ != 2 && sizeOfLengths_ != 4 && sizeOfLengths_ != 8)) {
                outError = "Invalid HDF5 offset/length widths";
                return false;
            }
            uint64_t extAddr = 0, eofAddr = 0;
            if (!file_.readLE(pos, sizeOfOffsets_, baseAddress_) ||
                !file_.readLE(pos, sizeOfOffsets_, extAddr) ||
                !file_.readLE(pos, sizeOfOffsets_, eofAddr) ||
                !file_.readLE(pos, sizeOfOffsets_, rootOhdrAddr_)) {
                outError = "Truncated HDF5 v2/v3 superblock";
                return false;
            }
            (void)extAddr; (void)eofAddr;
            if (baseAddress_ == kInvalidAddr ||
                (sizeOfOffsets_ < 8 && baseAddress_ == ((1ULL << (sizeOfOffsets_ * 8)) - 1ULL))) {
                baseAddress_ = sigOffset_;
            }
            return true;
        }
        outError = "Unsupported HDF5 superblock version";
        return false;
    }

    bool parseObjectHeader(uint64_t hdfAddr, ParsedObject& out, std::string& outError) const {
        if (!isValidAddr(hdfAddr)) return false;
        uint64_t pos = toFileOffset(hdfAddr);
        uint8_t sig[4]{};
        if (!file_.readAt(pos, sig, 4)) return false;

        if (std::memcmp(sig, "OHDR", 4) == 0) {
            // Version 2 Object Header
            pos += 4;
            uint8_t ver = 0, flags = 0;
            if (!file_.readU8(pos, ver) || !file_.readU8(pos, flags)) return false;
            if (ver != 2) return false;
            if (flags & (1u << 5)) pos += 16; // access/mod/change/birth timestamps
            if (flags & (1u << 4)) pos += 4;  // non-default attr phase change max/min
            const int chunkSzBytes = 1 << (flags & 3);
            uint64_t chunk0Size = 0;
            if (!file_.readLE(pos, chunkSzBytes, chunk0Size)) return false;
            if (!parseOhdrV2Messages(pos, pos + chunk0Size, flags, false, out, 0, outError)) {
                return false;
            }
        } else if (sig[0] == 1) {
            // Version 1 Object Header (no signature; starts with version=1)
            pos += 1;
            uint8_t reserved = 0;
            uint64_t totalMsgs = 0, refCount = 0, headerSize = 0;
            if (!file_.readU8(pos, reserved) ||
                !file_.readLE(pos, 2, totalMsgs) ||
                !file_.readLE(pos, 4, refCount) ||
                !file_.readLE(pos, 4, headerSize)) {
                return false;
            }
            (void)reserved; (void)totalMsgs; (void)refCount;
            pos += 4; // 4-byte alignment padding to byte 16
            if (!parseOhdrV1Messages(pos, pos + headerSize, out, 0, outError)) {
                return false;
            }
        } else {
            outError = "Unrecognized HDF5 object header";
            return false;
        }

        // Load dense attributes if Attribute Info (21) is present
        if (isValidAddr(out.attrFractalHeapAddr) && isValidAddr(out.attrBtree2Addr)) {
            parseDenseAttributes(out.attrFractalHeapAddr, out.attrBtree2Addr, out);
        }

        // Determine group vs dataset
        if (isValidAddr(out.v1BtreeAddr) || isValidAddr(out.linkFractalHeapAddr) ||
            isValidAddr(out.linkBtree2Addr) || !out.directLinks.empty()) {
            out.isGroup = true;
        }
        if (out.hasDataspace && out.hasDatatype && out.hasLayout && !out.isGroup) {
            out.hasDataset = true;
            out.dataset.stringAttrs = out.stringAttrs;
            out.dataset.numericAttrs = out.numericAttrs;
        }
        return true;
    }

    bool parseOhdrV2Messages(
        uint64_t pos,
        uint64_t endPos,
        uint8_t ohdrFlags,
        bool includesTrailingChecksum,
        ParsedObject& out,
        int depth,
        std::string& outError
    ) const {
        if (depth > 32) return true;
        // OCHK continuation length includes its trailing 4-byte checksum; OHDR chunk0 size excludes checksum.
        const uint64_t msgLimit = (includesTrailingChecksum && endPos > 4) ? (endPos - 4) : endPos;
        const uint64_t minHdrBytes = (ohdrFlags & (1u << 2)) ? 6ULL : 4ULL;
        while (pos + minHdrBytes <= msgLimit) {
            uint8_t msgType = 0, msgFlags = 0;
            uint64_t msgSize = 0;
            if (!file_.readU8(pos, msgType) ||
                !file_.readLE(pos, 2, msgSize) ||
                !file_.readU8(pos, msgFlags)) {
                return false;
            }
            if (ohdrFlags & (1u << 2)) {
                pos += 2; // creation order
            }
            const uint64_t nextMsgPos = pos + msgSize;
            if (nextMsgPos > msgLimit) break;

            if (!handleHeaderMessage(msgType, msgFlags, pos, msgSize, true, ohdrFlags, out, depth, outError)) {
                return false;
            }
            pos = nextMsgPos;
        }
        return true;
    }

    bool parseOhdrV1Messages(
        uint64_t pos,
        uint64_t endPos,
        ParsedObject& out,
        int depth,
        std::string& outError
    ) const {
        if (depth > 32) return true;
        while (pos + 8 <= endPos) {
            uint64_t msgType = 0, msgSize = 0, res = 0;
            uint8_t msgFlags = 0;
            if (!file_.readLE(pos, 2, msgType) ||
                !file_.readLE(pos, 2, msgSize) ||
                !file_.readU8(pos, msgFlags) ||
                !file_.readLE(pos, 3, res)) {
                return false;
            }
            (void)res;
            const uint64_t paddedSize = (msgSize + 7ULL) & ~7ULL;
            const uint64_t nextMsgPos = pos + paddedSize;
            if (pos + msgSize > endPos) break;

            if (!handleHeaderMessage(static_cast<uint8_t>(msgType), msgFlags, pos, msgSize, false, 0, out, depth, outError)) {
                return false;
            }
            pos = nextMsgPos;
        }
        return true;
    }

    bool handleHeaderMessage(
        uint8_t msgType,
        uint8_t msgFlags,
        uint64_t pos,
        uint64_t msgSize,
        bool isV2,
        uint8_t ohdrFlags,
        ParsedObject& out,
        int depth,
        std::string& outError
    ) const {
        // Resolve shared/committed header messages (bit 1 of msgFlags) when stored in another Object Header
        if (msgFlags & 0x02) {
            if (depth > 16 || msgSize < 2) return true;
            uint8_t shVer = 0, shType = 0;
            uint64_t p = pos;
            if (!file_.readU8(p, shVer) || !file_.readU8(p, shType)) return true;
            uint64_t sharedObjAddr = kInvalidAddr;
            if (shVer == 1 && shType == 0 && msgSize >= static_cast<uint64_t>(8 + sizeOfOffsets_)) {
                p += 6;
                file_.readLE(p, sizeOfOffsets_, sharedObjAddr);
            } else if ((shVer == 2 || shVer == 3) && shType == 2 && msgSize >= static_cast<uint64_t>(2 + sizeOfOffsets_)) {
                file_.readLE(p, sizeOfOffsets_, sharedObjAddr);
            }
            if (isValidAddr(sharedObjAddr)) {
                ParsedObject sharedObj;
                std::string shErr;
                if (parseObjectHeader(sharedObjAddr, sharedObj, shErr)) {
                    if (msgType == 1 && sharedObj.hasDataspace) {
                        out.dataset.ndims = sharedObj.dataset.ndims;
                        out.dataset.dims = sharedObj.dataset.dims;
                        out.hasDataspace = true;
                    } else if (msgType == 3 && sharedObj.hasDatatype) {
                        out.dataset.dt = sharedObj.dataset.dt;
                        out.hasDatatype = true;
                    } else if (msgType == 11 && !sharedObj.dataset.filters.empty()) {
                        out.dataset.filters = sharedObj.dataset.filters;
                    }
                }
            }
            return true;
        }

        switch (msgType) {
        case 0: // NIL
            return true;
        case 1: // Dataspace
            if (parseMsgDataspace(pos, out.dataset)) out.hasDataspace = true;
            return true;
        case 2: // Link Info
            parseMsgLinkInfo(pos, out);
            return true;
        case 3: // Datatype
            if (parseMsgDatatype(pos, out.dataset.dt)) out.hasDatatype = true;
            return true;
        case 6: // Link Message
            parseMsgLink(pos, pos + msgSize, out);
            return true;
        case 8: // Data Layout
            if (parseMsgDataLayout(pos, msgSize, out.dataset)) out.hasLayout = true;
            return true;
        case 11: // Filter Pipeline
            parseMsgFilterPipeline(pos, out.dataset.filters);
            return true;
        case 12: // Attribute
            parseMsgAttribute(pos, pos + msgSize, out);
            return true;
        case 16: { // Object Header Continuation
            uint64_t contAddr = 0, contLen = 0;
            if (!file_.readLE(pos, sizeOfOffsets_, contAddr) ||
                !file_.readLE(pos, sizeOfLengths_, contLen)) {
                return false;
            }
            if (!isValidAddr(contAddr) || contLen == 0) return true;
            const uint64_t cOff = toFileOffset(contAddr);
            if (isV2) {
                uint8_t sig[4]{};
                if (!file_.readAt(cOff, sig, 4) || std::memcmp(sig, "OCHK", 4) != 0) return false;
                return parseOhdrV2Messages(cOff + 4, cOff + contLen, ohdrFlags, true, out, depth + 1, outError);
            } else {
                return parseOhdrV1Messages(cOff, cOff + contLen, out, depth + 1, outError);
            }
        }
        case 17: // Symbol Table Message (v1 group)
            file_.readLE(pos, sizeOfOffsets_, out.v1BtreeAddr);
            file_.readLE(pos, sizeOfOffsets_, out.v1HeapAddr);
            out.isGroup = true;
            return true;
        case 21: // Attribute Info
            parseMsgAttributeInfo(pos, out);
            return true;
        default:
            return true; // Ignore unneeded optional messages (mtime, fill value, bogus, etc.)
        }
    }

    bool parseMsgDataspace(uint64_t pos, DatasetVar& ds) const {
        uint8_t ver = 0, ndims = 0, flags = 0;
        if (!file_.readU8(pos, ver) || !file_.readU8(pos, ndims) || !file_.readU8(pos, flags)) return false;
        if (ver == 1) {
            pos += 5; // type + reserved[4]
        } else if (ver == 2) {
            pos += 1; // type
        } else {
            return false;
        }
        ds.ndims = std::min<int32_t>(4, ndims);
        ds.dims = {1, 1, 1, 1};
        for (int i = 0; i < ndims; ++i) {
            uint64_t d = 0;
            if (!file_.readLE(pos, sizeOfLengths_, d)) return false;
            if (i < 4) ds.dims[i] = d;
        }
        if (ds.ndims == 0) {
            ds.ndims = 1;
            ds.dims[0] = 1;
        }
        return true;
    }

    bool parseMsgDatatype(uint64_t pos, DataTypeDesc& dt) const {
        uint8_t cv = 0;
        uint64_t bf = 0, sz = 0;
        if (!file_.readU8(pos, cv) || !file_.readLE(pos, 3, bf) || !file_.readLE(pos, 4, sz)) return false;
        dt.classId = cv & 0x0F;
        dt.bitField = static_cast<uint32_t>(bf);
        dt.size = static_cast<uint32_t>(sz);
        dt.bigEndian = (dt.bitField & 0x01u) != 0;

        if (dt.classId == 0) { // Fixed point integer
            dt.isSigned = (dt.bitField & 0x08u) != 0;
            if (dt.size == 1) dt.kind = dt.isSigned ? NumericKind::Int8 : NumericKind::UInt8;
            else if (dt.size == 2) dt.kind = dt.isSigned ? NumericKind::Int16 : NumericKind::UInt16;
            else if (dt.size == 4) dt.kind = dt.isSigned ? NumericKind::Int32 : NumericKind::UInt32;
            else if (dt.size == 8) dt.kind = dt.isSigned ? NumericKind::Int64 : NumericKind::UInt64;
        } else if (dt.classId == 1) { // Floating point
            dt.isSigned = true;
            if (dt.size == 4) dt.kind = NumericKind::Float32;
            else if (dt.size == 8) dt.kind = NumericKind::Float64;
        } else if (dt.classId == 3) { // Fixed-length string
            dt.isString = true;
        } else if (dt.classId == 9) { // Variable-length (string or sequence)
            dt.isVarLen = true;
            dt.isVarLenString = (dt.bitField & 0x0Fu) == 1;
            if (dt.isVarLenString) dt.isString = true;
        }
        return true;
    }

    void parseMsgLinkInfo(uint64_t pos, ParsedObject& out) const {
        uint8_t ver = 0, flags = 0;
        if (!file_.readU8(pos, ver) || !file_.readU8(pos, flags)) return;
        if (ver != 0) return;
        if (flags & 1) pos += 8; // max creation index
        file_.readLE(pos, sizeOfOffsets_, out.linkFractalHeapAddr);
        file_.readLE(pos, sizeOfOffsets_, out.linkBtree2Addr);
    }

    void parseMsgAttributeInfo(uint64_t pos, ParsedObject& out) const {
        uint8_t ver = 0, flags = 0;
        if (!file_.readU8(pos, ver) || !file_.readU8(pos, flags)) return;
        if (ver != 0) return;
        if (flags & 1) pos += 2; // max creation index
        file_.readLE(pos, sizeOfOffsets_, out.attrFractalHeapAddr);
        file_.readLE(pos, sizeOfOffsets_, out.attrBtree2Addr);
    }

    void parseMsgLink(uint64_t pos, uint64_t endPos, ParsedObject& out) const {
        uint8_t ver = 0, flags = 0;
        if (!file_.readU8(pos, ver) || !file_.readU8(pos, flags)) return;
        if (ver != 1) return;
        uint8_t linkType = 0;
        if (flags & 0x08) {
            if (!file_.readU8(pos, linkType)) return;
        }
        if (flags & 0x04) pos += 8; // creation order
        if (flags & 0x10) pos += 1; // encoding
        const int nameLenBytes = 1 << (flags & 0x03);
        uint64_t nameLen = 0;
        if (!file_.readLE(pos, nameLenBytes, nameLen) || nameLen == 0 || nameLen > 4096 || pos + nameLen > endPos) return;
        std::vector<char> nbuf(static_cast<size_t>(nameLen));
        if (!file_.readAt(pos, nbuf.data(), nbuf.size())) return;
        pos += nameLen;
        if (linkType == 0 && pos + static_cast<uint64_t>(sizeOfOffsets_) <= endPos) {
            uint64_t objAddr = 0;
            if (file_.readLE(pos, sizeOfOffsets_, objAddr)) {
                GroupChild child{};
                child.name = std::string(nbuf.data(), nbuf.size());
                child.objAddr = objAddr;
                out.directLinks.push_back(std::move(child));
            }
        } else if (linkType == 1 && pos + 2 <= endPos) {
            uint64_t slLen = 0;
            if (file_.readLE(pos, 2, slLen) && slLen > 0 && slLen <= 4096 && pos + slLen <= endPos) {
                std::vector<char> slBuf(static_cast<size_t>(slLen));
                if (file_.readAt(pos, slBuf.data(), slBuf.size())) {
                    GroupChild child{};
                    child.name = std::string(nbuf.data(), nbuf.size());
                    child.softLinkTarget = trimString(slBuf.data(), slBuf.size());
                    out.directLinks.push_back(std::move(child));
                }
            }
        }
    }

    bool parseMsgDataLayout(uint64_t pos, uint64_t msgSize, DatasetVar& ds) const {
        const uint64_t msgEnd = pos + msgSize;
        uint8_t ver = 0;
        if (!file_.readU8(pos, ver)) return false;

        if (ver == 1 || ver == 2) {
            uint8_t ndims = 0, layoutClass = 0;
            if (!file_.readU8(pos, ndims) || !file_.readU8(pos, layoutClass)) return false;
            pos += 5; // reserved
            if (layoutClass == 1) {
                uint64_t addr = 0;
                if (!file_.readLE(pos, sizeOfOffsets_, addr)) return false;
                ds.storage = DatasetVar::Storage::Contiguous;
                ds.contiguousOffset = addr;
                uint64_t total = ds.dt.size;
                for (int i = 0; i < ndims; ++i) {
                    uint64_t d = 0;
                    if (!file_.readLE(pos, 4, d)) break;
                    total *= d;
                }
                ds.contiguousSize = total;
                return true;
            }
            if (layoutClass == 2 && ndims >= 1 && ndims <= 5) {
                uint64_t addr = 0;
                if (!file_.readLE(pos, sizeOfOffsets_, addr)) return false;
                ds.storage = DatasetVar::Storage::Hdf5ChunkedV3;
                ds.chunkIndexAddr = addr;
                for (int i = 0; i < ndims; ++i) {
                    uint64_t cd = 0;
                    if (!file_.readLE(pos, 4, cd)) return false;
                    if (i < ds.ndims) ds.chunkDims[i] = static_cast<uint32_t>(cd);
                    else if (i == ds.ndims) ds.chunkElemBytes = static_cast<uint32_t>(cd);
                }
                return true;
            }
            return false;
        }

        if (ver == 3) {
            uint8_t layoutClass = 0;
            if (!file_.readU8(pos, layoutClass)) return false;
            if (layoutClass == 0) {
                uint64_t sz = 0;
                if (!file_.readLE(pos, 2, sz)) return false;
                if (sz > kMaxMetaReadBytes || pos + sz > msgEnd) return false;
                ds.storage = DatasetVar::Storage::Compact;
                ds.compactBytes.resize(static_cast<size_t>(sz));
                return file_.readAt(pos, ds.compactBytes.data(), ds.compactBytes.size());
            }
            if (layoutClass == 1) {
                if (!file_.readLE(pos, sizeOfOffsets_, ds.contiguousOffset) ||
                    !file_.readLE(pos, sizeOfLengths_, ds.contiguousSize)) return false;
                ds.storage = DatasetVar::Storage::Contiguous;
                return true;
            }
            if (layoutClass == 2) {
                uint8_t chunkNdims = 0;
                if (!file_.readU8(pos, chunkNdims)) return false;
                if (chunkNdims < 1 || chunkNdims > 5) return false;
                if (!file_.readLE(pos, sizeOfOffsets_, ds.chunkIndexAddr)) return false;
                ds.storage = DatasetVar::Storage::Hdf5ChunkedV3;
                for (int i = 0; i < chunkNdims; ++i) {
                    uint64_t cd = 0;
                    if (!file_.readLE(pos, 4, cd)) return false;
                    if (i < ds.ndims) ds.chunkDims[i] = static_cast<uint32_t>(cd);
                    else if (i == ds.ndims) ds.chunkElemBytes = static_cast<uint32_t>(cd);
                }
                return true;
            }
            return false;
        }

        if (ver == 4) {
            uint8_t layoutClass = 0;
            if (!file_.readU8(pos, layoutClass)) return false;
            if (layoutClass == 0) {
                uint64_t sz = 0;
                if (!file_.readLE(pos, 2, sz)) return false;
                if (sz > kMaxMetaReadBytes || pos + sz > msgEnd) return false;
                ds.storage = DatasetVar::Storage::Compact;
                ds.compactBytes.resize(static_cast<size_t>(sz));
                return file_.readAt(pos, ds.compactBytes.data(), ds.compactBytes.size());
            }
            if (layoutClass == 1) {
                if (!file_.readLE(pos, sizeOfOffsets_, ds.contiguousOffset) ||
                    !file_.readLE(pos, sizeOfLengths_, ds.contiguousSize)) return false;
                ds.storage = DatasetVar::Storage::Contiguous;
                return true;
            }
            if (layoutClass == 2) {
                uint8_t flags = 0, chunkNdims = 0, dimEncLen = 0;
                if (!file_.readU8(pos, flags) ||
                    !file_.readU8(pos, chunkNdims) ||
                    !file_.readU8(pos, dimEncLen)) return false;
                if (chunkNdims < 1 || chunkNdims > 4 || dimEncLen < 1 || dimEncLen > 8) return false;
                ds.layoutFlags = flags;
                for (int i = 0; i < chunkNdims; ++i) {
                    uint64_t cd = 0;
                    if (!file_.readLE(pos, dimEncLen, cd)) return false;
                    ds.chunkDims[i] = static_cast<uint32_t>(cd);
                }
                if (!file_.readU8(pos, ds.chunkIndexingType)) return false;
                switch (ds.chunkIndexingType) {
                case 1: { // Single chunk
                    ds.storage = DatasetVar::Storage::Hdf5ChunkedV4Single;
                    if (flags & 0x02) { // Filtered single chunk
                        uint64_t fsz = 0, fmask = 0;
                        if (!file_.readLE(pos, sizeOfLengths_, fsz) || !file_.readLE(pos, 4, fmask)) return false;
                        ds.singleChunkFilteredSize = fsz;
                        ds.singleChunkFilterMask = static_cast<uint32_t>(fmask);
                    }
                    return file_.readLE(pos, sizeOfOffsets_, ds.chunkIndexAddr);
                }
                case 2: // Implicit
                    ds.storage = DatasetVar::Storage::Hdf5ChunkedV4Implicit;
                    return file_.readLE(pos, sizeOfOffsets_, ds.chunkIndexAddr);
                case 3: // Fixed Array
                    ds.storage = DatasetVar::Storage::Hdf5ChunkedV4FixedArray;
                    if (!file_.readU8(pos, ds.arrayPageBits)) return false;
                    return file_.readLE(pos, sizeOfOffsets_, ds.chunkIndexAddr);
                case 4: // Extensible Array
                    ds.storage = DatasetVar::Storage::Hdf5ChunkedV4ExtensibleArray;
                    if (!file_.readU8(pos, ds.eaMaxBits) ||
                        !file_.readU8(pos, ds.eaIdxElems) ||
                        !file_.readU8(pos, ds.eaMinPtrs) ||
                        !file_.readU8(pos, ds.eaMinElems) ||
                        !file_.readU8(pos, ds.arrayPageBits)) return false;
                    return file_.readLE(pos, sizeOfOffsets_, ds.chunkIndexAddr);
                case 5: { // B-tree v2
                    ds.storage = DatasetVar::Storage::Hdf5ChunkedV4BTree2;
                    uint64_t ns = 0;
                    uint8_t sp = 0, mp = 0;
                    if (!file_.readLE(pos, 4, ns) || !file_.readU8(pos, sp) || !file_.readU8(pos, mp)) return false;
                    (void)sp; (void)mp;
                    ds.btree2NodeSize = static_cast<uint32_t>(ns);
                    return file_.readLE(pos, sizeOfOffsets_, ds.chunkIndexAddr);
                }
                default:
                    return false;
                }
            }
            return false;
        }
        return false;
    }

    void parseMsgFilterPipeline(uint64_t pos, std::vector<Hdf5Filter>& outFilters) const {
        outFilters.clear();
        uint8_t ver = 0, nfilters = 0;
        if (!file_.readU8(pos, ver) || !file_.readU8(pos, nfilters)) return;
        if (ver == 1) pos += 6;
        else if (ver != 2) return;

        for (uint8_t i = 0; i < nfilters && i < 32; ++i) {
            uint64_t filterId = 0, nameLen = 0, flags = 0, nClient = 0;
            if (ver == 1) {
                if (!file_.readLE(pos, 2, filterId) ||
                    !file_.readLE(pos, 2, nameLen) ||
                    !file_.readLE(pos, 2, flags) ||
                    !file_.readLE(pos, 2, nClient)) return;
                if (nameLen > 0) pos += ((nameLen + 7ULL) & ~7ULL);
            } else {
                if (!file_.readLE(pos, 2, filterId) ||
                    !file_.readLE(pos, 2, flags) ||
                    !file_.readLE(pos, 2, nClient)) return;
            }
            (void)flags;
            uint32_t firstClientVal = 0;
            for (uint64_t c = 0; c < nClient; ++c) {
                uint64_t cv = 0;
                if (!file_.readLE(pos, 4, cv)) return;
                if (c == 0) firstClientVal = static_cast<uint32_t>(cv);
            }
            if (ver == 1 && (nClient & 1u)) {
                pos += 4;
            }
            Hdf5Filter f{};
            f.id = static_cast<uint16_t>(filterId);
            if (f.id == 2) f.shuffleWidth = firstClientVal;
            outFilters.push_back(f);
        }
    }

    void parseMsgAttribute(uint64_t pos, uint64_t msgEnd, ParsedObject& out) const {
        if (pos >= msgEnd) return;
        uint8_t ver = 0, flags = 0;
        if (!file_.readU8(pos, ver) || !file_.readU8(pos, flags)) return;
        uint64_t nameSz = 0, dtSz = 0, dsSz = 0;
        if (!file_.readLE(pos, 2, nameSz) ||
            !file_.readLE(pos, 2, dtSz) ||
            !file_.readLE(pos, 2, dsSz)) return;
        if (ver == 3) pos += 1; // encoding
        else if (ver != 1 && ver != 2) return;
        if ((flags & 0x03) != 0) return; // Shared datatype/dataspace unsupported in attribute

        if (nameSz == 0 || nameSz > 1024 || pos + nameSz > msgEnd) return;
        std::vector<char> nameBuf(static_cast<size_t>(nameSz));
        if (!file_.readAt(pos, nameBuf.data(), nameBuf.size())) return;
        const std::string attrName = trimString(nameBuf.data(), nameBuf.size());
        pos += (ver == 1) ? ((nameSz + 7ULL) & ~7ULL) : nameSz;

        if (pos + dtSz > msgEnd) return;
        DataTypeDesc dt{};
        if (!parseMsgDatatype(pos, dt)) return;
        pos += (ver == 1) ? ((dtSz + 7ULL) & ~7ULL) : dtSz;

        if (pos + dsSz > msgEnd) return;
        DatasetVar dummy{};
        if (!parseMsgDataspace(pos, dummy)) return;
        pos += (ver == 1) ? ((dsSz + 7ULL) & ~7ULL) : dsSz;

        decodeAttributeValue(attrName, dt, dummy, pos, msgEnd, out);
    }

    void decodeAttributeValue(
        const std::string& attrName,
        const DataTypeDesc& dt,
        const DatasetVar& dummy,
        uint64_t pos,
        uint64_t endPos,
        ParsedObject& out
    ) const {
        if (attrName.empty() || pos > endPos) return;
        uint64_t numElems = 1;
        for (int i = 0; i < dummy.ndims; ++i) numElems *= dummy.dims[i];
        if (numElems == 0 || numElems > 1024) return;

        if (dt.isString && !dt.isVarLen) {
            const uint64_t strBytes = numElems * dt.size;
            if (strBytes == 0 || strBytes > 4096 || pos + strBytes > endPos) return;
            std::vector<char> sb(static_cast<size_t>(strBytes));
            if (file_.readAt(pos, sb.data(), sb.size())) {
                out.stringAttrs[attrName] = trimString(sb.data(), sb.size());
            }
            return;
        }
        if (dt.isVarLenString && pos + 4 + sizeOfOffsets_ + 4 <= endPos) {
            // HDF5 VL string record: len(4) + gcolAddr(sizeOfOffsets) + objIdx(4)
            uint64_t vlLen = 0, gcolAddr = 0, gcolIdx = 0;
            uint64_t p = pos;
            if (file_.readLE(p, 4, vlLen) &&
                file_.readLE(p, sizeOfOffsets_, gcolAddr) &&
                file_.readLE(p, 4, gcolIdx)) {
                std::string strVal;
                if (readGlobalHeapString(gcolAddr, static_cast<uint32_t>(gcolIdx), strVal)) {
                    out.stringAttrs[attrName] = trimString(strVal.data(), strVal.size());
                }
            }
            return;
        }
        if (dt.kind != NumericKind::Unknown && dt.size > 0 && dt.size <= 8 &&
            pos + numElems * dt.size <= endPos) {
            std::vector<uint8_t> raw(static_cast<size_t>(numElems * dt.size));
            if (file_.readAt(pos, raw.data(), raw.size())) {
                std::vector<float> vals(static_cast<size_t>(numElems));
                for (uint64_t i = 0; i < numElems; ++i) {
                    vals[static_cast<size_t>(i)] = unpackNumeric(raw.data() + i * dt.size, dt);
                }
                out.numericAttrs[attrName] = std::move(vals);
            }
        }
    }

    bool readGlobalHeapString(uint64_t gcolAddr, uint32_t objIdx, std::string& out) const {
        if (!isValidAddr(gcolAddr) || objIdx == 0) return false;
        uint64_t pos = toFileOffset(gcolAddr);
        uint8_t sig[4]{};
        if (!file_.readAt(pos, sig, 4) || std::memcmp(sig, "GCOL", 4) != 0) return false;
        pos += 4;
        uint8_t ver = 0;
        if (!file_.readU8(pos, ver) || ver != 1) return false;
        pos += 3; // reserved
        uint64_t collSize = 0;
        if (!file_.readLE(pos, sizeOfLengths_, collSize) || collSize < 16 || collSize > 64ULL * 1024ULL * 1024ULL) {
            return false;
        }
        const uint64_t end = toFileOffset(gcolAddr) + collSize;
        while (pos + 8 + sizeOfLengths_ <= end) {
            uint64_t idx = 0, refCnt = 0, objSize = 0;
            if (!file_.readLE(pos, 2, idx) || !file_.readLE(pos, 2, refCnt)) break;
            pos += 4; // reserved
            if (!file_.readLE(pos, sizeOfLengths_, objSize)) break;
            (void)refCnt;
            if (idx == 0) break;
            if (idx == objIdx) {
                if (objSize == 0) {
                    out.clear();
                    return true;
                }
                if (objSize > 65536 || pos + objSize > end) return false;
                std::vector<char> buf(static_cast<size_t>(objSize));
                if (!file_.readAt(pos, buf.data(), buf.size())) return false;
                out = trimString(buf.data(), buf.size());
                return true;
            }
            const uint64_t padded = (objSize + 7ULL) & ~7ULL;
            pos += padded;
        }
        return false;
    }

    bool parseFractalHeapHeader(uint64_t heapAddr, FractalHeap& fh) const {
        if (!isValidAddr(heapAddr)) return false;
        uint64_t pos = toFileOffset(heapAddr);
        uint8_t sig[4]{};
        if (!file_.readAt(pos, sig, 4) || std::memcmp(sig, "FRHP", 4) != 0) return false;
        pos += 4;
        uint8_t ver = 0;
        if (!file_.readU8(pos, ver) || ver != 0) return false;
        uint64_t idLen = 0, ioFiltLen = 0, maxManagedSz = 0;
        if (!file_.readLE(pos, 2, idLen) ||
            !file_.readLE(pos, 2, ioFiltLen) ||
            !file_.readU8(pos, fh.flags) ||
            !file_.readLE(pos, 4, maxManagedSz)) {
            return false;
        }
        fh.idLen = static_cast<uint16_t>(idLen);
        fh.ioFiltersLen = static_cast<uint16_t>(ioFiltLen);
        fh.maxManagedSize = static_cast<uint32_t>(maxManagedSz);

        // HDF5 III.G FRHP fields (10 sizeOfLengths_ + 2 sizeOfOffsets_):
        //   nextHugeId(L), btreeHugeAddr(O), freeSpaceManaged(L), freeSpaceMgrAddr(O),
        //   amtManaged(L), amtAllocated(L), offsetDirectIter(L), numManaged(L),
        //   sizeHuge(L), numHuge(L), sizeTiny(L), numTiny(L)
        pos += static_cast<uint64_t>(sizeOfLengths_); // nextHugeId
        if (!file_.readLE(pos, sizeOfOffsets_, fh.btreeHugeAddr)) return false;
        pos += static_cast<uint64_t>(sizeOfLengths_) + static_cast<uint64_t>(sizeOfOffsets_);
        pos += 8ULL * static_cast<uint64_t>(sizeOfLengths_);

        uint64_t maxHeapBits = 0, startRows = 0, curRows = 0;
        if (!file_.readLE(pos, 2, fh.tableWidth) ||
            !file_.readLE(pos, sizeOfLengths_, fh.startBlockSize) ||
            !file_.readLE(pos, sizeOfLengths_, fh.maxDirectBlockSize) ||
            !file_.readLE(pos, 2, maxHeapBits) ||
            !file_.readLE(pos, 2, startRows) ||
            !file_.readLE(pos, sizeOfOffsets_, fh.rootBlockAddr) ||
            !file_.readLE(pos, 2, curRows)) {
            return false;
        }
        (void)startRows;
        fh.maxHeapBits = static_cast<uint16_t>(maxHeapBits);
        fh.curRowsInRootIndirect = static_cast<uint16_t>(curRows);
        if (fh.tableWidth == 0 || fh.startBlockSize == 0 || fh.maxDirectBlockSize == 0) {
            return false;
        }

        if (fh.ioFiltersLen > 0) {
            uint64_t filtMask64 = 0;
            if (!file_.readLE(pos, sizeOfLengths_, fh.filteredRootSize) ||
                !file_.readLE(pos, 4, filtMask64)) {
                return false;
            }
            fh.filteredRootMask = static_cast<uint32_t>(filtMask64);
            parseMsgFilterPipeline(pos, fh.filters);
            pos += fh.ioFiltersLen;
        }

        if (!isValidAddr(fh.rootBlockAddr)) return true;

        const uint32_t blkOffSize = static_cast<uint32_t>(std::max<int>(1, (fh.maxHeapBits + 7) / 8));
        fh.blocks.clear();
        if (fh.curRowsInRootIndirect == 0) {
            FractalHeap::DirectBlock db{};
            db.offsetInHeap = 0;
            db.blockSize = fh.startBlockSize;
            db.fileAddr = fh.rootBlockAddr;
            db.filteredSize = fh.filteredRootSize;
            db.filterMask = fh.filteredRootMask;
            db.dataStartDelta = 5 + static_cast<uint32_t>(sizeOfOffsets_) + blkOffSize + ((fh.flags & 2) ? 4u : 0u);
            fh.blocks.push_back(std::move(db));
        } else {
            collectIndirectBlocks(fh, fh.rootBlockAddr, fh.curRowsInRootIndirect, 0ULL, blkOffSize, 0);
        }
        return true;
    }

    static uint16_t ilog2Floor(uint64_t v) {
        uint16_t r = 0;
        while (v > 1) {
            v >>= 1;
            ++r;
        }
        return r;
    }

    void collectIndirectBlocks(
        FractalHeap& fh,
        uint64_t indAddr,
        uint16_t nrows,
        uint64_t baseOffsetInHeap,
        uint32_t blkOffSize,
        int depth
    ) const {
        if (!isValidAddr(indAddr) || depth > 8 || fh.blocks.size() > 8192 || nrows == 0) return;
        uint64_t pos = toFileOffset(indAddr);
        uint8_t sig[4]{};
        if (!file_.readAt(pos, sig, 4) || std::memcmp(sig, "FHIB", 4) != 0) return;
        pos += 4;
        uint8_t ver = 0;
        if (!file_.readU8(pos, ver) || ver != 0) return;
        pos += static_cast<uint64_t>(sizeOfOffsets_) + blkOffSize;

        const uint64_t maxDirectRows = [&]() {
            uint64_t r = 0;
            uint64_t sz = fh.startBlockSize;
            while (sz <= fh.maxDirectBlockSize && r < 64) {
                ++r;
                if (r >= 2) {
                    if (sz > (std::numeric_limits<uint64_t>::max() >> 1)) break;
                    sz <<= 1ULL;
                }
            }
            return r;
        }();
        const uint64_t rowBaseSpan = std::max<uint64_t>(1ULL, fh.tableWidth * fh.startBlockSize);

        uint64_t curOffset = baseOffsetInHeap;
        for (uint16_t row = 0; row < nrows; ++row) {
            uint64_t rowBlockSize = fh.startBlockSize;
            if (row >= 2) {
                const uint16_t sh = row - 1;
                if (sh >= 62 || fh.startBlockSize > (std::numeric_limits<uint64_t>::max() >> sh)) break;
                rowBlockSize = fh.startBlockSize << sh;
            }
            const bool isDirectRow = (static_cast<uint64_t>(row) < maxDirectRows) && (rowBlockSize <= fh.maxDirectBlockSize);
            for (uint64_t col = 0; col < fh.tableWidth; ++col) {
                uint64_t childAddr = 0;
                if (!file_.readLE(pos, sizeOfOffsets_, childAddr)) return;
                if (isDirectRow) {
                    uint64_t filtSz = 0, filtMask = 0;
                    if (fh.ioFiltersLen > 0) {
                        if (!file_.readLE(pos, sizeOfLengths_, filtSz) || !file_.readLE(pos, 4, filtMask)) return;
                    }
                    if (isValidAddr(childAddr)) {
                        FractalHeap::DirectBlock db{};
                        db.offsetInHeap = curOffset;
                        db.blockSize = rowBlockSize;
                        db.fileAddr = childAddr;
                        db.filteredSize = filtSz;
                        db.filterMask = static_cast<uint32_t>(filtMask);
                        db.dataStartDelta = 5 + static_cast<uint32_t>(sizeOfOffsets_) + blkOffSize + ((fh.flags & 2) ? 4u : 0u);
                        fh.blocks.push_back(std::move(db));
                    }
                } else {
                    if (isValidAddr(childAddr)) {
                        const uint64_t ratio = std::max<uint64_t>(1ULL, rowBlockSize / rowBaseSpan);
                        const uint16_t childRows = ilog2Floor(ratio) + 1;
                        collectIndirectBlocks(fh, childAddr, childRows, curOffset, blkOffSize, depth + 1);
                    }
                }
                curOffset += rowBlockSize;
            }
        }
    }

    bool readFractalHeapObject(const FractalHeap& fh, const uint8_t* idBytes, size_t idLen, std::vector<uint8_t>& outBytes) const {
        if (!idBytes || idLen == 0) return false;
        const uint8_t versionAndType = idBytes[0];
        const uint8_t type = (versionAndType >> 4) & 0x03;

        if (type == 2) {
            // Tiny object stored directly inside heap ID bytes
            size_t hdrBytes = 1;
            size_t length = static_cast<size_t>(versionAndType & 0x0Fu) + 1u;
            if (idLen > 17 && idLen >= 2) {
                length = (static_cast<size_t>(versionAndType & 0x0Fu) << 8) | idBytes[1];
                length += 1u;
                hdrBytes = 2;
            }
            if (hdrBytes + length > idLen) return false;
            outBytes.assign(idBytes + hdrBytes, idBytes + hdrBytes + length);
            return true;
        }

        if (type == 1) {
            // Huge object stored externally in B-tree v2 (rare for links/attrs)
            if (!isValidAddr(fh.btreeHugeAddr) || idLen <= 1) return false;
            uint64_t targetId = 0;
            const size_t n = std::min<size_t>(8, idLen - 1);
            for (size_t b = 0; b < n; ++b) targetId |= static_cast<uint64_t>(idBytes[1 + b]) << (b * 8);
            std::vector<std::vector<uint8_t>> recs;
            uint8_t btType = 0;
            if (!readBtree2Records(fh.btreeHugeAddr, 0, recs, btType)) return false;
            const size_t minRec = static_cast<size_t>(sizeOfOffsets_ + sizeOfLengths_);
            for (const auto& r : recs) {
                if (r.size() < minRec + 1) continue;
                uint64_t addr = 0, len = 0;
                for (int b = sizeOfOffsets_ - 1; b >= 0; --b) addr = (addr << 8) | r[b];
                for (int b = sizeOfLengths_ - 1; b >= 0; --b) len = (len << 8) | r[sizeOfOffsets_ + b];
                // Type 1/2 indirect vs 3/4 direct; check trailing huge object id match if present
                if (r.size() >= minRec + static_cast<size_t>(sizeOfLengths_)) {
                    uint64_t recId = 0;
                    const size_t idOff = r.size() - static_cast<size_t>(sizeOfLengths_);
                    for (int b = sizeOfLengths_ - 1; b >= 0; --b) recId = (recId << 8) | r[idOff + b];
                    if (recId == targetId && isValidAddr(addr) && len > 0 && len <= 1048576ULL) {
                        outBytes.resize(static_cast<size_t>(len));
                        return file_.readAt(toFileOffset(addr), outBytes.data(), outBytes.size());
                    }
                }
            }
            return false;
        }

        if (type != 0) return false;

        const int offBytes = std::max(1, (fh.maxHeapBits + 7) / 8);
        const int lenBytes = static_cast<int>(idLen) - 1 - offBytes;
        if (offBytes <= 0 || offBytes > 8 || lenBytes <= 0 || lenBytes > 8) return false;

        uint64_t offset = 0;
        for (int b = 0; b < offBytes; ++b) {
            offset |= static_cast<uint64_t>(idBytes[1 + b]) << (b * 8);
        }
        uint64_t length = 0;
        for (int b = 0; b < lenBytes; ++b) {
            length |= static_cast<uint64_t>(idBytes[1 + offBytes + b]) << (b * 8);
        }
        if (length == 0 || length > 1048576ULL) return false;

        for (const auto& blk : fh.blocks) {
            if (offset >= blk.offsetInHeap && offset + length <= blk.offsetInHeap + blk.blockSize) {
                const uint64_t delta = offset - blk.offsetInHeap;
                if (fh.ioFiltersLen > 0 && !fh.filters.empty() && blk.filteredSize > 0 && blk.blockSize <= kMaxChunkBytes) {
                    if (blk.cachedDecompressed.empty()) {
                        std::vector<uint8_t> comp(static_cast<size_t>(std::min<uint64_t>(blk.filteredSize, kMaxChunkBytes)));
                        if (!file_.readAt(toFileOffset(blk.fileAddr), comp.data(), comp.size())) return false;
                        std::vector<uint8_t> scratch;
                        std::string err;
                        if (!decodeChunkFilters(comp, blk.cachedDecompressed, scratch, fh.filters,
                                                blk.filterMask, blk.blockSize, 1, err)) {
                            return false;
                        }
                    }
                    if (delta + length <= blk.cachedDecompressed.size()) {
                        outBytes.assign(
                            blk.cachedDecompressed.begin() + static_cast<size_t>(delta),
                            blk.cachedDecompressed.begin() + static_cast<size_t>(delta + length)
                        );
                        return true;
                    }
                    return false;
                }
                outBytes.resize(static_cast<size_t>(length));
                return file_.readAt(toFileOffset(blk.fileAddr) + delta, outBytes.data(), outBytes.size());
            }
        }
        return false;
    }

    struct Btree2LevelInfo {
        uint64_t maxNrec = 0;
        uint64_t cumMaxNrec = 0;
        int cntBytes = 1;
        int totBytes = 0;
    };

    // Generic B-tree v2 raw record reader (supports ANY depth >= 0 with exact H5B2 per-level field widths)
    bool readBtree2Records(
        uint64_t bthdAddr,
        uint32_t expectedNodeSize,
        std::vector<std::vector<uint8_t>>& outRecords,
        uint8_t& outType
    ) const {
        if (!isValidAddr(bthdAddr)) return false;
        uint64_t pos = toFileOffset(bthdAddr);
        uint8_t sig[4]{};
        if (!file_.readAt(pos, sig, 4) || std::memcmp(sig, "BTHD", 4) != 0) return false;
        pos += 4;
        uint8_t ver = 0, splitPct = 0, mergePct = 0;
        uint64_t nodeSize = 0, recSize = 0, depth = 0, rootAddr = 0, nRecsRoot = 0, totalRecs = 0;
        if (!file_.readU8(pos, ver) || ver != 0 ||
            !file_.readU8(pos, outType) ||
            !file_.readLE(pos, 4, nodeSize) ||
            !file_.readLE(pos, 2, recSize) ||
            !file_.readLE(pos, 2, depth) ||
            !file_.readU8(pos, splitPct) ||
            !file_.readU8(pos, mergePct) ||
            !file_.readLE(pos, sizeOfOffsets_, rootAddr) ||
            !file_.readLE(pos, 2, nRecsRoot) ||
            !file_.readLE(pos, sizeOfLengths_, totalRecs)) {
            return false;
        }
        (void)splitPct; (void)mergePct; (void)expectedNodeSize;
        if (!isValidAddr(rootAddr) || recSize == 0 || recSize > 4096 || nRecsRoot == 0 || totalRecs == 0) return true;
        if (depth > 16 || totalRecs > 500000ULL || nodeSize < 12) return false;

        // Compute exact H5B2_hdr_init per-level node capacities and cumulative limits
        std::vector<Btree2LevelInfo> levelInfo(static_cast<size_t>(depth) + 1);
        levelInfo[0].maxNrec = std::max<uint64_t>(1, (nodeSize - 10) / recSize);
        levelInfo[0].cumMaxNrec = levelInfo[0].maxNrec;
        for (size_t l = 1; l <= static_cast<size_t>(depth); ++l) {
            const int cntB = bytesNeededForMax(levelInfo[l - 1].maxNrec);
            const int totB = (l > 1) ? bytesNeededForMax(levelInfo[l - 1].cumMaxNrec) : 0;
            const uint64_t ptrSz = static_cast<uint64_t>(sizeOfOffsets_) + cntB + totB;
            const uint64_t usable = (nodeSize > 10 + ptrSz) ? (nodeSize - 10 - ptrSz) : 0;
            const uint64_t maxN = std::max<uint64_t>(1, usable / (recSize + ptrSz));
            levelInfo[l].cntBytes = cntB;
            levelInfo[l].totBytes = totB;
            levelInfo[l].maxNrec = maxN;
            levelInfo[l].cumMaxNrec = (maxN + 1) * levelInfo[l - 1].cumMaxNrec + maxN;
        }

        outRecords.reserve(static_cast<size_t>(std::min<uint64_t>(totalRecs, 131072ULL)));
        return readBtree2Node(
            rootAddr,
            static_cast<uint16_t>(depth),
            static_cast<uint16_t>(nRecsRoot),
            static_cast<uint16_t>(recSize),
            levelInfo,
            outRecords
        );
    }

    bool readBtree2Node(
        uint64_t nodeAddr,
        uint16_t level,
        uint16_t nRecs,
        uint16_t recSize,
        const std::vector<Btree2LevelInfo>& levelInfo,
        std::vector<std::vector<uint8_t>>& outRecords
    ) const {
        if (!isValidAddr(nodeAddr) || nRecs == 0) return true;
        uint64_t pos = toFileOffset(nodeAddr);
        uint8_t sig[4]{};
        if (!file_.readAt(pos, sig, 4)) return false;
        pos += 4;
        uint8_t ver = 0, type = 0;
        if (!file_.readU8(pos, ver) || !file_.readU8(pos, type) || ver != 0) return false;
        (void)type;

        if (level == 0 && std::memcmp(sig, "BTLF", 4) == 0) {
            for (uint16_t i = 0; i < nRecs; ++i) {
                std::vector<uint8_t> rec(recSize);
                if (!file_.readAt(pos, rec.data(), recSize)) return false;
                pos += recSize;
                outRecords.push_back(std::move(rec));
            }
            return true;
        }

        if (level > 0 && std::memcmp(sig, "BTIN", 4) == 0) {
            for (uint16_t i = 0; i < nRecs; ++i) {
                std::vector<uint8_t> rec(recSize);
                if (!file_.readAt(pos, rec.data(), recSize)) return false;
                pos += recSize;
                outRecords.push_back(std::move(rec));
            }
            const int cntBytes = levelInfo[level].cntBytes;
            const int totBytes = levelInfo[level].totBytes;
            for (uint16_t c = 0; c <= nRecs; ++c) {
                uint64_t childAddr = 0, childRecs = 0, childTot = 0;
                if (!file_.readLE(pos, sizeOfOffsets_, childAddr)) return false;
                if (!file_.readLE(pos, cntBytes, childRecs)) return false;
                if (totBytes > 0) {
                    if (!file_.readLE(pos, totBytes, childTot)) return false;
                }
                (void)childTot;
                if (isValidAddr(childAddr) && childRecs > 0) {
                    if (!readBtree2Node(
                            childAddr,
                            static_cast<uint16_t>(level - 1),
                            static_cast<uint16_t>(childRecs),
                            recSize,
                            levelInfo,
                            outRecords)) {
                        return false;
                    }
                }
            }
            return true;
        }
        return false;
    }

    void parseDenseAttributes(uint64_t fhAddr, uint64_t btAddr, ParsedObject& out) const {
        FractalHeap fh{};
        if (!parseFractalHeapHeader(fhAddr, fh)) return;
        std::vector<std::vector<uint8_t>> recs;
        uint8_t btType = 0;
        if (!readBtree2Records(btAddr, 0, recs, btType)) return;
        if (btType != 8 && btType != 9) return;
        for (const auto& rec : recs) {
            if (fh.idLen == 0 || rec.size() < fh.idLen) continue;
            std::vector<uint8_t> attrMsg;
            if (!readFractalHeapObject(fh, rec.data(), fh.idLen, attrMsg)) continue;
            // Parse Attribute Message from in-memory attrMsg buffer
            parseInMemoryAttribute(attrMsg, out);
        }
    }

    void parseInMemoryAttribute(const std::vector<uint8_t>& buf, ParsedObject& out) const {
        if (buf.size() < 8) return;
        size_t p = 0;
        const uint8_t ver = buf[p++];
        const uint8_t flags = buf[p++];
        auto r16 = [&](size_t& idx) -> uint16_t {
            uint16_t v = static_cast<uint16_t>(buf[idx] | (buf[idx + 1] << 8));
            idx += 2;
            return v;
        };
        const uint16_t nameSz = r16(p);
        const uint16_t dtSz = r16(p);
        const uint16_t dsSz = r16(p);
        if (ver == 3) {
            if (p >= buf.size()) return;
            ++p; // encoding
        } else if (ver != 1 && ver != 2) {
            return;
        }
        if ((flags & 0x03) != 0) return;
        if (nameSz == 0 || p + nameSz > buf.size()) return;
        const std::string attrName = trimString(reinterpret_cast<const char*>(buf.data() + p), nameSz);
        p += (ver == 1) ? ((nameSz + 7u) & ~7u) : nameSz;
        if (p + dtSz > buf.size() || dtSz < 8) return;

        DataTypeDesc dt{};
        const uint8_t cv = buf[p];
        dt.classId = cv & 0x0F;
        dt.bitField = static_cast<uint32_t>(buf[p + 1]) |
                      (static_cast<uint32_t>(buf[p + 2]) << 8) |
                      (static_cast<uint32_t>(buf[p + 3]) << 16);
        dt.size = static_cast<uint32_t>(buf[p + 4]) |
                  (static_cast<uint32_t>(buf[p + 5]) << 8) |
                  (static_cast<uint32_t>(buf[p + 6]) << 16) |
                  (static_cast<uint32_t>(buf[p + 7]) << 24);
        dt.bigEndian = (dt.bitField & 0x01u) != 0;
        if (dt.classId == 0) {
            dt.isSigned = (dt.bitField & 0x08u) != 0;
            if (dt.size == 1) dt.kind = dt.isSigned ? NumericKind::Int8 : NumericKind::UInt8;
            else if (dt.size == 2) dt.kind = dt.isSigned ? NumericKind::Int16 : NumericKind::UInt16;
            else if (dt.size == 4) dt.kind = dt.isSigned ? NumericKind::Int32 : NumericKind::UInt32;
            else if (dt.size == 8) dt.kind = dt.isSigned ? NumericKind::Int64 : NumericKind::UInt64;
        } else if (dt.classId == 1) {
            dt.isSigned = true;
            if (dt.size == 4) dt.kind = NumericKind::Float32;
            else if (dt.size == 8) dt.kind = NumericKind::Float64;
        } else if (dt.classId == 3) {
            dt.isString = true;
        } else if (dt.classId == 9) {
            dt.isVarLen = true;
            dt.isVarLenString = (dt.bitField & 0x0Fu) == 1;
            if (dt.isVarLenString) dt.isString = true;
        }
        p += (ver == 1) ? ((dtSz + 7u) & ~7u) : dtSz;

        if (p + dsSz > buf.size() || dsSz < 3) return;
        const uint8_t dsVer = buf[p];
        const uint8_t dsNdims = buf[p + 1];
        size_t dp = p + ((dsVer == 1) ? 8u : 4u);
        uint64_t numElems = 1;
        for (uint8_t d = 0; d < dsNdims && dp + static_cast<size_t>(sizeOfLengths_) <= p + dsSz; ++d) {
            uint64_t dv = 0;
            for (int b = sizeOfLengths_ - 1; b >= 0; --b) dv = (dv << 8) | buf[dp + b];
            numElems *= dv;
            dp += sizeOfLengths_;
        }
        p += (ver == 1) ? ((dsSz + 7u) & ~7u) : dsSz;
        if (p >= buf.size() || numElems == 0 || numElems > 1024) return;

        if (dt.isString && !dt.isVarLen) {
            const uint64_t strBytes = numElems * dt.size;
            if (strBytes > 0 && strBytes <= 4096 && p + strBytes <= buf.size()) {
                out.stringAttrs[attrName] = trimString(reinterpret_cast<const char*>(buf.data() + p), static_cast<size_t>(strBytes));
            }
        } else if (dt.isVarLenString && p + 8 + static_cast<size_t>(sizeOfOffsets_) <= buf.size()) {
            uint64_t gcolAddr = 0, gcolIdx = 0;
            size_t vp = p + 4;
            for (int b = sizeOfOffsets_ - 1; b >= 0; --b) gcolAddr = (gcolAddr << 8) | buf[vp + b];
            vp += sizeOfOffsets_;
            for (int b = 3; b >= 0; --b) gcolIdx = (gcolIdx << 8) | buf[vp + b];
            std::string strVal;
            if (readGlobalHeapString(gcolAddr, static_cast<uint32_t>(gcolIdx), strVal)) {
                out.stringAttrs[attrName] = trimString(strVal.data(), strVal.size());
            }
        } else if (dt.kind != NumericKind::Unknown && dt.size > 0 && p + numElems * dt.size <= buf.size()) {
            std::vector<float> vals(static_cast<size_t>(numElems));
            for (uint64_t i = 0; i < numElems; ++i) {
                vals[static_cast<size_t>(i)] = unpackNumeric(buf.data() + p + i * dt.size, dt);
            }
            out.numericAttrs[attrName] = std::move(vals);
        }
    }

    bool collectGroupChildren(
        const ParsedObject& grp,
        std::vector<GroupChild>& outChildren
    ) const {
        outChildren = grp.directLinks;

        // 1. v2 dense links (FRHP + BTHD type 5/6)
        if (isValidAddr(grp.linkFractalHeapAddr) && isValidAddr(grp.linkBtree2Addr)) {
            FractalHeap fh{};
            std::vector<std::vector<uint8_t>> recs;
            uint8_t btType = 0;
            if (parseFractalHeapHeader(grp.linkFractalHeapAddr, fh) &&
                readBtree2Records(grp.linkBtree2Addr, 0, recs, btType) &&
                (btType == 5 || btType == 6)) {
                for (const auto& rec : recs) {
                    const size_t idOff = (btType == 5) ? 4u : 8u;
                    if (fh.idLen == 0 || rec.size() < idOff + fh.idLen) continue;
                    std::vector<uint8_t> linkMsg;
                    if (readFractalHeapObject(fh, rec.data() + idOff, fh.idLen, linkMsg)) {
                        parseInMemoryLink(linkMsg, outChildren);
                    }
                }
            }
        }

        // 2. v1 Symbol Table group (TREE node_type=0 + HEAP + SNOD)
        uint64_t btAddr = isValidAddr(grp.v1BtreeAddr) ? grp.v1BtreeAddr : rootBtreeAddr_;
        uint64_t heapAddr = isValidAddr(grp.v1HeapAddr) ? grp.v1HeapAddr : rootHeapAddr_;
        if (isValidAddr(btAddr) && isValidAddr(heapAddr)) {
            uint64_t heapDataAddr = kInvalidAddr;
            uint64_t heapDataSize = 0;
            if (readLocalHeapHeader(heapAddr, heapDataAddr, heapDataSize)) {
                std::vector<std::pair<std::string, uint64_t>> v1Entries;
                collectV1GroupBtree(btAddr, heapDataAddr, heapDataSize, v1Entries, 0);
                for (auto& ve : v1Entries) {
                    GroupChild child{};
                    child.name = std::move(ve.first);
                    child.objAddr = ve.second;
                    outChildren.push_back(std::move(child));
                }
            }
        }
        return !outChildren.empty();
    }

    void parseInMemoryLink(
        const std::vector<uint8_t>& buf,
        std::vector<GroupChild>& outChildren
    ) const {
        if (buf.size() < 3 || buf[0] != 1) return;
        size_t p = 1;
        const uint8_t flags = buf[p++];
        uint8_t linkType = 0;
        if (flags & 0x08) {
            if (p >= buf.size()) return;
            linkType = buf[p++];
        }
        if (flags & 0x04) p += 8;
        if (flags & 0x10) p += 1;
        const int nameLenBytes = 1 << (flags & 0x03);
        if (p + nameLenBytes > buf.size()) return;
        uint64_t nameLen = 0;
        for (int b = nameLenBytes - 1; b >= 0; --b) nameLen = (nameLen << 8) | buf[p + b];
        p += nameLenBytes;
        if (nameLen == 0 || nameLen > 4096 || p + nameLen > buf.size()) return;
        std::string name(reinterpret_cast<const char*>(buf.data() + p), static_cast<size_t>(nameLen));
        p += nameLen;
        if (linkType == 0 && p + static_cast<size_t>(sizeOfOffsets_) <= buf.size()) {
            uint64_t addr = 0;
            for (int b = sizeOfOffsets_ - 1; b >= 0; --b) addr = (addr << 8) | buf[p + b];
            GroupChild child{};
            child.name = std::move(name);
            child.objAddr = addr;
            outChildren.push_back(std::move(child));
        } else if (linkType == 1 && p + 2 <= buf.size()) {
            const uint16_t slLen = static_cast<uint16_t>(buf[p] | (buf[p + 1] << 8));
            p += 2;
            if (slLen > 0 && slLen <= 4096 && p + slLen <= buf.size()) {
                GroupChild child{};
                child.name = std::move(name);
                child.softLinkTarget = trimString(reinterpret_cast<const char*>(buf.data() + p), slLen);
                outChildren.push_back(std::move(child));
            }
        }
    }

    bool readLocalHeapHeader(uint64_t heapAddr, uint64_t& outDataAddr, uint64_t& outDataSize) const {
        if (!isValidAddr(heapAddr)) return false;
        uint64_t pos = toFileOffset(heapAddr);
        uint8_t sig[4]{};
        if (!file_.readAt(pos, sig, 4) || std::memcmp(sig, "HEAP", 4) != 0) return false;
        pos += 8; // sig(4) + ver(1) + reserved(3)
        uint64_t freeOff = 0;
        return file_.readLE(pos, sizeOfLengths_, outDataSize) &&
               file_.readLE(pos, sizeOfLengths_, freeOff) &&
               file_.readLE(pos, sizeOfOffsets_, outDataAddr);
    }

    void collectV1GroupBtree(
        uint64_t btreeAddr,
        uint64_t heapDataAddr,
        uint64_t heapDataSize,
        std::vector<std::pair<std::string, uint64_t>>& outChildren,
        int depth
    ) const {
        if (!isValidAddr(btreeAddr) || depth > 16) return;
        uint64_t pos = toFileOffset(btreeAddr);
        uint8_t sig[4]{};
        if (!file_.readAt(pos, sig, 4) || std::memcmp(sig, "TREE", 4) != 0) return;
        pos += 4;
        uint8_t nodeType = 0, nodeLevel = 0;
        uint64_t entriesUsed = 0, leftSib = 0, rightSib = 0;
        if (!file_.readU8(pos, nodeType) || nodeType != 0 ||
            !file_.readU8(pos, nodeLevel) ||
            !file_.readLE(pos, 2, entriesUsed) ||
            !file_.readLE(pos, sizeOfOffsets_, leftSib) ||
            !file_.readLE(pos, sizeOfOffsets_, rightSib)) return;
        (void)leftSib; (void)rightSib;

        for (uint64_t i = 0; i < entriesUsed; ++i) {
            pos += static_cast<uint64_t>(sizeOfLengths_); // key[i]
            uint64_t childAddr = 0;
            if (!file_.readLE(pos, sizeOfOffsets_, childAddr)) return;
            if (nodeLevel > 0) {
                collectV1GroupBtree(childAddr, heapDataAddr, heapDataSize, outChildren, depth + 1);
            } else {
                readSnodEntries(childAddr, heapDataAddr, heapDataSize, outChildren);
            }
        }
    }

    void readSnodEntries(
        uint64_t snodAddr,
        uint64_t heapDataAddr,
        uint64_t heapDataSize,
        std::vector<std::pair<std::string, uint64_t>>& outChildren
    ) const {
        if (!isValidAddr(snodAddr)) return;
        uint64_t pos = toFileOffset(snodAddr);
        uint8_t sig[4]{};
        if (!file_.readAt(pos, sig, 4) || std::memcmp(sig, "SNOD", 4) != 0) return;
        pos += 4;
        uint8_t ver = 0, res = 0;
        uint64_t numSym = 0;
        if (!file_.readU8(pos, ver) || !file_.readU8(pos, res) ||
            !file_.readLE(pos, 2, numSym)) return;
        (void)ver; (void)res;
        for (uint64_t i = 0; i < numSym; ++i) {
            uint64_t nameOff = 0, objAddr = 0, cacheType = 0, rsv = 0;
            if (!file_.readLE(pos, sizeOfOffsets_, nameOff) ||
                !file_.readLE(pos, sizeOfOffsets_, objAddr) ||
                !file_.readLE(pos, 4, cacheType) ||
                !file_.readLE(pos, 4, rsv)) return;
            (void)cacheType; (void)rsv;
            pos += 16; // scratch-pad
            if (nameOff < heapDataSize && isValidAddr(objAddr)) {
                uint64_t np = toFileOffset(heapDataAddr) + nameOff;
                std::string name;
                if (file_.readCString(np, 1024, name) && !name.empty()) {
                    outChildren.emplace_back(std::move(name), objAddr);
                }
            }
        }
    }

    // Collect chunk descriptors across ALL HDF5 chunk indexing variants
    bool collectDatasetChunks(const DatasetVar& ds, std::vector<Hdf5Chunk>& chunks, std::string& outError) const {
        chunks.clear();
        const uint64_t totalRawChunkBytes = [&]() {
            uint64_t elems = 1;
            for (int i = 0; i < ds.ndims; ++i) elems *= std::max<uint32_t>(1, ds.chunkDims[i]);
            return elems * ds.dt.size;
        }();

        if (ds.storage == DatasetVar::Storage::Hdf5ChunkedV3) {
            if (!isValidAddr(ds.chunkIndexAddr)) return true;
            return collectV1ChunkBtree(ds.chunkIndexAddr, ds.ndims, totalRawChunkBytes, chunks, 0, outError);
        }

        if (ds.storage == DatasetVar::Storage::Hdf5ChunkedV4Single) {
            if (!isValidAddr(ds.chunkIndexAddr)) return true;
            Hdf5Chunk ch{};
            ch.fileOffset = ds.chunkIndexAddr;
            ch.compressedSize = (ds.singleChunkFilteredSize > 0) ? ds.singleChunkFilteredSize : totalRawChunkBytes;
            ch.filterMask = ds.singleChunkFilterMask;
            chunks.push_back(ch);
            return true;
        }

        if (ds.storage == DatasetVar::Storage::Hdf5ChunkedV4Implicit) {
            if (!isValidAddr(ds.chunkIndexAddr)) return true;
            enumerateGridChunks(ds, [&](uint64_t linearIdx, const std::array<uint64_t, 4>& starts) {
                Hdf5Chunk ch{};
                ch.start = starts;
                ch.fileOffset = ds.chunkIndexAddr + linearIdx * totalRawChunkBytes;
                ch.compressedSize = totalRawChunkBytes;
                ch.filterMask = 0;
                chunks.push_back(ch);
            });
            return true;
        }

        if (ds.storage == DatasetVar::Storage::Hdf5ChunkedV4FixedArray) {
            return collectFixedArrayChunks(ds, totalRawChunkBytes, chunks, outError);
        }

        if (ds.storage == DatasetVar::Storage::Hdf5ChunkedV4ExtensibleArray) {
            return collectExtensibleArrayChunks(ds, totalRawChunkBytes, chunks, outError);
        }

        if (ds.storage == DatasetVar::Storage::Hdf5ChunkedV4BTree2) {
            if (!isValidAddr(ds.chunkIndexAddr)) return true;
            std::vector<std::vector<uint8_t>> recs;
            uint8_t btType = 0;
            if (!readBtree2Records(ds.chunkIndexAddr, ds.btree2NodeSize, recs, btType)) {
                outError = "Failed reading HDF5 v2 chunk B-tree in " + ds.name;
                return false;
            }
            for (const auto& rec : recs) {
                if (rec.size() < static_cast<size_t>(sizeOfOffsets_) + static_cast<size_t>(ds.ndims) * 8u) {
                    continue;
                }
                Hdf5Chunk ch{};
                size_t p = 0;
                for (int b = sizeOfOffsets_ - 1; b >= 0; --b) ch.fileOffset = (ch.fileOffset << 8) | rec[p + b];
                p += sizeOfOffsets_;
                if (btType == 11) {
                    const size_t needRemaining = 4u + static_cast<size_t>(ds.ndims) * 8u;
                    const size_t chunkSzBytes = (rec.size() > p + needRemaining) ? (rec.size() - p - needRemaining) : 0;
                    for (int b = static_cast<int>(chunkSzBytes) - 1; b >= 0; --b) {
                        ch.compressedSize = (ch.compressedSize << 8) | rec[p + b];
                    }
                    p += chunkSzBytes;
                    ch.filterMask = static_cast<uint32_t>(rec[p]) | (static_cast<uint32_t>(rec[p + 1]) << 8) |
                                    (static_cast<uint32_t>(rec[p + 2]) << 16) | (static_cast<uint32_t>(rec[p + 3]) << 24);
                    p += 4;
                } else {
                    ch.compressedSize = totalRawChunkBytes;
                }
                for (int d = 0; d < ds.ndims; ++d) {
                    uint64_t scaled = 0;
                    for (int b = 7; b >= 0; --b) scaled = (scaled << 8) | rec[p + d * 8 + b];
                    ch.start[d] = scaled * ds.chunkDims[d];
                }
                if (isValidAddr(ch.fileOffset)) chunks.push_back(ch);
            }
            return true;
        }

        return true;
    }

    template <typename Callback>
    void enumerateGridChunks(const DatasetVar& ds, Callback&& cb) const {
        std::array<uint64_t, 4> nChunks{1, 1, 1, 1};
        for (int d = 0; d < ds.ndims; ++d) {
            nChunks[d] = (ds.dims[d] + ds.chunkDims[d] - 1) / std::max<uint32_t>(1, ds.chunkDims[d]);
        }
        uint64_t idx = 0;
        for (uint64_t c0 = 0; c0 < nChunks[0]; ++c0) {
            for (uint64_t c1 = 0; c1 < (ds.ndims >= 2 ? nChunks[1] : 1); ++c1) {
                for (uint64_t c2 = 0; c2 < (ds.ndims >= 3 ? nChunks[2] : 1); ++c2) {
                    for (uint64_t c3 = 0; c3 < (ds.ndims >= 4 ? nChunks[3] : 1); ++c3) {
                        std::array<uint64_t, 4> starts{
                            c0 * ds.chunkDims[0],
                            c1 * ds.chunkDims[1],
                            c2 * ds.chunkDims[2],
                            c3 * ds.chunkDims[3]
                        };
                        cb(idx++, starts);
                    }
                }
            }
        }
    }

    std::array<uint64_t, 4> linearChunkToStarts(const DatasetVar& ds, uint64_t linearIdx) const {
        std::array<uint64_t, 4> nChunks{1, 1, 1, 1};
        for (int d = 0; d < ds.ndims; ++d) {
            nChunks[d] = std::max<uint64_t>(1, (ds.dims[d] + ds.chunkDims[d] - 1) / std::max<uint32_t>(1, ds.chunkDims[d]));
        }
        std::array<uint64_t, 4> starts{};
        uint64_t rem = linearIdx;
        for (int d = ds.ndims - 1; d >= 0; --d) {
            const uint64_t coord = rem % nChunks[d];
            rem /= nChunks[d];
            starts[d] = coord * ds.chunkDims[d];
        }
        return starts;
    }

    bool collectV1ChunkBtree(
        uint64_t btreeAddr,
        int ndims,
        uint64_t totalRawChunkBytes,
        std::vector<Hdf5Chunk>& chunks,
        int depth,
        std::string& outError
    ) const {
        if (!isValidAddr(btreeAddr)) return true;
        if (depth > 24) {
            outError = "HDF5 B-tree depth exceeded safety limit";
            return false;
        }
        uint64_t pos = toFileOffset(btreeAddr);
        uint8_t sig[4]{};
        if (!file_.readAt(pos, sig, 4) || std::memcmp(sig, "TREE", 4) != 0) {
            outError = "Corrupt HDF5 chunk B-tree node";
            return false;
        }
        pos += 4;
        uint8_t nodeType = 0, nodeLevel = 0;
        uint64_t entriesUsed = 0, leftSib = 0, rightSib = 0;
        if (!file_.readU8(pos, nodeType) || nodeType != 1 ||
            !file_.readU8(pos, nodeLevel) ||
            !file_.readLE(pos, 2, entriesUsed) ||
            !file_.readLE(pos, sizeOfOffsets_, leftSib) ||
            !file_.readLE(pos, sizeOfOffsets_, rightSib)) {
            outError = "Truncated HDF5 chunk B-tree node";
            return false;
        }
        (void)leftSib; (void)rightSib;

        for (uint64_t i = 0; i < entriesUsed; ++i) {
            uint64_t chunkSize = 0, filterMask = 0;
            if (!file_.readLE(pos, 4, chunkSize) || !file_.readLE(pos, 4, filterMask)) {
                return false;
            }
            std::array<uint64_t, 4> starts{};
            for (int d = 0; d < ndims; ++d) {
                uint64_t s = 0;
                if (!file_.readLE(pos, 8, s)) return false;
                if (d < 4) starts[d] = s;
            }
            pos += 8; // Trailing 0 coordinate for element byte offset (ndims + 1 keys)
            uint64_t childAddr = 0;
            if (!file_.readLE(pos, sizeOfOffsets_, childAddr)) return false;

            if (nodeLevel > 0) {
                if (!collectV1ChunkBtree(childAddr, ndims, totalRawChunkBytes, chunks, depth + 1, outError)) {
                    return false;
                }
            } else if (isValidAddr(childAddr)) {
                Hdf5Chunk ch{};
                ch.start = starts;
                ch.fileOffset = childAddr;
                ch.compressedSize = (chunkSize > 0) ? chunkSize : totalRawChunkBytes;
                ch.filterMask = static_cast<uint32_t>(filterMask);
                chunks.push_back(ch);
            }
        }
        return true;
    }

    bool collectFixedArrayChunks(
        const DatasetVar& ds,
        uint64_t totalRawChunkBytes,
        std::vector<Hdf5Chunk>& chunks,
        std::string& outError
    ) const {
        if (!isValidAddr(ds.chunkIndexAddr)) return true;
        uint64_t pos = toFileOffset(ds.chunkIndexAddr);
        uint8_t sig[4]{};
        if (!file_.readAt(pos, sig, 4) || std::memcmp(sig, "FAHD", 4) != 0) return false;
        pos += 4;
        uint8_t ver = 0, clientId = 0, entrySize = 0, pageBits = 0;
        uint64_t maxEntries = 0, dataBlkAddr = 0;
        if (!file_.readU8(pos, ver) || ver != 0 ||
            !file_.readU8(pos, clientId) ||
            !file_.readU8(pos, entrySize) ||
            !file_.readU8(pos, pageBits) ||
            !file_.readLE(pos, sizeOfLengths_, maxEntries) ||
            !file_.readLE(pos, sizeOfOffsets_, dataBlkAddr)) return false;
        if (!isValidAddr(dataBlkAddr) || maxEntries == 0 || maxEntries > 500000ULL) return true;

        const bool filtered = (clientId == 1);
        const uint64_t pageEntries = 1ULL << std::min<uint8_t>(pageBits, 24);
        const bool paged = (maxEntries > pageEntries);

        uint64_t dbPos = toFileOffset(dataBlkAddr);
        if (!file_.readAt(dbPos, sig, 4) || std::memcmp(sig, "FADB", 4) != 0) return false;
        dbPos += 6; // sig + ver(1) + clientId(1)
        uint64_t hdrCheck = 0;
        file_.readLE(dbPos, sizeOfOffsets_, hdrCheck);
        (void)hdrCheck;

        const int chunkSzBytes = filtered ? std::max<int>(1, static_cast<int>(entrySize) - sizeOfOffsets_ - 4) : 0;
        auto readEntriesFromPos = [&](uint64_t ep, uint64_t startIdx, uint64_t count) {
            for (uint64_t i = 0; i < count; ++i) {
                Hdf5Chunk ch{};
                if (!file_.readLE(ep, sizeOfOffsets_, ch.fileOffset)) return;
                if (filtered) {
                    file_.readLE(ep, chunkSzBytes, ch.compressedSize);
                    uint64_t fm = 0;
                    file_.readLE(ep, 4, fm);
                    ch.filterMask = static_cast<uint32_t>(fm);
                } else {
                    ch.compressedSize = totalRawChunkBytes;
                }
                if (isValidAddr(ch.fileOffset)) {
                    ch.start = linearChunkToStarts(ds, startIdx + i);
                    chunks.push_back(ch);
                }
            }
        };

        if (!paged) {
            readEntriesFromPos(dbPos, 0, maxEntries);
        } else {
            const uint64_t nPages = (maxEntries + pageEntries - 1) / pageEntries;
            const uint64_t bitmapBytes = (nPages + 7) / 8;
            uint64_t pagePos = dbPos + bitmapBytes;
            const uint64_t perPagePayload = pageEntries * entrySize + 4; // +4 checksum per page
            for (uint64_t pg = 0; pg < nPages; ++pg) {
                const uint64_t cnt = std::min(pageEntries, maxEntries - pg * pageEntries);
                readEntriesFromPos(pagePos + pg * perPagePayload, pg * pageEntries, cnt);
            }
        }
        (void)outError;
        return true;
    }

    bool collectExtensibleArrayChunks(
        const DatasetVar& ds,
        uint64_t totalRawChunkBytes,
        std::vector<Hdf5Chunk>& chunks,
        std::string& outError
    ) const {
        if (!isValidAddr(ds.chunkIndexAddr)) return true;
        uint64_t pos = toFileOffset(ds.chunkIndexAddr);
        uint8_t sig[4]{};
        if (!file_.readAt(pos, sig, 4) || std::memcmp(sig, "EAHD", 4) != 0) return false;
        pos += 4;
        uint8_t ver = 0, clientId = 0, elemSize = 0, maxNelmbits = 0, idxBlkElms = 0, minDataPtrs = 0, minDataElms = 0, maxDblkElms = 0;
        if (!file_.readU8(pos, ver) || ver != 0 ||
            !file_.readU8(pos, clientId) ||
            !file_.readU8(pos, elemSize) ||
            !file_.readU8(pos, maxNelmbits) ||
            !file_.readU8(pos, idxBlkElms) ||
            !file_.readU8(pos, minDataPtrs) ||
            !file_.readU8(pos, minDataElms) ||
            !file_.readU8(pos, maxDblkElms)) return false;

        uint64_t numSuper = 0, sizeSuper = 0, numData = 0, sizeData = 0, maxIdxSet = 0, numElements = 0;
        if (!file_.readLE(pos, sizeOfLengths_, numSuper) ||
            !file_.readLE(pos, sizeOfLengths_, sizeSuper) ||
            !file_.readLE(pos, sizeOfLengths_, numData) ||
            !file_.readLE(pos, sizeOfLengths_, sizeData) ||
            !file_.readLE(pos, sizeOfLengths_, maxIdxSet) ||
            !file_.readLE(pos, sizeOfLengths_, numElements)) return false;
        (void)sizeSuper; (void)sizeData; (void)numElements;

        uint64_t idxBlkAddr = 0;
        if (!file_.readLE(pos, sizeOfOffsets_, idxBlkAddr) || !isValidAddr(idxBlkAddr)) return true;

        const bool filtered = (clientId == 1);
        const int chunkSzBytes = filtered ? std::max<int>(1, static_cast<int>(elemSize) - sizeOfOffsets_ - 4) : 0;
        const int blkOffBytes = std::max(1, (static_cast<int>(maxNelmbits) + 7) / 8);
        const uint64_t dblkPageElems = (maxDblkElms > 0 && maxDblkElms < 30) ? (1ULL << maxDblkElms) : (1ULL << 10);

        uint64_t ip = toFileOffset(idxBlkAddr);
        if (!file_.readAt(ip, sig, 4) || std::memcmp(sig, "EAIX", 4) != 0) return false;
        ip += 6 + static_cast<uint64_t>(sizeOfOffsets_); // sig + ver(1) + clientId(1) + hdrAddr

        auto pushEntry = [&](uint64_t& p, uint64_t idx) -> bool {
            Hdf5Chunk ch{};
            if (!file_.readLE(p, sizeOfOffsets_, ch.fileOffset)) return false;
            if (filtered) {
                file_.readLE(p, chunkSzBytes, ch.compressedSize);
                uint64_t fm = 0;
                file_.readLE(p, 4, fm);
                ch.filterMask = static_cast<uint32_t>(fm);
            } else {
                ch.compressedSize = totalRawChunkBytes;
            }
            if (isValidAddr(ch.fileOffset) && idx < maxIdxSet) {
                ch.start = linearChunkToStarts(ds, idx);
                chunks.push_back(ch);
            }
            return true;
        };

        auto readDataBlock = [&](uint64_t dblkAddr, uint64_t nelmts, uint64_t fallbackStartIdx) {
            if (!isValidAddr(dblkAddr) || nelmts == 0 || nelmts > 500000ULL) return;
            uint64_t dp = toFileOffset(dblkAddr);
            uint8_t dsig[4]{};
            if (!file_.readAt(dp, dsig, 4) || std::memcmp(dsig, "EADB", 4) != 0) return;
            dp += 6 + static_cast<uint64_t>(sizeOfOffsets_); // sig + ver(1) + clientId(1) + hdrAddr
            uint64_t blkOffset = fallbackStartIdx;
            if (!file_.readLE(dp, blkOffBytes, blkOffset)) return;

            if (nelmts <= dblkPageElems) {
                for (uint64_t e = 0; e < nelmts && (blkOffset + e) < maxIdxSet; ++e) {
                    if (!pushEntry(dp, blkOffset + e)) break;
                }
            } else {
                const uint64_t nPages = (nelmts + dblkPageElems - 1) / dblkPageElems;
                const uint64_t bitmapBytes = (nPages + 7) / 8;
                dp += 4; // EADB non-paged header ends with checksum before paged blocks
                uint64_t pagePos = dp + bitmapBytes;
                const uint64_t pageStride = dblkPageElems * elemSize + 4;
                for (uint64_t pg = 0; pg < nPages; ++pg) {
                    const uint64_t cnt = std::min(dblkPageElems, nelmts - pg * dblkPageElems);
                    uint64_t ep = pagePos + pg * pageStride;
                    for (uint64_t e = 0; e < cnt; ++e) {
                        const uint64_t idx = blkOffset + pg * dblkPageElems + e;
                        if (idx >= maxIdxSet) break;
                        if (!pushEntry(ep, idx)) break;
                    }
                }
            }
        };

        // 1. Direct elements inside Index Block EAIX
        uint64_t curLinearIdx = 0;
        for (uint8_t i = 0; i < idxBlkElms; ++i) {
            if (!pushEntry(ip, curLinearIdx++)) break;
        }
        if (maxIdxSet <= idxBlkElms) {
            (void)outError;
            return true;
        }

        // Compute number of data-block pointers stored in EAIX vs superblocks (HDF5 H5EA layout)
        const uint64_t minPtrs = std::max<uint64_t>(1, minDataPtrs);
        const uint64_t minElms = std::max<uint64_t>(1, minDataElms);
        uint32_t sblkIdx = 0;
        uint64_t nDblksInIblk = 0;
        while (sblkIdx < 60) {
            const uint64_t ndblks = 1ULL << (sblkIdx / 2u);
            if (ndblks >= minPtrs) break;
            nDblksInIblk += ndblks;
            ++sblkIdx;
        }
        const uint32_t firstSblkIdx = sblkIdx;

        // 2. Data block pointers inside Index Block EAIX
        for (uint32_t d = 0; d < nDblksInIblk && curLinearIdx < maxIdxSet; ++d) {
            // Find which conceptual tier this dblk belongs to
            uint32_t tier = 0;
            uint64_t acc = 0;
            while (tier < firstSblkIdx) {
                const uint64_t cnt = 1ULL << (tier / 2u);
                if (d < acc + cnt) break;
                acc += cnt;
                ++tier;
            }
            const uint64_t dblkElms = minElms << ((tier + 1u) / 2u);
            uint64_t dblkAddr = kInvalidAddr;
            if (!file_.readLE(ip, sizeOfOffsets_, dblkAddr)) break;
            if (isValidAddr(dblkAddr)) {
                readDataBlock(dblkAddr, dblkElms, curLinearIdx);
            }
            curLinearIdx += dblkElms;
        }

        // 3. Superblocks (EASB) referenced from Index Block EAIX
        const uint64_t maxSblks = std::min<uint64_t>(64ULL, numSuper + 4ULL);
        for (uint64_t sb = 0; sb < maxSblks && curLinearIdx < maxIdxSet; ++sb) {
            const uint32_t tier = firstSblkIdx + static_cast<uint32_t>(sb);
            const uint64_t ndblks = 1ULL << (tier / 2u);
            const uint64_t dblkElms = minElms << ((tier + 1u) / 2u);
            uint64_t sblkAddr = kInvalidAddr;
            if (!file_.readLE(ip, sizeOfOffsets_, sblkAddr)) break;
            if (isValidAddr(sblkAddr)) {
                uint64_t sp = toFileOffset(sblkAddr);
                uint8_t ssig[4]{};
                if (file_.readAt(sp, ssig, 4) && std::memcmp(ssig, "EASB", 4) == 0) {
                    sp += 6 + static_cast<uint64_t>(sizeOfOffsets_);
                    uint64_t sblkOffset = curLinearIdx;
                    if (file_.readLE(sp, blkOffBytes, sblkOffset)) {
                        const uint64_t nPages = (ndblks + 63ULL) / 64ULL; // superblock page bitmap if > 1024?
                        const uint64_t bitmapBytes = (ndblks > 64ULL) ? ((ndblks + 7ULL) / 8ULL) : 0ULL;
                        // Standard H5EA superblock page size is 1024 pointers; skip bitmap only if paged
                        (void)nPages; (void)bitmapBytes;
                        for (uint64_t d = 0; d < ndblks && (sblkOffset + d * dblkElms) < maxIdxSet; ++d) {
                            uint64_t dblkAddr = kInvalidAddr;
                            if (!file_.readLE(sp, sizeOfOffsets_, dblkAddr)) break;
                            if (isValidAddr(dblkAddr)) {
                                readDataBlock(dblkAddr, dblkElms, sblkOffset + d * dblkElms);
                            }
                        }
                    }
                }
            }
            curLinearIdx += ndblks * dblkElms;
        }
        (void)numData;
        (void)outError;
        return true;
    }

    static bool decodeChunkFilters(
        const std::vector<uint8_t>& src,
        std::vector<uint8_t>& dst,
        std::vector<uint8_t>& scratch,
        const std::vector<Hdf5Filter>& filters,
        uint32_t filterMask,
        uint64_t expectedUncompressedBytes,
        uint32_t defaultElemBytes,
        std::string& outError
    ) {
        dst = src;
        if (filters.empty()) return true;

        for (int idx = static_cast<int>(filters.size()) - 1; idx >= 0; --idx) {
            if (filterMask & (1u << static_cast<uint32_t>(idx))) continue;
            const auto& f = filters[static_cast<size_t>(idx)];
            if (f.id == 3) {
                // Fletcher32 checksum appends 4 trailing bytes
                if (dst.size() >= 4) dst.resize(dst.size() - 4);
            } else if (f.id == 1) {
                // zlib / Deflate (grow dynamically if uncompressed chunk exceeds initial estimate)
                size_t cap = std::max<size_t>(static_cast<size_t>(expectedUncompressedBytes) + 64u, dst.size() * 2u + 256u);
                if (cap > kMaxChunkBytes) cap = kMaxChunkBytes;
                scratch.resize(cap);
                z_stream strm{};
                strm.next_in = dst.data();
                strm.avail_in = static_cast<uInt>(dst.size());
                if (inflateInit(&strm) != Z_OK) {
                    outError = "zlib inflateInit failed while decoding SOFA chunk";
                    return false;
                }
                int rc = Z_OK;
                do {
                    if (strm.total_out >= scratch.size()) {
                        if (scratch.size() >= kMaxChunkBytes) {
                            inflateEnd(&strm);
                            outError = "zlib inflate output exceeded safe chunk limit";
                            return false;
                        }
                        scratch.resize(std::min<size_t>(kMaxChunkBytes, scratch.size() * 2u));
                    }
                    strm.next_out = scratch.data() + strm.total_out;
                    strm.avail_out = static_cast<uInt>(scratch.size() - strm.total_out);
                    rc = inflate(&strm, Z_NO_FLUSH);
                } while ((rc == Z_OK) || (rc == Z_BUF_ERROR && strm.avail_out == 0));
                const size_t outSz = strm.total_out;
                inflateEnd(&strm);
                if (rc != Z_STREAM_END && rc != Z_OK) {
                    outError = "zlib inflate failed while decoding SOFA chunk";
                    return false;
                }
                scratch.resize(outSz);
                dst.swap(scratch);
            } else if (f.id == 2) {
                // Reverse byte shuffle
                const uint32_t w = (f.shuffleWidth > 0) ? f.shuffleWidth : defaultElemBytes;
                if (w > 1 && dst.size() >= w) {
                    const size_t n = dst.size() / w;
                    scratch.resize(dst.size());
                    for (size_t e = 0; e < n; ++e) {
                        for (uint32_t b = 0; b < w; ++b) {
                            scratch[e * w + b] = dst[static_cast<size_t>(b) * n + e];
                        }
                    }
                    const size_t rem = dst.size() % w;
                    if (rem > 0) {
                        std::memcpy(scratch.data() + n * w, dst.data() + n * w, rem);
                    }
                    dst.swap(scratch);
                }
            } else {
                outError = "Unsupported HDF5 compression filter id " + std::to_string(f.id);
                return false;
            }
        }
        return true;
    }
};

// ============================================================================
// NetCDF-3 / 64-bit Offset / NetCDF-5 Reader (CDF\x01, CDF\x02, CDF\x05)
// ============================================================================

class NetCdf3Parser {
public:
    explicit NetCdf3Parser(const BinaryFileReader& file) : file_(file) {}

    bool parse(
        std::map<std::string, std::string>& globalStringAttrs,
        std::map<std::string, DatasetVar>& datasets,
        std::string& outError
    ) {
        uint8_t hdr[8]{};
        if (!file_.readAt(0, hdr, 8)) return false;
        const uint8_t ver = hdr[3];
        if (ver != 1 && ver != 2 && ver != 5) {
            outError = "Unsupported NetCDF classic version";
            return false;
        }
        is64Header_ = (ver == 5);
        is64Offsets_ = (ver == 2 || ver == 5);
        uint64_t pos = 4;

        uint64_t numRecs = 0;
        if (!readCount(pos, numRecs)) return false;

        // 1. Dimensions
        std::vector<std::pair<std::string, uint64_t>> dimsList;
        uint64_t tag = 0, count = 0;
        if (!file_.readBE(pos, 4, tag) || !readCount(pos, count)) return false;
        if (tag == 0x0000000AULL) { // NC_DIMENSION
            for (uint64_t i = 0; i < count; ++i) {
                std::string dname;
                uint64_t dlen = 0;
                if (!readNcString(pos, dname) || !readCount(pos, dlen)) return false;
                dimsList.emplace_back(std::move(dname), dlen == 0 ? std::max<uint64_t>(1, numRecs) : dlen);
            }
        }

        // 2. Global Attributes
        readNcAttrList(pos, globalStringAttrs);

        // 3. Variables
        if (!file_.readBE(pos, 4, tag) || !readCount(pos, count)) return false;
        if (tag != 0x0000000BULL) return true; // No variables

        uint64_t recordStride = 0;
        std::vector<DatasetVar*> recordVars;

        std::vector<DatasetVar> parsedVars(static_cast<size_t>(count));
        for (uint64_t i = 0; i < count; ++i) {
            DatasetVar& v = parsedVars[static_cast<size_t>(i)];
            if (!readNcString(pos, v.name)) return false;
            uint64_t nVarDims = 0;
            if (!readCount(pos, nVarDims)) return false;
            v.ndims = std::max<int32_t>(1, std::min<int32_t>(4, static_cast<int32_t>(nVarDims)));
            v.dims = {1, 1, 1, 1};
            bool isRecordVar = false;
            for (uint64_t d = 0; d < nVarDims; ++d) {
                uint64_t dimId = 0;
                if (!readCount(pos, dimId)) return false;
                if (dimId < dimsList.size() && d < 4) {
                    v.dims[static_cast<size_t>(d)] = dimsList[static_cast<size_t>(dimId)].second;
                    if (d == 0 && dimsList[static_cast<size_t>(dimId)].second == 0) {
                        isRecordVar = true;
                    }
                }
            }
            readNcAttrList(pos, v.stringAttrs);

            uint64_t ncType = 0, vsize = 0, beginOff = 0;
            if (!file_.readBE(pos, 4, ncType) ||
                !readCount(pos, vsize) ||
                !file_.readBE(pos, is64Offsets_ ? 8 : 4, beginOff)) {
                return false;
            }
            v.dt.bigEndian = true;
            switch (ncType) {
            case 2: v.dt.isString = true; v.dt.size = 1; break;
            case 3: v.dt.kind = NumericKind::Int16; v.dt.isSigned = true; v.dt.size = 2; break;
            case 4: v.dt.kind = NumericKind::Int32; v.dt.isSigned = true; v.dt.size = 4; break;
            case 5: v.dt.kind = NumericKind::Float32; v.dt.isSigned = true; v.dt.size = 4; break;
            case 6: v.dt.kind = NumericKind::Float64; v.dt.isSigned = true; v.dt.size = 8; break;
            default: v.dt.kind = NumericKind::Float32; v.dt.isSigned = true; v.dt.size = 4; break;
            }
            v.contiguousOffset = beginOff;
            v.contiguousSize = vsize;
            v.storage = isRecordVar ? DatasetVar::Storage::NetCdf3Record : DatasetVar::Storage::NetCdf3Contiguous;
            if (isRecordVar) {
                recordStride += ((vsize + 3ULL) & ~3ULL);
                recordVars.push_back(&v);
            }
        }
        for (auto& v : parsedVars) {
            v.netcdfRecordStride = recordStride;
            datasets[v.name] = std::move(v);
        }
        return true;
    }

    bool readDatasetRows(
        const DatasetVar& ds,
        const std::vector<int32_t>& selectedRows,
        int32_t innerSliceOffset,
        int32_t innerSliceCount,
        std::vector<float>& outValues,
        std::string& outError
    ) const {
        if (ds.ndims <= 0 || ds.dt.size == 0) return false;
        const uint64_t totalRows = ds.dims[0];
        uint64_t colsPerRow = 1;
        for (int i = 1; i < ds.ndims; ++i) colsPerRow *= ds.dims[i];
        const uint64_t sliceOff = static_cast<uint64_t>(std::max<int32_t>(0, innerSliceOffset));
        const uint64_t sliceCnt = (innerSliceCount < 0)
            ? (colsPerRow > sliceOff ? colsPerRow - sliceOff : 0)
            : std::min<uint64_t>(static_cast<uint64_t>(innerSliceCount),
                                 colsPerRow > sliceOff ? colsPerRow - sliceOff : 0);
        if (totalRows == 0 || sliceCnt == 0) return false;

        const size_t numOutRows = selectedRows.empty() ? static_cast<size_t>(totalRows) : selectedRows.size();
        outValues.assign(numOutRows * static_cast<size_t>(sliceCnt), 0.0f);

        const uint64_t elemBytes = ds.dt.size;
        const uint64_t rowStrideBytes = (ds.storage == DatasetVar::Storage::NetCdf3Record && ds.netcdfRecordStride > 0)
            ? ds.netcdfRecordStride
            : (colsPerRow * elemBytes);
        std::vector<uint8_t> rowBuf(static_cast<size_t>(sliceCnt * elemBytes));

        for (size_t i = 0; i < numOutRows; ++i) {
            const uint64_t r = selectedRows.empty() ? static_cast<uint64_t>(i) : static_cast<uint64_t>(selectedRows[i]);
            if (r >= totalRows) continue;
            const uint64_t off = ds.contiguousOffset + r * rowStrideBytes + sliceOff * elemBytes;
            if (!file_.readAt(off, rowBuf.data(), rowBuf.size())) {
                outError = "Unexpected EOF in NetCDF-3 dataset " + ds.name;
                return false;
            }
            for (uint64_t c = 0; c < sliceCnt; ++c) {
                outValues[i * sliceCnt + c] = unpackNumeric(rowBuf.data() + c * elemBytes, ds.dt);
            }
        }
        return true;
    }

private:
    const BinaryFileReader& file_;
    bool is64Header_ = false;
    bool is64Offsets_ = false;

    bool readCount(uint64_t& pos, uint64_t& out) const {
        return file_.readBE(pos, is64Header_ ? 8 : 4, out);
    }

    bool readNcString(uint64_t& pos, std::string& out) const {
        uint64_t len = 0;
        if (!readCount(pos, len) || len > 65536) return false;
        std::vector<char> buf(static_cast<size_t>(len));
        if (len > 0 && !file_.readAt(pos, buf.data(), buf.size())) return false;
        pos += (len + 3ULL) & ~3ULL;
        out = trimString(buf.data(), buf.size());
        return true;
    }

    void readNcAttrList(uint64_t& pos, std::map<std::string, std::string>& outStrAttrs) const {
        uint64_t tag = 0, count = 0;
        if (!file_.readBE(pos, 4, tag) || !readCount(pos, count)) return;
        if (tag != 0x0000000CULL) return;
        for (uint64_t i = 0; i < count; ++i) {
            std::string name;
            uint64_t ncType = 0, nelems = 0;
            if (!readNcString(pos, name) || !file_.readBE(pos, 4, ncType) || !readCount(pos, nelems)) return;
            uint64_t elemSz = 4;
            if (ncType == 1 || ncType == 2 || ncType == 7) elemSz = 1;
            else if (ncType == 3) elemSz = 2;
            else if (ncType == 6) elemSz = 8;
            const uint64_t rawBytes = nelems * elemSz;
            const uint64_t paddedBytes = (rawBytes + 3ULL) & ~3ULL;
            if (ncType == 2 && rawBytes <= 4096) {
                std::vector<char> sbuf(static_cast<size_t>(rawBytes));
                if (file_.readAt(pos, sbuf.data(), sbuf.size())) {
                    outStrAttrs[name] = trimString(sbuf.data(), sbuf.size());
                }
            }
            pos += paddedBytes;
        }
    }
};

// ============================================================================
// Geometry Conversion & Stratified Equal-Area Spherical Thinning
// ============================================================================

inline void convertPositionTripleToDeg(
    float p0, float p1, float p2,
    const std::string& typeStr,
    const std::string& unitsStr,
    float& outAziDeg,
    float& outElevDeg
) {
    const std::string t = toLowerAscii(typeStr);
    const std::string u = toLowerAscii(unitsStr);
    if (t.find("cartesian") != std::string::npos) {
        const float horiz = std::hypot(p0, p1);
        outAziDeg = wrapDeg(std::atan2(p1, p0) * kRadToDeg);
        outElevDeg = clampf(std::atan2(p2, horiz) * kRadToDeg, -90.0f, 90.0f);
    } else {
        const bool isRad = (u.find("rad") != std::string::npos);
        const float az = isRad ? (p0 * kRadToDeg) : p0;
        const float el = isRad ? (p1 * kRadToDeg) : p1;
        outAziDeg = wrapDeg(az);
        outElevDeg = clampf(el, -90.0f, 90.0f);
    }
}

std::vector<int32_t> selectStratifiedMeasurements(
    const std::vector<float>& allDirsDeg,
    int32_t totalM,
    int32_t maxKeep
) {
    std::vector<int32_t> result;
    if (totalM <= 0) return result;
    if (totalM <= maxKeep) {
        result.reserve(static_cast<size_t>(totalM));
        for (int32_t m = 0; m < totalM; ++m) result.push_back(m);
        return result;
    }

    // Equal-area spherical binning (36 sin(el) bands x proportional azimuth bins -> ~2000 buckets)
    constexpr int32_t kElBands = 36;
    constexpr int32_t kAzMaxBands = 72;
    struct Candidate {
        int32_t idx = -1;
        float score = -1e9f;
    };
    std::vector<Candidate> buckets(static_cast<size_t>(kElBands * kAzMaxBands));
    std::vector<bool> picked(static_cast<size_t>(totalM), false);

    for (int32_t m = 0; m < totalM; ++m) {
        const float az = allDirsDeg[static_cast<size_t>(m) * 2u + 0u];
        const float el = allDirsDeg[static_cast<size_t>(m) * 2u + 1u];
        if (!std::isfinite(az) || !std::isfinite(el)) continue;

        const float sinEl = std::sin(clampf(el, -90.0f, 90.0f) * (kPi / 180.0f));
        const int32_t elBin = std::max(0, std::min(kElBands - 1,
            static_cast<int32_t>(std::floor(((sinEl + 1.0f) * 0.5f) * kElBands))));
        const float cosEl = std::max(0.15f, std::cos(el * (kPi / 180.0f)));
        const int32_t azCount = std::max(1, static_cast<int32_t>(std::lround(kAzMaxBands * cosEl)));
        const int32_t azBin = std::max(0, std::min(azCount - 1,
            static_cast<int32_t>(std::floor(((wrapDeg(az) + 180.0f) / 360.0f) * azCount))));

        const float binCenterAz = -180.0f + ((azBin + 0.5f) / azCount) * 360.0f;
        const float binCenterSin = -1.0f + ((elBin + 0.5f) / kElBands) * 2.0f;
        const float binCenterEl = std::asin(clampf(binCenterSin, -1.0f, 1.0f)) * kRadToDeg;
        const float distPenalty = std::hypot(wrapDeg(az - binCenterAz), el - binCenterEl);

        // Slight preference for horizon & exact cardinal directions
        float cardinalBonus = (std::fabs(el) < 0.25f) ? 2.0f : 0.0f;
        if (std::fabs(az) < 0.25f && std::fabs(el) < 0.25f) cardinalBonus += 10.0f;
        const float score = cardinalBonus - distPenalty;

        const size_t cell = static_cast<size_t>(elBin * kAzMaxBands + azBin);
        if (buckets[cell].idx < 0 || score > buckets[cell].score) {
            buckets[cell].idx = m;
            buckets[cell].score = score;
        }
    }

    result.reserve(static_cast<size_t>(maxKeep));
    for (const auto& c : buckets) {
        if (c.idx >= 0 && !picked[static_cast<size_t>(c.idx)]) {
            picked[static_cast<size_t>(c.idx)] = true;
            result.push_back(c.idx);
            if (static_cast<int32_t>(result.size()) >= maxKeep) break;
        }
    }

    // If source dataset is a 2D horizontal ring (only 1 elevation band populated), top up evenly up to maxKeep
    if (static_cast<int32_t>(result.size()) < maxKeep) {
        const int32_t needed = maxKeep - static_cast<int32_t>(result.size());
        const double step = static_cast<double>(totalM) / static_cast<double>(needed + 1);
        for (int32_t k = 1; k <= needed && static_cast<int32_t>(result.size()) < maxKeep; ++k) {
            const int32_t m = std::min(totalM - 1, static_cast<int32_t>(std::floor(k * step)));
            if (!picked[static_cast<size_t>(m)]) {
                picked[static_cast<size_t>(m)] = true;
                result.push_back(m);
            }
        }
    }

    std::sort(result.begin(), result.end());
    return result;
}

// Convert complex TF spectrum [Re, Im] (size nFreqs) -> causal time-domain FIR (size outIrLen)
void convertTfSpectrumToFir(
    const float* realBins,
    const float* imagBins,
    int32_t nFreqs,
    float* outIr,
    int32_t outIrLen
) {
    if (!realBins || !imagBins || nFreqs < 2 || !outIr || outIrLen <= 0) return;
    int32_t fftSz = 256;
    while (fftSz < (nFreqs - 1) * 2 && fftSz < 16384) {
        fftSz *= 2;
    }
    const int32_t nHalf = fftSz / 2 + 1;
    std::vector<kiss_fft_cpx> spec(static_cast<size_t>(nHalf));
    for (int32_t k = 0; k < nHalf; ++k) {
        if (k < nFreqs) {
            spec[k].r = std::isfinite(realBins[k]) ? realBins[k] : 0.0f;
            spec[k].i = std::isfinite(imagBins[k]) ? imagBins[k] : 0.0f;
        } else {
            spec[k].r = 0.0f;
            spec[k].i = 0.0f;
        }
    }
    spec[0].i = 0.0f;
    spec[nHalf - 1].i = 0.0f;

    std::vector<float> td(static_cast<size_t>(fftSz), 0.0f);
    kiss_fftr_cfg cfg = kiss_fftr_alloc(fftSz, 1, nullptr, nullptr);
    if (!cfg) return;
    kiss_fftri(cfg, spec.data(), td.data());
    std::free(cfg);

    const float invN = 1.0f / static_cast<float>(fftSz);
    for (float& v : td) v *= invN;

    // Circularly locate peak/onset so linear-phase or zero-phase TF becomes causal FIR
    int32_t peakIdx = 0;
    float peakVal = 0.0f;
    for (int32_t i = 0; i < fftSz; ++i) {
        const float av = std::fabs(td[i]);
        if (av > peakVal) {
            peakVal = av;
            peakIdx = i;
        }
    }
    int32_t startIdx = 0;
    if (peakIdx > fftSz / 2) {
        // Linear/zero-phase wrapped around end of buffer -> shift pre-ringing to small positive delay
        startIdx = (peakIdx - std::min(32, outIrLen / 8) + fftSz) % fftSz;
    }
    const int32_t copyLen = std::min(outIrLen, fftSz);
    std::fill(outIr, outIr + outIrLen, 0.0f);
    for (int32_t i = 0; i < copyLen; ++i) {
        outIr[i] = td[(startIdx + i) % fftSz];
    }
    const int32_t fadeLen = std::min(16, copyLen / 4);
    for (int32_t f = 0; f < fadeLen; ++f) {
        const float w = 0.5f * (1.0f + std::cos(kPi * static_cast<float>(f + 1) / static_cast<float>(fadeLen)));
        outIr[copyLen - fadeLen + f] *= w;
    }
}

std::string findAttrCaseInsensitive(const std::map<std::string, std::string>& m, const char* key) {
    const std::string target = toLowerAscii(key);
    for (const auto& kv : m) {
        if (toLowerAscii(kv.first) == target) return kv.second;
    }
    return {};
}

const DatasetVar* findVarCaseInsensitive(const std::map<std::string, DatasetVar>& vars, const char* key) {
    const std::string target = toLowerAscii(key);
    for (const auto& kv : vars) {
        if (toLowerAscii(kv.first) == target) return &kv.second;
    }
    return nullptr;
}

} // namespace

// ============================================================================
// Unified Streaming Entry Point
// ============================================================================

CinencciSofaData loadSofaFileStreaming(const std::string& path) {
    CinencciSofaData result{};
    if (path.empty()) {
        result.errorMessage = "Empty SOFA file path";
        return result;
    }

    BinaryFileReader file;
    if (!file.open(path)) {
        result.errorMessage = "Unable to open SOFA file";
        return result;
    }

    if (file.size() < 64) {
        result.errorMessage = "SOFA file is too small to be valid";
        return result;
    }

    // Detect container format: NetCDF-3 ("CDF\x01/2/5") or HDF5 (\x89HDF\r\n\x1a\n at 0 or power-of-2 userblock)
    uint8_t magic[8]{};
    if (!file.readAt(0, magic, 8)) {
        result.errorMessage = "Failed to read SOFA file header";
        return result;
    }

    const bool isNetCdf3 = (magic[0] == 'C' && magic[1] == 'D' && magic[2] == 'F' &&
                            (magic[3] == 1 || magic[3] == 2 || magic[3] == 5));

    uint64_t hdfSigOffset = kInvalidAddr;
    if (!isNetCdf3) {
        static constexpr uint8_t kHdf5Sig[8] = {0x89, 'H', 'D', 'F', '\r', '\n', 0x1A, '\n'};
        if (std::memcmp(magic, kHdf5Sig, 8) == 0) {
            hdfSigOffset = 0;
        } else {
            for (uint64_t off = 512; off <= 1048576ULL && off + 8 <= file.size(); off *= 2ULL) {
                uint8_t probe[8]{};
                if (file.readAt(off, probe, 8) && std::memcmp(probe, kHdf5Sig, 8) == 0) {
                    hdfSigOffset = off;
                    break;
                }
            }
        }
    }

    if (!isNetCdf3 && hdfSigOffset == kInvalidAddr) {
        result.errorMessage = "Unrecognized file header (expected NetCDF-4/HDF5 or NetCDF-3 SOFA)";
        return result;
    }

    std::map<std::string, std::string> globalAttrs;
    std::map<std::string, DatasetVar> datasets;
    std::string parseErr;

    std::unique_ptr<Hdf5Parser> hdf5;
    std::unique_ptr<NetCdf3Parser> nc3;

    if (isNetCdf3) {
        nc3 = std::make_unique<NetCdf3Parser>(file);
        if (!nc3->parse(globalAttrs, datasets, parseErr)) {
            result.errorMessage = parseErr.empty() ? "Failed to parse NetCDF-3 SOFA container" : parseErr;
            return result;
        }
    } else {
        hdf5 = std::make_unique<Hdf5Parser>(file, hdfSigOffset);
        if (!hdf5->parse(globalAttrs, datasets, parseErr)) {
            result.errorMessage = parseErr.empty() ? "Failed to parse HDF5 SOFA container" : parseErr;
            return result;
        }
    }

    auto readVarRows = [&](
        const DatasetVar& ds,
        const std::vector<int32_t>& rows,
        int32_t colOff,
        int32_t colCnt,
        std::vector<float>& out,
        std::string& err
    ) -> bool {
        return isNetCdf3
            ? nc3->readDatasetRows(ds, rows, colOff, colCnt, out, err)
            : hdf5->readDatasetRows(ds, rows, colOff, colCnt, out, err);
    };

    // Extract global SOFA metadata
    result.title = findAttrCaseInsensitive(globalAttrs, "Title");
    result.databaseName = findAttrCaseInsensitive(globalAttrs, "DatabaseName");
    result.dataType = findAttrCaseInsensitive(globalAttrs, "DataType");
    result.conventions = findAttrCaseInsensitive(globalAttrs, "SOFAConventions");

    const DatasetVar* irVar = findVarCaseInsensitive(datasets, "Data.IR");
    const DatasetVar* realVar = findVarCaseInsensitive(datasets, "Data.Real");
    const DatasetVar* imagVar = findVarCaseInsensitive(datasets, "Data.Imag");
    const DatasetVar* srcPosVar = findVarCaseInsensitive(datasets, "SourcePosition");
    const DatasetVar* lstPosVar = findVarCaseInsensitive(datasets, "ListenerPosition");
    const DatasetVar* fsVar = findVarCaseInsensitive(datasets, "Data.SamplingRate");

    const bool hasIr = (irVar != nullptr && irVar->ndims >= 2);
    const bool hasTf = (!hasIr && realVar != nullptr && imagVar != nullptr && realVar->ndims >= 2);

    if (!hasIr && !hasTf) {
        result.errorMessage = "SOFA file contains neither Data.IR nor TF (Data.Real/Data.Imag) dataset";
        return result;
    }

    const DatasetVar* primaryData = hasIr ? irVar : realVar;
    result.isFrequencyDomain = hasTf;

    // Interpret Data shape: (M, R, N) or (M, N) -> R=1
    int32_t M = static_cast<int32_t>(std::min<uint64_t>(primaryData->dims[0], 50000000ULL));
    int32_t R = (primaryData->ndims >= 3) ? static_cast<int32_t>(primaryData->dims[1]) : 1;
    int32_t N = (primaryData->ndims >= 3) ? static_cast<int32_t>(primaryData->dims[2]) : static_cast<int32_t>(primaryData->dims[1]);

    if (M <= 0 || R <= 0 || N <= 0) {
        result.errorMessage = "Invalid SOFA IR dimensions";
        return result;
    }

    // Parse Data.SamplingRate (default 48000 Hz if omitted, convert kHz -> Hz if Units contains "kHz")
    int32_t sampleRate = 48000;
    if (fsVar != nullptr) {
        std::vector<float> fsVals;
        std::string fsErr;
        std::vector<int32_t> firstRow{0};
        if (readVarRows(*fsVar, firstRow, 0, 1, fsVals, fsErr) && !fsVals.empty() &&
            std::isfinite(fsVals[0]) && fsVals[0] > 0.0f) {
            float fsVal = fsVals[0];
            const std::string fsUnits = toLowerAscii(findAttrCaseInsensitive(fsVar->stringAttrs, "Units"));
            if (fsUnits.find("khz") != std::string::npos && fsVal < 1000.0f) {
                fsVal *= 1000.0f;
            }
            sampleRate = std::max(8000, std::min(768000, static_cast<int32_t>(std::lround(fsVal))));
        }
    }
    result.sampleRate = sampleRate;
    result.originalNumMeasurements = M;
    result.originalIrLength = N;

    // Read SourcePosition and ListenerPosition (lightweight, supports up to hundreds of thousands of dirs cleanly)
    std::vector<float> srcPosAll;
    std::string posErr;
    if (srcPosVar != nullptr) {
        readVarRows(*srcPosVar, {}, 0, -1, srcPosAll, posErr);
    }
    std::vector<float> lstPosAll;
    if (lstPosVar != nullptr) {
        readVarRows(*lstPosVar, {}, 0, -1, lstPosAll, posErr);
    }

    auto buildDirectionsForPosVar = [](
        const DatasetVar* var,
        const std::vector<float>& vals,
        int32_t targetM,
        float& outSpread
    ) -> std::vector<float> {
        std::vector<float> dirs(static_cast<size_t>(targetM) * 2u, 0.0f);
        if (!var || vals.empty()) {
            outSpread = 0.0f;
            return dirs;
        }
        const int32_t rows = static_cast<int32_t>(var->dims[0]);
        const int32_t cols = static_cast<int32_t>(vals.size() / static_cast<size_t>(std::max(1, rows)));
        const std::string typeStr = findAttrCaseInsensitive(var->stringAttrs, "Type");
        const std::string unitsStr = findAttrCaseInsensitive(var->stringAttrs, "Units");

        float minAz = 180.0f, maxAz = -180.0f, minEl = 90.0f, maxEl = -90.0f;
        for (int32_t m = 0; m < targetM; ++m) {
            const int32_t rowIdx = (rows == 1) ? 0 : (m % rows);
            const float p0 = (cols >= 1) ? vals[static_cast<size_t>(rowIdx) * cols + 0] : 0.0f;
            const float p1 = (cols >= 2) ? vals[static_cast<size_t>(rowIdx) * cols + 1] : 0.0f;
            const float p2 = (cols >= 3) ? vals[static_cast<size_t>(rowIdx) * cols + 2] : 1.0f;
            float az = 0.0f, el = 0.0f;
            convertPositionTripleToDeg(p0, p1, p2, typeStr, unitsStr, az, el);
            dirs[static_cast<size_t>(m) * 2u + 0u] = az;
            dirs[static_cast<size_t>(m) * 2u + 1u] = el;
            minAz = std::min(minAz, az);
            maxAz = std::max(maxAz, az);
            minEl = std::min(minEl, el);
            maxEl = std::max(maxEl, el);
        }
        outSpread = (maxAz - minAz) + (maxEl - minEl);
        return dirs;
    };

    float srcSpread = 0.0f, lstSpread = 0.0f;
    std::vector<float> srcDirsDeg = buildDirectionsForPosVar(srcPosVar, srcPosAll, M, srcSpread);
    std::vector<float> lstDirsDeg = buildDirectionsForPosVar(lstPosVar, lstPosAll, M, lstSpread);

    // For SourceDirectivity SOFAs (e.g. Genelec 8030C), SourcePosition is fixed [1,3] while ListenerPosition [M,3] orbits!
    const bool useListenerAsGrid =
        (srcSpread < 0.05f && lstSpread >= 0.05f) ||
        (srcPosVar != nullptr && srcPosVar->dims[0] == 1 && lstPosVar != nullptr && lstPosVar->dims[0] == static_cast<uint64_t>(M));
    const std::vector<float>& chosenGridDirs = useListenerAsGrid ? lstDirsDeg : srcDirsDeg;

    // Stratified thinning to <= kMaxLoadedDirs BEFORE allocating IR memory
    const std::vector<int32_t> selectedRows = selectStratifiedMeasurements(
        chosenGridDirs,
        M,
        CinencciSofaData::kMaxLoadedDirs
    );
    const int32_t loadedM = static_cast<int32_t>(selectedRows.size());
    if (loadedM <= 0) {
        result.errorMessage = "No valid spatial measurement directions in SOFA file";
        return result;
    }

    result.wasSpatiallyThinned = (loadedM < M);
    result.loadedNumMeasurements = loadedM;
    result.numReceivers = (R == 1) ? 1 : 2;
    result.isDirectivityOnly = (R == 1);

    result.dirsDeg.resize(static_cast<size_t>(loadedM) * 2u);
    for (int32_t i = 0; i < loadedM; ++i) {
        const int32_t origM = selectedRows[static_cast<size_t>(i)];
        result.dirsDeg[static_cast<size_t>(i) * 2u + 0u] = chosenGridDirs[static_cast<size_t>(origM) * 2u + 0u];
        result.dirsDeg[static_cast<size_t>(i) * 2u + 1u] = chosenGridDirs[static_cast<size_t>(origM) * 2u + 1u];
    }

    const int32_t outR = result.numReceivers;

    if (hasIr) {
        const int32_t targetLen = std::min(N, CinencciSofaData::kMaxLoadedIrLen);
        int32_t onsetOffset = 0;

        // If N > kMaxLoadedIrLen, probe up to 16 evenly spaced rows per receiver to find common acoustic onset
        if (N > CinencciSofaData::kMaxLoadedIrLen) {
            std::vector<int32_t> probeRows;
            const int32_t nProbe = std::min(16, loadedM);
            for (int32_t p = 0; p < nProbe; ++p) {
                const int32_t slot = (p * loadedM) / nProbe;
                probeRows.push_back(selectedRows[static_cast<size_t>(slot)]);
            }
            const int32_t maxSearchSamples = std::min(N, 131072);
            const int32_t stepWindow = 65536;
            int32_t minOnset = N;
            for (int32_t winStart = 0; winStart < maxSearchSamples && minOnset == N; winStart += stepWindow) {
                const int32_t winLen = std::min(stepWindow, maxSearchSamples - winStart);
                for (int32_t r = 0; r < outR; ++r) {
                    std::vector<float> probeData;
                    std::string probeErr;
                    if (readVarRows(*irVar, probeRows, r * N + winStart, winLen, probeData, probeErr) && !probeData.empty()) {
                        float maxAbs = 0.0f;
                        for (float v : probeData) {
                            if (std::isfinite(v)) maxAbs = std::max(maxAbs, std::fabs(v));
                        }
                        const float thresh = maxAbs * 0.015f;
                        if (thresh > 1e-8f) {
                            for (size_t pr = 0; pr < probeRows.size(); ++pr) {
                                const size_t base = pr * static_cast<size_t>(winLen);
                                for (int32_t n = 0; n < winLen && base + static_cast<size_t>(n) < probeData.size(); ++n) {
                                    if (std::fabs(probeData[base + static_cast<size_t>(n)]) >= thresh) {
                                        minOnset = std::min(minOnset, winStart + n);
                                        break;
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (minOnset < N && minOnset > 24) {
                onsetOffset = std::min(N - targetLen, std::max(0, minOnset - 24));
            }
        }

        result.onsetTrimOffsetSamples = onsetOffset;
        result.wasWindowTrimmed = (N > targetLen);
        result.loadedIrLength = targetLen;
        result.irData.assign(static_cast<size_t>(loadedM) * outR * targetLen, 0.0f);

        // Stream selected rows per receiver slice to avoid decompressing unused trailing samples when chunked on N
        for (int32_t r = 0; r < outR; ++r) {
            std::vector<float> sliceVals;
            std::string irErr;
            const int32_t sliceStart = r * N + onsetOffset;
            if (!readVarRows(*irVar, selectedRows, sliceStart, targetLen, sliceVals, irErr)) {
                result.errorMessage = irErr.empty() ? "Failed reading SOFA Data.IR" : irErr;
                return result;
            }
            for (int32_t i = 0; i < loadedM; ++i) {
                float* dst = &result.irData[(static_cast<size_t>(i) * outR + r) * targetLen];
                const float* src = &sliceVals[static_cast<size_t>(i) * targetLen];
                for (int32_t n = 0; n < targetLen; ++n) {
                    dst[n] = std::isfinite(src[n]) ? src[n] : 0.0f;
                }
                if (result.wasWindowTrimmed) {
                    const int32_t fadeLen = std::min(16, targetLen / 4);
                    for (int32_t f = 0; f < fadeLen; ++f) {
                        const float w = 0.5f * (1.0f + std::cos(kPi * static_cast<float>(f + 1) / static_cast<float>(fadeLen)));
                        dst[targetLen - fadeLen + f] *= w;
                    }
                }
            }
        }
    } else {
        // Frequency-domain TF (Data.Real + Data.Imag) -> FIR conversion
        const int32_t targetLen = std::min<int32_t>(CinencciSofaData::kMaxLoadedIrLen, std::max<int32_t>(256, N * 2));
        result.loadedIrLength = targetLen;
        result.wasWindowTrimmed = ((N - 1) * 2 > targetLen);
        result.irData.assign(static_cast<size_t>(loadedM) * outR * targetLen, 0.0f);

        for (int32_t r = 0; r < outR; ++r) {
            std::vector<float> reVals, imVals;
            std::string tfErr;
            if (!readVarRows(*realVar, selectedRows, r * N, N, reVals, tfErr) ||
                !readVarRows(*imagVar, selectedRows, r * N, N, imVals, tfErr)) {
                result.errorMessage = tfErr.empty() ? "Failed reading TF SOFA Data.Real/Data.Imag" : tfErr;
                return result;
            }
            for (int32_t i = 0; i < loadedM; ++i) {
                convertTfSpectrumToFir(
                    &reVals[static_cast<size_t>(i) * N],
                    &imVals[static_cast<size_t>(i) * N],
                    N,
                    &result.irData[(static_cast<size_t>(i) * outR + r) * targetLen],
                    targetLen
                );
            }
        }
    }

    // Gentle gain safety check: guard against > +20dB uncalibrated raw acoustic SPL units
    float maxPeak = 0.0f;
    for (float v : result.irData) {
        maxPeak = std::max(maxPeak, std::fabs(v));
    }
    if (maxPeak < 1e-8f) {
        result.errorMessage = "SOFA dataset contains only silent/zero impulse responses";
        return result;
    }
    if (result.isDirectivityOnly || maxPeak > 4.0f) {
        const float scale = (result.isDirectivityOnly ? 1.0f : 2.0f) / maxPeak;
        for (float& v : result.irData) v *= scale;
    }

    // Build honest informational warning if thinned, directivity-mode, or TF-converted
    std::string warn;
    if (result.isDirectivityOnly) {
        warn = "SourceDirectivity (R=1) detected — loudspeaker radiation cascaded with built-in binaural KEMAR.";
    }
    if (result.wasSpatiallyThinned) {
        if (!warn.empty()) warn += " ";
        warn += "Stratified sphere thinned from " + std::to_string(M) + " to " +
                std::to_string(loadedM) + " directions.";
    }
    if (result.isFrequencyDomain) {
        if (!warn.empty()) warn += " ";
        warn += "Converted TF spectrum (" + std::to_string(N) + " bins) to causal FIR.";
    }
    result.warningMessage = warn;
    result.valid = true;
    return result;
}

} // namespace cinencci
