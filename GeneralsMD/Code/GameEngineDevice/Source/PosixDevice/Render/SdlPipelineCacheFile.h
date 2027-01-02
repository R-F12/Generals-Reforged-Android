/*
**	Copyright 2026 İlyas Akın
**	Additional terms under GNU GPL section 7 apply: see LICENSE.md.
**
**	This program is free software: you can redistribute it and/or modify
**	it under the terms of the GNU General Public License as published by
**	the Free Software Foundation, either version 3 of the License, or
**	(at your option) any later version.
**
**	This program is distributed in the hope that it will be useful,
**	but WITHOUT ANY WARRANTY; without even the implied warranty of
**	MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
**	GNU General Public License for more details.
**
**	You should have received a copy of the GNU General Public License
**	along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/

/*
** The pipeline warm-up's file, under ZH_SHADER_CACHE_DIR: pipelines-v1.bin holds the pipeline records -
** the key as it is compared in memory, with the shader pointers left out, and the two programs' keys
** standing in for them.  A record names programs, never the descriptions that asked for them: a
** description is not on disk, a program's SPIR-V is (SdlCacheFile.h).
**
** The driver compiles a pipeline the first time a draw uses it, which is a hitch the player feels, and
** the only way not to pay it inside a frame is to have the driver compile it before the first one - so
** a launch records what it built, and the next launch builds that first.
**
** The file carries a magic, a version, the key's size and a checksum over what follows, so a file from
** another build, or one torn by a launch that died mid-write, is a miss and never a wrong pipeline.  It
** is written whole: a temporary, then a rename, so a reader sees the old file or the new one and never
** half of either.
*/

#pragma once

#ifndef SDLPIPELINECACHEFILE_H
#define SDLPIPELINECACHEFILE_H

#include "SdlCacheFile.h"
#include "SdlPipelineKey.h"

enum
{
	/// "ZHPL": the pipeline records.
	SdlPipelineBlobMagic = 0x4C505A48,
	SdlPipelineBlobVersion = 1,
	SdlPipelineBlobMaximumCount = 4096,
	/// No file is read whole beyond this, so a damaged or foreign one cannot ask for the memory.
	SdlPipelineBlobMaximumFile = 8 << 20,
	/// A warm-up stops at this many pipelines, or at this much time: a file from a device that built
	/// more than this one can use must not hold the first frame while the driver works through it.
	SdlPipelineWarmupMaximum = 256,
	SdlPipelineWarmupBudgetMs = 1500
};
inline std::string Sdl_Pipeline_Blobs_Path(const std::string &folder)
{
        return folder.empty() ? std::string() : folder + "/pipelines-v1.bin";
}

/// One pipeline: the key as it is compared in memory, with the shader pointers left out, and the two
/// programs' keys standing in for them.
struct SdlPipelineBlob
{
        SdlPipelineKey Key;
        std::string VertexProgram;
        std::string PixelProgram;
};

/// The key as the file and every comparison hold it: the two programs' keys stand in for their
/// shaders, so the pointers are not part of it.  A pointer is different in every launch, so a record
/// that carried one would never be recognised again: the file would grow a copy of every pipeline per
/// launch, and the warm-up would spend its budget on those copies.
inline void Sdl_Pipeline_Blob_Normalise(SdlPipelineBlob &blob)
{
        blob.Key.VertexShader = NULL;
        blob.Key.PixelShader = NULL;
}

/// What a launch keeps for the next one: the pipeline's key without its shaders, and the two programs'
/// keys.  Built here, so the file's rule has one implementation and a test can hold it.
inline SdlPipelineBlob Sdl_Pipeline_Blob_Recorded(const SdlPipelineKey &key, const std::string &vertex_program,
        const std::string &pixel_program)
{
        SdlPipelineBlob blob;
        blob.Key = key;
        Sdl_Pipeline_Blob_Normalise(blob);
        blob.VertexProgram = vertex_program;
        blob.PixelProgram = pixel_program;
        return blob;
}

inline bool Sdl_Pipeline_Blob_Usable(const SdlPipelineBlob &blob)
{
        return !blob.VertexProgram.empty() && !blob.PixelProgram.empty()
                && blob.VertexProgram.size() <= (size_t)SdlCacheFileMaximumKey
                && blob.PixelProgram.size() <= (size_t)SdlCacheFileMaximumKey;
}

inline bool Sdl_Pipeline_Blobs_Write(const std::vector<SdlPipelineBlob> &blobs, std::vector<unsigned char> &out)
{
        out.clear();
        auto put = [&out](const void *data, size_t size) {
                const unsigned char *bytes = (const unsigned char *)data;
                out.insert(out.end(), bytes, bytes + size);
        };
        uint32_t count = 0;
        for (size_t i = 0; i < blobs.size() && count < (uint32_t)SdlPipelineBlobMaximumCount; ++i) {
                if (Sdl_Pipeline_Blob_Usable(blobs[i])) {
                        ++count;
                }
        }
        const uint32_t header[4] = { (uint32_t)SdlPipelineBlobMagic, (uint32_t)SdlPipelineBlobVersion,
                (uint32_t)sizeof(SdlPipelineKey), count };
        put(header, sizeof(header));
        uint32_t written = 0;
        for (size_t i = 0; i < blobs.size() && written < count; ++i) {
                if (!Sdl_Pipeline_Blob_Usable(blobs[i])) {
                        continue;
                }
                SdlPipelineBlob record = blobs[i];
                Sdl_Pipeline_Blob_Normalise(record);
                const SdlPipelineKey &key = record.Key;
                const uint16_t lengths[2] = { (uint16_t)blobs[i].VertexProgram.size(), (uint16_t)blobs[i].PixelProgram.size() };
                put(&key, sizeof(key));
                put(lengths, sizeof(lengths));
                put(blobs[i].VertexProgram.data(), blobs[i].VertexProgram.size());
                put(blobs[i].PixelProgram.data(), blobs[i].PixelProgram.size());
                ++written;
        }
        const uint32_t checksum = Sdl_Cache_Checksum(out.data(), out.size());
        put(&checksum, sizeof(checksum));
        return true;
}

/// Every record the file holds.  False for a file of another build or a torn one; `skipped` counts the
/// records inside an otherwise good file that were dropped (a torn tail is where a launch that died
/// leaves it, and the records before it are still good).
inline bool Sdl_Pipeline_Blobs_Read(const std::vector<unsigned char> &bytes, std::vector<SdlPipelineBlob> &blobs,
        unsigned int &skipped)
{
        blobs.clear();
        skipped = 0;
        if (bytes.size() < 16 + 4) {
                return false;
        }
        uint32_t header[4] = {};
        memcpy(header, bytes.data(), sizeof(header));
        if (header[0] != (uint32_t)SdlPipelineBlobMagic || header[1] != (uint32_t)SdlPipelineBlobVersion
                || header[2] != (uint32_t)sizeof(SdlPipelineKey) || header[3] > (uint32_t)SdlPipelineBlobMaximumCount) {
                return false;
        }
        uint32_t stored = 0;
        memcpy(&stored, bytes.data() + bytes.size() - sizeof(stored), sizeof(stored));
        if (stored != Sdl_Cache_Checksum(bytes.data(), bytes.size() - sizeof(stored))) {
                return false;
        }
        const size_t end = bytes.size() - sizeof(stored);
        size_t offset = 16;
        for (uint32_t record = 0; record < header[3]; ++record) {
                const size_t head = sizeof(SdlPipelineKey) + 2 * sizeof(uint16_t);
                if (offset + head > end) {
                        ++skipped;
                        break;
                }
                SdlPipelineBlob blob;
                memcpy(&blob.Key, bytes.data() + offset, sizeof(SdlPipelineKey));
                Sdl_Pipeline_Blob_Normalise(blob);
                uint16_t lengths[2] = {};
                memcpy(lengths, bytes.data() + offset + sizeof(SdlPipelineKey), sizeof(lengths));
                offset += head;
                if (lengths[0] == 0 || lengths[1] == 0 || lengths[0] > SdlCacheFileMaximumKey
                        || lengths[1] > SdlCacheFileMaximumKey || offset + lengths[0] + lengths[1] > end) {
                        ++skipped;
                        break;
                }
                blob.VertexProgram.assign((const char *)bytes.data() + offset, lengths[0]);
                offset += lengths[0];
                blob.PixelProgram.assign((const char *)bytes.data() + offset, lengths[1]);
                offset += lengths[1];
                blobs.push_back(blob);
        }
        return true;
}

/// The union by key, `newer` winning: a launch that never asked for a pipeline does not throw away the
/// record of it, so the file keeps growing across launches only in what it has not already got.
inline void Sdl_Pipeline_Blobs_Merge(std::vector<SdlPipelineBlob> &newer, const std::vector<SdlPipelineBlob> &older,
        unsigned int maximum)
{
        for (size_t i = 0; i < older.size() && newer.size() < maximum; ++i) {
                bool seen = false;
                for (size_t j = 0; j < newer.size() && !seen; ++j) {
                        seen = memcmp(&newer[j].Key, &older[i].Key, sizeof(SdlPipelineKey)) == 0;
                }
                if (!seen) {
                        newer.push_back(older[i]);
                }
        }
        if (newer.size() > maximum) {
                newer.resize(maximum);
        }
}

/// Puts the records this launch warmed behind the rest, so a device whose budget stops it halfway
/// through makes progress on the next launch instead of warming the same first ones for ever.
inline void Sdl_Pipeline_Blobs_Rotate(std::vector<SdlPipelineBlob> &blobs, const std::vector<SdlPipelineBlob> &warmed)
{
        std::vector<SdlPipelineBlob> next, done;
        for (size_t i = 0; i < blobs.size(); ++i) {
                bool seen = false;
                for (size_t j = 0; j < warmed.size() && !seen; ++j) {
                        seen = memcmp(&warmed[j].Key, &blobs[i].Key, sizeof(SdlPipelineKey)) == 0;
                }
                (seen ? done : next).push_back(blobs[i]);
        }
        next.insert(next.end(), done.begin(), done.end());
        blobs.swap(next);
}

/// Whether a warm-up has done enough: its count, or its time, so a cold cache cannot hold the first
/// frame while the driver works through a file from a launch that built more than this device can use.
inline bool Sdl_Pipeline_Warmup_Exhausted(unsigned int built, double elapsed_ms, unsigned int maximum, double budget_ms)
{
        return built >= maximum || elapsed_ms >= budget_ms;
}

#endif // SDLPIPELINECACHEFILE_H
