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

// The program cache is what stands between a phone's second launch and another minute of HLSL
// work, so the file it reads has to be one it wrote.  Every way a file can be wrong is a miss and
// never a different program: the source is compared, the checksum is compared, and the SPIR-V
// magic is checked, because a shader that silently changes is a picture that silently changes.

#include "sdl3shadercompile.h"

#include <cstdio>
#include <cstdlib>
#include <cstring>

#include <string>
#include <vector>

static int failures = 0;

#define CHECK(condition) do { if (!(condition)) { \
        std::printf("FAIL %s:%d: %s\n", __FILE__, __LINE__, #condition); ++failures; } } while (0)

static std::vector<unsigned char> program()
{
        // A SPIR-V header and five words: the magic is the first thing a reader checks, and a
        // program smaller than five words cannot be one.
        std::vector<unsigned char> spirv(24, 0);
        const uint32_t magic = 0x07230203u;
        std::memcpy(&spirv[0], &magic, sizeof(magic));
        spirv[4] = 1;
        spirv[8] = 2;
        spirv[12] = 3;
        spirv[20] = 4;
        return spirv;
}

static unsigned int files_in(const std::string &folder)
{
        const std::string command = "ls -1 \"" + folder + "\" 2>/dev/null | wc -l";
        FILE *pipe = popen(command.c_str(), "r");
        if (pipe == NULL) return 0;
        unsigned int count = 0;
        if (std::fscanf(pipe, "%u", &count) != 1) count = 0;
        pclose(pipe);
        return count;
}

static std::string read_file(const std::string &path)
{
        std::string text;
        FILE *file = std::fopen(path.c_str(), "rb");
        if (file == NULL) return text;
        char buffer[256];
        size_t got = 0;
        while ((got = std::fread(buffer, 1, sizeof(buffer), file)) != 0) text.append(buffer, got);
        std::fclose(file);
        return text;
}

static void write_file(const std::string &path, const std::string &bytes)
{
        FILE *file = std::fopen(path.c_str(), "wb");
        if (file == NULL) return;
        if (!bytes.empty()) std::fwrite(bytes.data(), 1, bytes.size(), file);
        std::fclose(file);
}

int main()
{
#ifndef ZHSHADER_CACHE_POSIX
        // The cache itself is a POSIX file, and a build without it writes nothing: nothing to test.
        std::printf("sdl3_shader_cache_selfcheck: no POSIX cache on this platform\n");
        return 77;
#else
        char folder[] = "/tmp/zhshadercache-XXXXXX";
        if (mkdtemp(folder) == NULL) {
                std::printf("cannot make a cache folder\n");
                return 77;
        }

        const std::string source = "float4 main() : SV_Target { return 0; }";

        // No folder named: every call is a no-op, which is what a desktop build sees.
        unsetenv("ZH_SHADER_CACHE_DIR");
        CHECK(shader_cache_path(source, SDL3_ShaderStage::Fragment).empty());
        std::vector<unsigned char> spirv = program();
        std::vector<unsigned char> noop = spirv;
        CHECK(!read_shader_cache(std::string(), source, noop));
        CHECK(noop.empty());
        write_shader_cache(std::string(), source, spirv);
        CHECK(spirv.size() == 24);

        setenv("ZH_SHADER_CACHE_DIR", folder, 1);
        const std::string path = shader_cache_path(source, SDL3_ShaderStage::Fragment);
        CHECK(!path.empty());
        CHECK(path.compare(0, std::strlen(folder), folder) == 0);
        CHECK(path.size() > 4 && path.compare(path.size() - 4, 4, ".bin") == 0);
        // The same source is the same file; a different stage or a different source is not.
        CHECK(shader_cache_path(source, SDL3_ShaderStage::Fragment) == path);
        CHECK(shader_cache_path(source, SDL3_ShaderStage::Vertex) != path);
        CHECK(shader_cache_path(source + " ", SDL3_ShaderStage::Fragment) != path);
        // A source too large to key is not cached at all.
        CHECK(shader_cache_path(std::string(1024 * 1024 + 1, 'x'), SDL3_ShaderStage::Vertex).empty());

        // A miss on a file that is not there leaves the caller's buffer empty, never stale.
        std::vector<unsigned char> absent = program();
        CHECK(!read_shader_cache(path, source, absent));
        CHECK(absent.empty());

        // What was written is what is read back, and no temporary file is left behind.
        write_shader_cache(path, source, spirv);
        CHECK(files_in(folder) == 1);
        std::vector<unsigned char> restored;
        CHECK(read_shader_cache(path, source, restored));
        CHECK(restored == spirv);

        // A source that no longer matches its file is a miss, even at the same path.
        std::vector<unsigned char> other;
        CHECK(!read_shader_cache(path, source + " ", other));
        CHECK(other.empty());

        const std::string bytes = read_file(path);
        CHECK(bytes.size() == 24 + source.size() + 16);

        // A flipped byte fails the checksum.
        std::string corrupted = bytes;
        corrupted[corrupted.size() - 1] = (char)(corrupted[corrupted.size() - 1] ^ 0x40);
        write_file(path, corrupted);
        std::vector<unsigned char> damaged;
        CHECK(!read_shader_cache(path, source, damaged));
        CHECK(damaged.empty());

        // A file cut short is a miss.
        write_file(path, bytes.substr(0, bytes.size() - 4));
        std::vector<unsigned char> short_file;
        CHECK(!read_shader_cache(path, source, short_file));
        CHECK(short_file.empty());

        // A payload whose first word is not the SPIR-V magic is a miss.
        std::string no_magic = bytes;
        no_magic[16] = 0;
        write_file(path, no_magic);
        std::vector<unsigned char> wrong_magic;
        CHECK(!read_shader_cache(path, source, wrong_magic));

        // An empty program is not cached: there is nothing to save and nothing to read.
        std::remove(path.c_str());
        write_shader_cache(path, source, std::vector<unsigned char>());
        CHECK(files_in(folder) == 0);

        const std::string cleanup = std::string("rm -rf \"") + folder + "\"";
        if (std::system(cleanup.c_str()) != 0) {
                std::printf("warning: could not remove %s\n", folder);
        }

        if (failures) {
                std::printf("sdl3_shader_cache_selfcheck: %d FAILED\n", failures);
                return 1;
        }
        std::printf("sdl3_shader_cache_selfcheck: the cache round-trips and every damaged file is a miss\n");
        return 0;
#endif
}
