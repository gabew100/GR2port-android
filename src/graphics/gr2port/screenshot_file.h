// SPDX-FileCopyrightText: Copyright 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include <filesystem>
#include <fstream>
#include <span>

namespace Gr2Port::Screenshot::Detail {

/// The encoder has already succeeded. A receipt additionally requires a closed file that
/// reopens at its full encoded length. Never publish a partial file under its final PNG name.
inline bool WriteScreenshotFile(const std::filesystem::path& path,
                                std::span<const unsigned char> png) {
    if (png.empty()) return false;
    std::error_code error;
    std::filesystem::create_directories(path.parent_path(), error);
    if (error) return false;
    auto staged = path;
    staged += ".part";
    std::ofstream file(staged, std::ios::binary | std::ios::trunc);
    if (!file.is_open()) return false;
    file.write(reinterpret_cast<const char*>(png.data()), static_cast<std::streamsize>(png.size()));
    file.close();
    if (file) {
        std::filesystem::rename(staged, path, error);
        if (!error) {
            std::ifstream check(path, std::ios::binary | std::ios::ate);
            if (check && check.tellg() == static_cast<std::streamoff>(png.size())) return true;
            check.close();
            std::filesystem::remove(path, error);
            return false;
        }
    }
    std::filesystem::remove(staged, error);
    return false;
}

} // namespace Gr2Port::Screenshot::Detail
