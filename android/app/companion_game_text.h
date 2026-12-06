// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later
#pragma once

#include <array>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <span>
#include <string>
#include <string_view>
#include <utility>
#include <vector>

namespace Gr2Port::CompanionText {

// PS4 console language IDs. Missing game translations fall back per key, not per file.
constexpr std::array<std::string_view, 3> Suffixes(int language) {
    switch (language) {
    case 0: return {"JP", "EN"};
    case 2: return {"FR", "EN"};
    case 3: return {"ES", "EN"};
    case 4: return {"DE", "EN"};
    case 5: return {"IT", "EN"};
    case 6: return {"NL", "EN"};
    case 7: return {"PT", "EN"};
    case 8: return {"RU", "EN"};
    case 9: return {"KR", "EN"};
    case 10: return {"CT", "EN"};
    case 11: return {"CS", "EN"};
    case 16: return {"PL", "EN"};
    case 17: return {"BP", "PT", "EN"};
    case 18: return {"UK", "EN"};
    case 20: return {"MX", "ES", "EN"};
    case 22: return {"CA", "FR", "EN"};
    default: return {"EN"};
    }
}

using Bytes = std::vector<std::uint8_t>;

inline std::uint32_t ReadWord(std::span<const std::uint8_t> bytes, std::size_t offset) {
    return std::uint32_t(bytes[offset]) | (std::uint32_t(bytes[offset + 1]) << 8) |
           (std::uint32_t(bytes[offset + 2]) << 16) | (std::uint32_t(bytes[offset + 3]) << 24);
}

inline std::string_view TxbValue(std::span<const std::uint8_t> bytes, std::uint32_t hash) {
    if (bytes.size() < 40 || std::memcmp(bytes.data(), "txbL", 4) != 0) {
        return {};
    }
    const std::size_t count = ReadWord(bytes, 12);
    if (count > (bytes.size() - 40) / 8) {
        return {};
    }
    const std::size_t base = 40 + count * 8;
    for (std::size_t i = 0; i < count; ++i) {
        if (ReadWord(bytes, 40 + i * 4) != hash) {
            continue;
        }
        const std::size_t offset = ReadWord(bytes, 40 + count * 4 + i * 4);
        if (offset > bytes.size() - base || bytes.size() - base - offset < 28) {
            return {};
        }
        const std::size_t record = base + offset;
        const std::size_t length = ReadWord(bytes, record) & 0xffffu;
        if (length > bytes.size() - record - 28) {
            return {};
        }
        return {reinterpret_cast<const char*>(bytes.data() + record + 28), length};
    }
    return {};
}

constexpr std::uint32_t Hash(std::string_view key) {
    std::uint32_t hash = 2166136261u;
    for (unsigned char c : key) {
        hash = (hash ^ c) * 16777619u;
    }
    return hash;
}

class GameTable {
public:
    template <typename Loader>
    GameTable(std::string_view family, int language, Loader loader) {
        const auto suffixes = Suffixes(language);
        for (std::size_t i = 0; i < suffixes.size() && !suffixes[i].empty(); ++i) {
            auto path = std::string{"txb/"} + std::string(family) + "_";
            path.append(suffixes[i]).append(".txb");
            if (auto bytes = loader(path)) {
                tables[i] = std::move(*bytes);
            }
        }
    }

    std::string Text(std::string_view key) const {
        const auto hash = Hash(key);
        for (const auto& table : tables) {
            if (const auto value = TxbValue(table, hash); !value.empty()) {
                return std::string(value);
            }
        }
        return {};
    }

private:
    std::array<Bytes, 3> tables;
};

} // namespace Gr2Port::CompanionText
