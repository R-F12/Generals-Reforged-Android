/*
**      Copyright 2026 İlyas Akın
**      Additional terms under GNU GPL section 7 apply: see LICENSE.md.
**
**      This program is free software: you can redistribute it and/or modify
**      it under the terms of the GNU General Public License as published by
**      the Free Software Foundation, either version 3 of the License, or
**      (at your option) any later version.
**
**      This program is distributed in the hope that it will be useful,
**      but WITHOUT ANY WARRANTY; without even the implied warranty of
**      MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
**      GNU General Public License for more details.
**
**      You should have received a copy of the GNU General Public License
**      along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/

/*
** The two caches the renderer keeps beside the app, and the file code both share: the folder
** (ZH_SHADER_CACHE_DIR), a checksum, a whole-file write through a temporary, a bounded read, and one
** program's SPIR-V with its slot table.  Nothing here knows about pipelines or about SDL, so the
** format's test needs no GPU and no device.
*/

#pragma once

#ifndef SDLCACHEFILE_H
#define SDLCACHEFILE_H

#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <string>
#include <vector>

#if !defined(_WIN32)
#include <unistd.h>
#endif

/// The folder both caches live in: ZH_SHADER_CACHE_DIR, or "" when the launcher named none (then every
/// call here does nothing, and the device compiles as it always did).
inline std::string Sdl_Cache_Folder()
{
        const char *folder = getenv("ZH_SHADER_CACHE_DIR");
        return (folder != NULL && folder[0] != '\0') ? std::string(folder) : std::string();
}

inline uint32_t Sdl_Cache_Checksum(const unsigned char *bytes, size_t size)
{
        uint32_t hash = 2166136261u;
        for (size_t i = 0; i < size; ++i) {
                hash = (hash ^ bytes[i]) * 16777619u;
        }
        return hash;
}

/// Writes `bytes` to `path` whole: a temporary beside it, then the rename.  False leaves the old file.
inline bool Sdl_Cache_Write(const std::string &path, const std::vector<unsigned char> &bytes)
{
#if !defined(_WIN32)
        if (path.empty() || bytes.empty()) {
                return false;
        }
        std::string temporary = path + ".XXXXXX";
        std::vector<char> name(temporary.begin(), temporary.end());
        name.push_back(0);
        const int handle = mkstemp(name.data());
        if (handle < 0) {
                return false;
        }
        FILE *file = fdopen(handle, "wb");
        if (file == NULL) {
                close(handle);
                remove(name.data());
                return false;
        }
        const bool wrote = fwrite(bytes.data(), 1, bytes.size(), file) == bytes.size();
        const bool closed = fclose(file) == 0;
        if (wrote && closed && rename(name.data(), path.c_str()) == 0) {
                return true;
        }
        remove(name.data());
        return false;
#else
        (void)path;
        (void)bytes;
        return false;
#endif
}

/// Reads a whole file no larger than `maximum`; false, with `bytes` empty, for anything else.
inline bool Sdl_Cache_Read(const std::string &path, size_t maximum, std::vector<unsigned char> &bytes)
{
        bytes.clear();
        if (path.empty()) {
                return false;
        }
        FILE *file = fopen(path.c_str(), "rb");
        if (file == NULL) {
                return false;
        }
        bool ok = fseek(file, 0, SEEK_END) == 0;
        const long size = ok ? ftell(file) : -1;
        ok = ok && size > 0 && (size_t)size <= maximum && fseek(file, 0, SEEK_SET) == 0;
        if (ok) {
                bytes.resize((size_t)size);
                ok = fread(bytes.data(), 1, bytes.size(), file) == bytes.size();
        }
        fclose(file);
        if (!ok) {
                bytes.clear();
        }
        return ok;
}

enum
{
	/// "ZHPR": a program's SPIR-V and slot table.
	SdlProgramBlobMagic = 0x52505A48,
	SdlProgramBlobMaximumSpirv = 1 << 20,
	SdlProgramBlobMaximumSlots = 16,
	/// A program's key, and a pipeline record's two, are D3's descriptions of what was generated.
	SdlCacheFileMaximumKey = 1024
};

/// One program as the warm-up needs it: no description, only what a shader is made of.
struct SdlProgramBlob
{
        std::string Key;
        unsigned int SamplerSlots;
        unsigned int UniformBuffers;
        std::vector<int> SlotTexture;
        std::vector<int> SlotSampler;
        std::vector<unsigned char> Spirv;
};

inline bool Sdl_Program_Blob_Usable(const SdlProgramBlob &blob)
{
        return !blob.Key.empty() && blob.Key.size() <= SdlCacheFileMaximumKey
                && blob.SamplerSlots <= SdlProgramBlobMaximumSlots && blob.Spirv.size() >= 20
                && blob.Spirv.size() <= (size_t)SdlProgramBlobMaximumSpirv && blob.Spirv.size() % 4 == 0;
}

inline bool Sdl_Program_Blob_Write(const SdlProgramBlob &blob, std::vector<unsigned char> &out)
{
        out.clear();
        if (!Sdl_Program_Blob_Usable(blob)) {
                return false;
        }
        auto put = [&out](const void *data, size_t size) {
                const unsigned char *bytes = (const unsigned char *)data;
                out.insert(out.end(), bytes, bytes + size);
        };
        const uint32_t header[4] = { (uint32_t)SdlProgramBlobMagic, (uint32_t)blob.Key.size(),
                (uint32_t)blob.Spirv.size(), ((uint32_t)blob.SamplerSlots << 8) | (uint32_t)blob.UniformBuffers };
        put(header, sizeof(header));
        for (unsigned int slot = 0; slot < blob.SamplerSlots; ++slot) {
                const int32_t value = slot < blob.SlotTexture.size() ? (int32_t)blob.SlotTexture[slot] : (int32_t)slot;
                put(&value, sizeof(value));
        }
        for (unsigned int slot = 0; slot < blob.SamplerSlots; ++slot) {
                const int32_t value = slot < blob.SlotSampler.size() ? (int32_t)blob.SlotSampler[slot] : (int32_t)slot;
                put(&value, sizeof(value));
        }
        put(blob.Key.data(), blob.Key.size());
        put(blob.Spirv.data(), blob.Spirv.size());
        const uint32_t checksum = Sdl_Cache_Checksum(out.data(), out.size());
        put(&checksum, sizeof(checksum));
        return true;
}

/// The blob for `key`, or false for a file that is not this program's, or not a whole file.
inline bool Sdl_Program_Blob_Read(const std::vector<unsigned char> &bytes, const std::string &key, SdlProgramBlob &blob)
{
        if (bytes.size() < 16 + 4) {
                return false;
        }
        uint32_t header[4] = {};
        memcpy(header, bytes.data(), sizeof(header));
        const unsigned int slots = (header[3] >> 8) & 0xffu;
        const size_t tableBytes = (size_t)slots * 2 * sizeof(int32_t);
        const size_t wanted = 16 + tableBytes + header[1] + header[2] + 4;
        if (header[0] != (uint32_t)SdlProgramBlobMagic || slots > SdlProgramBlobMaximumSlots || header[2] < 20
                || header[2] > (uint32_t)SdlProgramBlobMaximumSpirv || header[2] % 4 != 0 || wanted != bytes.size()
                || header[1] == 0 || header[1] > (uint32_t)SdlCacheFileMaximumKey) {
                return false;
        }
        uint32_t stored = 0;
        memcpy(&stored, bytes.data() + bytes.size() - sizeof(stored), sizeof(stored));
        if (stored != Sdl_Cache_Checksum(bytes.data(), bytes.size() - sizeof(stored))) {
                return false;
        }
        const std::string storedKey((const char *)bytes.data() + 16 + tableBytes, header[1]);
        if (storedKey != key) {
                return false;
        }
        blob.Key = storedKey;
        blob.SamplerSlots = slots;
        blob.UniformBuffers = header[3] & 0xffu;
        blob.SlotTexture.assign(slots, 0);
        blob.SlotSampler.assign(slots, 0);
        for (unsigned int slot = 0; slot < slots; ++slot) {
                int32_t value = 0;
                memcpy(&value, bytes.data() + 16 + slot * sizeof(value), sizeof(value));
                blob.SlotTexture[slot] = (int)value;
                memcpy(&value, bytes.data() + 16 + (slots + slot) * sizeof(value), sizeof(value));
                blob.SlotSampler[slot] = (int)value;
        }
        const unsigned char *spirv = bytes.data() + 16 + tableBytes + header[1];
        blob.Spirv.assign(spirv, spirv + header[2]);
        uint32_t magic = 0;
        memcpy(&magic, blob.Spirv.data(), sizeof(magic));
        return magic == 0x07230203u;
}

inline std::string Sdl_Program_Blob_Path(const std::string &folder, const std::string &key, bool vertex_stage)
{
        if (folder.empty() || key.empty() || key.size() > (size_t)SdlCacheFileMaximumKey) {
                return std::string();
        }
        uint64_t hash = 14695981039346656037ull;
        for (size_t i = 0; i < key.size(); ++i) {
                hash = (hash ^ (unsigned char)key[i]) * 1099511628211ull;
        }
        char name[64];
        snprintf(name, sizeof(name), "/prog-v1-%c-%016llx.bin", vertex_stage ? 'v' : 'p', (unsigned long long)hash);
        return folder + name;
}

#endif // SDLCACHEFILE_H
