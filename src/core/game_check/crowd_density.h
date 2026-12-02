// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include <algorithm>
#include <array>
#include <charconv>
#include <cstddef>
#include <cstdint>
#include <iterator>
#include <span>
#include <string_view>
#include <pugixml.hpp>

namespace Gr2Port::CrowdDensity {

inline constexpr std::string_view HalfPatch = "Performance: half pedestrian density";

inline constexpr bool IsCrowdPatch(std::string_view name) {
    return name == HalfPatch || name == "Performance: quarter pedestrian density" ||
           name == "Performance: no ambient crowds at all";
}

enum class Result { Default, Applied, AlreadyApplied, Restored, Incompatible };

struct Site {
    std::string_view address;
    std::size_t offset;
    std::string_view stock;
};

// The two executable ranges in the stock v1.11 eboot, relative to the XML base of 0x400000.
inline constexpr std::array Sites{
    Site{"0x1828c00", 0x1428c00, "000000000000000000000000000000000000000000"},
    Site{"0x10c7e70", 0x0cc7e70, "4889bc24a8000000"},
};

inline bool Decode(std::string_view hex, std::span<std::uint8_t> bytes) {
    if (hex.size() != bytes.size() * 2) {
        return false;
    }
    for (auto& byte : bytes) {
        const auto end = hex.data() + 2;
        const auto [next, error] = std::from_chars(hex.data(), end, byte, 16);
        if (error != std::errc{} || next != end) {
            return false;
        }
        hex.remove_prefix(2);
    }
    return true;
}

// Accept only a complete stock image or the exact state previously installed by this patch.
// Check both ranges before writing either of them.
inline Result Apply(std::span<std::uint8_t> image, pugi::xml_node patch, std::string_view version,
                    std::string_view executable, bool reduced) {
    using namespace std::literals;
    if (version != "01.11" || executable != "eboot.bin" ||
        patch.attribute("Name").value() != HalfPatch ||
        patch.attribute("AppVer").value() != version ||
        patch.attribute("AppElf").value() != executable) {
        return Result::Incompatible;
    }
    constexpr std::size_t MaxBytes = Sites.front().stock.size() / 2;
    std::array<std::array<std::uint8_t, MaxBytes>, Sites.size()> original{}, replacement{};
    bool is_stock = true;
    bool is_reduced = true;
    const auto lines = patch.child("PatchList").children("Line");
    if (std::distance(lines.begin(), lines.end()) != Sites.size()) {
        return Result::Incompatible;
    }
    for (std::size_t i = 0; i < Sites.size(); ++i) {
        const auto& site = Sites[i];
        const auto size = site.stock.size() / 2;
        if (site.offset > image.size() || size > image.size() - site.offset) {
            return Result::Incompatible;
        }
        const auto line = std::ranges::find_if(lines, [&](const pugi::xml_node& entry) {
            return entry.attribute("Address").value() == site.address;
        });
        if (line == lines.end() || line->attribute("Type").value() != "bytes"sv ||
            !Decode(site.stock, std::span{original[i]}.first(size)) ||
            !Decode(line->attribute("Value").value(), std::span{replacement[i]}.first(size))) {
            return Result::Incompatible;
        }
        const auto loaded = image.subspan(site.offset, size);
        is_stock &= std::ranges::equal(loaded, std::span{original[i]}.first(size));
        is_reduced &= std::ranges::equal(loaded, std::span{replacement[i]}.first(size));
    }
    if (!is_stock && !is_reduced) {
        return Result::Incompatible;
    }
    if (reduced == is_reduced) {
        return reduced ? Result::AlreadyApplied : Result::Default;
    }
    const auto& bytes = reduced ? replacement : original;
    for (std::size_t i = 0; i < Sites.size(); ++i) {
        std::copy_n(bytes[i].begin(), Sites[i].stock.size() / 2, image.begin() + Sites[i].offset);
    }
    return reduced ? Result::Applied : Result::Restored;
}

} // namespace Gr2Port::CrowdDensity
