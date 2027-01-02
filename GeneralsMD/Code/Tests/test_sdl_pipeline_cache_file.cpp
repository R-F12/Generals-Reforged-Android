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

// The warm-up's files, without a GPU: what one launch writes, the next launch must read back exactly,
// and every way a file can be wrong must be a miss rather than a pipeline the driver should not have.
// The device is the only part left to a phone; the format, the merge and the caps are all here.

#include "SdlCacheFile.h"
#include "SdlPipelineCacheFile.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include <string>
#include <vector>

static unsigned int failures = 0;

#define CHECK(condition)                                                                                               \
        do {                                                                                                           \
                if (!(condition)) {                                                                                    \
                        printf("FAIL %s:%d: %s\n", __FILE__, __LINE__, #condition);                                    \
                        ++failures;                                                                                    \
                }                                                                                                      \
        } while (0)

static std::vector<unsigned char> Spirv(unsigned int words, unsigned char salt)
{
        std::vector<unsigned char> spirv(words * 4, (unsigned char)salt);
        spirv[0] = 0x03;
        spirv[1] = 0x02;
        spirv[2] = 0x23;
        spirv[3] = 0x07;        // SPIR-V's magic, little endian
        return spirv;
}

static SdlProgramBlob Program(const std::string &key, unsigned int slots, unsigned char salt)
{
        SdlProgramBlob blob;
        blob.Key = key;
        blob.SamplerSlots = slots;
        blob.UniformBuffers = 2;
        for (unsigned int slot = 0; slot < slots; ++slot) {
                blob.SlotTexture.push_back((int)slot);
                blob.SlotSampler.push_back(slot == 0 ? 3 : (int)slot);
        }
        blob.Spirv = Spirv(6 + slots, salt);
        return blob;
}

static SdlPipelineBlob Pipeline(const std::string &vertex, const std::string &pixel, uint8_t depth_write,
        uint32_t fvf = 0x152)
{
        SdlPipelineBlob blob;
        memset(&blob.Key, 0, sizeof(blob.Key));
        blob.Key.FVF = fvf;
        blob.Key.ColourFormat = 10;
        blob.Key.DepthFormat = 6;
        blob.Key.Primitive = 3;
        blob.Key.DepthTest = 1;
        blob.Key.DepthWrite = depth_write;
        blob.VertexProgram = vertex;
        blob.PixelProgram = pixel;
        return blob;
}

static void TestProgramRoundTrip()
{
        const SdlProgramBlob written = Program("vs:0x1f|tex1|fog", 3, 0x41);
        std::vector<unsigned char> bytes;
        CHECK(Sdl_Program_Blob_Write(written, bytes));
        SdlProgramBlob read;
        CHECK(Sdl_Program_Blob_Read(bytes, written.Key, read));
        CHECK(read.Key == written.Key);
        CHECK(read.SamplerSlots == written.SamplerSlots);
        CHECK(read.UniformBuffers == written.UniformBuffers);
        CHECK(read.SlotTexture == written.SlotTexture);
        CHECK(read.SlotSampler == written.SlotSampler);
        CHECK(read.Spirv == written.Spirv);
}

static void TestProgramFileIsAnotherKeyIsAMiss()
{
        const SdlProgramBlob written = Program("vs:one", 2, 0x11);
        std::vector<unsigned char> bytes;
        CHECK(Sdl_Program_Blob_Write(written, bytes));
        SdlProgramBlob read;
        // Two descriptions can hash to one name; the key inside the file is what decides.
        CHECK(!Sdl_Program_Blob_Read(bytes, "vs:two", read));
        CHECK(!Sdl_Program_Blob_Read(bytes, "vs:on", read));
        CHECK(!Sdl_Program_Blob_Read(bytes, "vs:one ", read));
}

static void TestProgramDamageIsAMiss()
{
        const SdlProgramBlob written = Program("ps:combiner", 4, 0x22);
        std::vector<unsigned char> bytes;
        CHECK(Sdl_Program_Blob_Write(written, bytes));
        SdlProgramBlob read;

        std::vector<unsigned char> flipped = bytes;
        flipped[20] ^= 0x01;
        CHECK(!Sdl_Program_Blob_Read(flipped, written.Key, read));

        std::vector<unsigned char> truncated(bytes.begin(), bytes.end() - 1);
        CHECK(!Sdl_Program_Blob_Read(truncated, written.Key, read));

        std::vector<unsigned char> empty;
        CHECK(!Sdl_Program_Blob_Read(empty, written.Key, read));

        // A whole file, with the checksum made to match its damaged payload: only the SPIR-V magic and
        // the lengths stand between that and a shader the device should never see.  The payload starts
        // after the header, the two slot tables and the key.
        std::vector<unsigned char> wrongMagic = bytes;
        wrongMagic[16 + written.SamplerSlots * 2 * sizeof(int32_t) + written.Key.size()] ^= 0xff;
        const uint32_t checksum = Sdl_Cache_Checksum(wrongMagic.data(), wrongMagic.size() - 4);
        memcpy(wrongMagic.data() + wrongMagic.size() - 4, &checksum, sizeof(checksum));
        CHECK(!Sdl_Program_Blob_Read(wrongMagic, written.Key, read));

        std::vector<unsigned char> badLength = bytes;
        const uint32_t huge = 0x7fffffffu;
        memcpy(badLength.data() + 8, &huge, sizeof(huge));
        CHECK(!Sdl_Program_Blob_Read(badLength, written.Key, read));
}

static void TestProgramCaps()
{
        SdlProgramBlob blob = Program("vs:big", 1, 0x01);
        blob.Spirv.assign(SdlProgramBlobMaximumSpirv + 4, 0);
        std::vector<unsigned char> bytes;
        CHECK(!Sdl_Program_Blob_Write(blob, bytes));
        CHECK(bytes.empty());

        SdlProgramBlob keyless = Program("", 1, 0x01);
        CHECK(!Sdl_Program_Blob_Write(keyless, bytes));

        SdlProgramBlob toomany = Program("vs:slots", 0, 0x01);
        toomany.SamplerSlots = SdlProgramBlobMaximumSlots + 1;
        CHECK(!Sdl_Program_Blob_Write(toomany, bytes));

        SdlProgramBlob odd = Program("vs:odd", 1, 0x01);
        odd.Spirv.resize(odd.Spirv.size() + 3);
        CHECK(!Sdl_Program_Blob_Write(odd, bytes));
}

static void TestPipelineRoundTrip()
{
        std::vector<SdlPipelineBlob> written;
        written.push_back(Pipeline("vs:a", "ps:a", 1));
        written.push_back(Pipeline("vs:b", "ps:a", 0));
        std::vector<unsigned char> bytes;
        CHECK(Sdl_Pipeline_Blobs_Write(written, bytes));

        std::vector<SdlPipelineBlob> read;
        unsigned int skipped = 99;
        CHECK(Sdl_Pipeline_Blobs_Read(bytes, read, skipped));
        CHECK(skipped == 0);
        CHECK(read.size() == 2);
        CHECK(read[0].VertexProgram == "vs:a" && read[0].PixelProgram == "ps:a");
        CHECK(read[1].VertexProgram == "vs:b" && read[1].PixelProgram == "ps:a");
        CHECK(read[1].Key.DepthWrite == 0);
        CHECK(read[0].Key.DepthWrite == 1);
        CHECK(read[0].Key.FVF == 0x152);
        CHECK(read[0].Key.DepthFormat == 6);
}

static void TestPipelineDamageIsAMiss()
{
        std::vector<SdlPipelineBlob> written;
        written.push_back(Pipeline("vs:a", "ps:a", 1));
        written.push_back(Pipeline("vs:b", "ps:b", 1));
        std::vector<unsigned char> bytes;
        CHECK(Sdl_Pipeline_Blobs_Write(written, bytes));

        std::vector<SdlPipelineBlob> read;
        unsigned int skipped = 0;

        std::vector<unsigned char> flipped = bytes;
        flipped[30] ^= 0x02;
        CHECK(!Sdl_Pipeline_Blobs_Read(flipped, read, skipped));
        CHECK(read.empty());

        // A file from another build: the key's size is what the record was laid out by.
        std::vector<unsigned char> otherKey = bytes;
        const uint32_t keySize = (uint32_t)sizeof(SdlPipelineKey) + 4;
        memcpy(otherKey.data() + 8, &keySize, sizeof(keySize));
        const uint32_t checksum = Sdl_Cache_Checksum(otherKey.data(), otherKey.size() - 4);
        memcpy(otherKey.data() + otherKey.size() - 4, &checksum, sizeof(checksum));
        CHECK(!Sdl_Pipeline_Blobs_Read(otherKey, read, skipped));

        std::vector<unsigned char> wrongVersion = bytes;
        const uint32_t version = 99;
        memcpy(wrongVersion.data() + 4, &version, sizeof(version));
        const uint32_t second = Sdl_Cache_Checksum(wrongVersion.data(), wrongVersion.size() - 4);
        memcpy(wrongVersion.data() + wrongVersion.size() - 4, &second, sizeof(second));
        CHECK(!Sdl_Pipeline_Blobs_Read(wrongVersion, read, skipped));

        std::vector<unsigned char> truncated(bytes.begin(), bytes.end() - 6);
        CHECK(!Sdl_Pipeline_Blobs_Read(truncated, read, skipped));
}

static void TestPipelineMergeKeepsWhatThisLaunchDidNotBuild()
{
        std::vector<SdlPipelineBlob> older;
        older.push_back(Pipeline("vs:a", "ps:a", 1, 0x1));
        older.push_back(Pipeline("vs:b", "ps:b", 1, 0x2));
        older.push_back(Pipeline("vs:c", "ps:c", 1, 0x3));

        std::vector<SdlPipelineBlob> newer;
        newer.push_back(Pipeline("vs:b", "ps:b", 1, 0x2));      // built again: the newer record stands
        newer.push_back(Pipeline("vs:d", "ps:d", 1, 0x4));

        Sdl_Pipeline_Blobs_Merge(newer, older, 8);
        CHECK(newer.size() == 4);
        CHECK(newer[0].VertexProgram == "vs:b");
        CHECK(newer[1].VertexProgram == "vs:d");
        CHECK(newer[2].VertexProgram == "vs:a");
        CHECK(newer[3].VertexProgram == "vs:c");

        // The cap holds, and the records this launch built are the ones kept.
        std::vector<SdlPipelineBlob> capped;
        capped.push_back(Pipeline("vs:b", "ps:b", 1, 0x2));
        Sdl_Pipeline_Blobs_Merge(capped, older, 2);
        CHECK(capped.size() == 2);
        CHECK(capped[0].VertexProgram == "vs:b");
        CHECK(capped[1].VertexProgram == "vs:a");
}

static void TestARecordIsKeyedWithoutItsShaders()
{
        // A launch records the pipeline it built, whose key carries the live shader pointers, and the
        // file keeps the same pipeline without them: the two programs' keys stand in for the shaders.
        // Without that, a record would never be recognised next launch, and the file would grow a copy
        // of every pipeline per launch while the warm-up rebuilt the copies.
        SdlPipelineKey key;
        memset(&key, 0, sizeof(key));
        key.FVF = 0x152;
        key.DepthWrite = 1;
        key.VertexShader = (SDL_GPUShader *)0x1000;
        key.PixelShader = (SDL_GPUShader *)0x2000;
        std::vector<SdlPipelineBlob> launched;
        const SdlPipelineBlob built = Sdl_Pipeline_Blob_Recorded(key, "vs:a", "ps:a");
        launched.push_back(built);
        CHECK(built.Key.VertexShader == NULL && built.Key.PixelShader == NULL);
        CHECK(built.Key.FVF == key.FVF && built.Key.DepthWrite == key.DepthWrite);

        std::vector<unsigned char> bytes;
        CHECK(Sdl_Pipeline_Blobs_Write(launched, bytes));
        std::vector<SdlPipelineBlob> file;
        unsigned int skipped = 0;
        CHECK(Sdl_Pipeline_Blobs_Read(bytes, file, skipped));
        CHECK(file.size() == 1);
        CHECK(file[0].Key.VertexShader == NULL && file[0].Key.PixelShader == NULL);
        CHECK(file[0].VertexProgram == "vs:a" && file[0].PixelProgram == "ps:a");

        Sdl_Pipeline_Blobs_Merge(launched, file, 8);
        CHECK(launched.size() == 1);    // the same pipeline, found again

        // The negative control: the same record with its pointers left in is not the file's record, so
        // the merge keeps both.  This is the bug the normalise call in SdlPipelineCache::Pipeline()
        // prevents, kept here so that removing it fails a test.
        std::vector<SdlPipelineBlob> unnormalised;
        SdlPipelineBlob raw = Pipeline("vs:a", "ps:a", 1);
        raw.Key.VertexShader = key.VertexShader;
        raw.Key.PixelShader = key.PixelShader;
        unnormalised.push_back(raw);
        Sdl_Pipeline_Blobs_Merge(unnormalised, file, 8);
        CHECK(unnormalised.size() == 2);

        // Two launches' pointers differ, so the file's record of what the first warmed must still be
        // the second's record: the rotation compares the same keys the merge does.
        std::vector<SdlPipelineBlob> order;
        order.push_back(Pipeline("vs:b", "ps:b", 1, 0x2));
        order.push_back(built);
        std::vector<SdlPipelineBlob> warmed;
        warmed.push_back(built);
        Sdl_Pipeline_Blobs_Rotate(order, warmed);
        CHECK(order.size() == 2);
        CHECK(order[0].VertexProgram == "vs:b");
        CHECK(order[1].VertexProgram == "vs:a");
}

static void TestPipelineCapsAndUnusableRecords()
{
        std::vector<SdlPipelineBlob> written;
        written.push_back(Pipeline("vs:a", "ps:a", 1));
        written.push_back(Pipeline("", "ps:b", 1));     // no vertex program: not a pipeline
        written.push_back(Pipeline("vs:c", "", 1));
        std::vector<unsigned char> bytes;
        CHECK(Sdl_Pipeline_Blobs_Write(written, bytes));

        std::vector<SdlPipelineBlob> read;
        unsigned int skipped = 0;
        CHECK(Sdl_Pipeline_Blobs_Read(bytes, read, skipped));
        CHECK(read.size() == 1);

        // A record whose program name is longer than a key could be is never written.
        std::vector<SdlPipelineBlob> longKey;
        longKey.push_back(Pipeline(std::string(SdlCacheFileMaximumKey + 1, 'v'), "ps:a", 1));
        CHECK(Sdl_Pipeline_Blobs_Write(longKey, bytes));
        CHECK(Sdl_Pipeline_Blobs_Read(bytes, read, skipped));
        CHECK(read.empty());
}

static void TestRotationMakesProgress()
{
        // A device whose budget warms two records a launch: without the rotation it would warm the same
        // two for ever, and the third would never be reached.
        std::vector<SdlPipelineBlob> file;
        file.push_back(Pipeline("vs:1", "ps:1", 1, 0x1));
        file.push_back(Pipeline("vs:2", "ps:2", 1, 0x2));
        file.push_back(Pipeline("vs:3", "ps:3", 1, 0x3));
        file.push_back(Pipeline("vs:4", "ps:4", 1, 0x4));

        std::vector<SdlPipelineBlob> warmed;
        warmed.push_back(file[0]);
        warmed.push_back(file[1]);
        Sdl_Pipeline_Blobs_Rotate(file, warmed);
        CHECK(file.size() == 4);
        CHECK(file[0].VertexProgram == "vs:3");
        CHECK(file[1].VertexProgram == "vs:4");
        CHECK(file[2].VertexProgram == "vs:1");
        CHECK(file[3].VertexProgram == "vs:2");

        // Nothing warmed, or nothing known: the order is left as it is.
        std::vector<SdlPipelineBlob> untouched;
        untouched.push_back(Pipeline("vs:1", "ps:1", 1, 0x1));
        Sdl_Pipeline_Blobs_Rotate(untouched, std::vector<SdlPipelineBlob>());
        CHECK(untouched.size() == 1 && untouched[0].VertexProgram == "vs:1");
}

static void TestWarmupBudget()
{
        CHECK(!Sdl_Pipeline_Warmup_Exhausted(0, 0.0, 256, 1500.0));
        CHECK(Sdl_Pipeline_Warmup_Exhausted(256, 0.0, 256, 1500.0));
        CHECK(Sdl_Pipeline_Warmup_Exhausted(0, 1500.0, 256, 1500.0));
        CHECK(!Sdl_Pipeline_Warmup_Exhausted(255, 1499.9, 256, 1500.0));
}

static void TestPathsAndFolder()
{
        unsetenv("ZH_SHADER_CACHE_DIR");
        CHECK(Sdl_Cache_Folder().empty());
        CHECK(Sdl_Program_Blob_Path("", "vs:a", true).empty());
        CHECK(Sdl_Pipeline_Blobs_Path("").empty());

        setenv("ZH_SHADER_CACHE_DIR", "/data/cache", 1);
        CHECK(Sdl_Cache_Folder() == "/data/cache");
        const std::string vertex = Sdl_Program_Blob_Path(Sdl_Cache_Folder(), "vs:a", true);
        const std::string pixel = Sdl_Program_Blob_Path(Sdl_Cache_Folder(), "ps:a", false);
        CHECK(vertex.find("/data/cache/prog-v1-v-") == 0);
        CHECK(pixel.find("/data/cache/prog-v1-p-") == 0);
        CHECK(vertex != pixel);
        // One name per key: two launches of the same description must find the same file.
        CHECK(vertex == Sdl_Program_Blob_Path("/data/cache", "vs:a", true));
        CHECK(vertex != Sdl_Program_Blob_Path("/data/cache", "vs:b", true));
        CHECK(Sdl_Pipeline_Blobs_Path(Sdl_Cache_Folder()) == "/data/cache/pipelines-v1.bin");
        unsetenv("ZH_SHADER_CACHE_DIR");
}

static void TestFilesOnDisk()
{
        char folder[] = "/tmp/zh-cache-test-XXXXXX";
        CHECK(mkdtemp(folder) != NULL);

        const SdlProgramBlob program = Program("vs:disk", 2, 0x77);
        const std::string path = Sdl_Program_Blob_Path(folder, program.Key, true);
        std::vector<unsigned char> bytes;
        CHECK(Sdl_Program_Blob_Write(program, bytes));
        CHECK(Sdl_Cache_Write(path, bytes));

        std::vector<unsigned char> readBytes;
        CHECK(Sdl_Cache_Read(path, 1 << 20, readBytes));
        SdlProgramBlob read;
        CHECK(Sdl_Program_Blob_Read(readBytes, program.Key, read));
        CHECK(read.Spirv == program.Spirv);

        // The write is whole: no temporary is left behind for the next launch to trip over.
        char listing[512];
        snprintf(listing, sizeof(listing), "ls -1 %s | wc -l", folder);
        FILE *count = popen(listing, "r");
        CHECK(count != NULL);
        if (count != NULL) {
                unsigned int files = 0;
                CHECK(fscanf(count, "%u", &files) == 1);
                pclose(count);
                CHECK(files == 1);
        }

        // A read never asks for more than it was told to hold.
        CHECK(!Sdl_Cache_Read(path, 8, readBytes));
        CHECK(readBytes.empty());

        // Rewriting the same file leaves the old one readable if the new one cannot be made.
        CHECK(Sdl_Cache_Write(path, bytes));
        CHECK(Sdl_Cache_Read(path, 1 << 20, readBytes));

        char removal[512];
        snprintf(removal, sizeof(removal), "rm -rf %s", folder);
        CHECK(system(removal) == 0);
}

int main()
{
        TestProgramRoundTrip();
        TestProgramFileIsAnotherKeyIsAMiss();
        TestProgramDamageIsAMiss();
        TestProgramCaps();
        TestPipelineRoundTrip();
        TestPipelineDamageIsAMiss();
        TestPipelineMergeKeepsWhatThisLaunchDidNotBuild();
        TestARecordIsKeyedWithoutItsShaders();
        TestPipelineCapsAndUnusableRecords();
        TestRotationMakesProgress();
        TestWarmupBudget();
        TestPathsAndFolder();
        TestFilesOnDisk();
        if (failures != 0) {
                printf("sdl_pipeline_cache_file_selfcheck: %u failed\n", failures);
                return 1;
        }
        printf("sdl_pipeline_cache_file_selfcheck: the warm-up's files round-trip, and every damaged one is a miss\n");
        return 0;
}
