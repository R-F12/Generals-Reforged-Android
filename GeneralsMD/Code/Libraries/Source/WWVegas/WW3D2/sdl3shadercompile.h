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
** A generated program on its way to SDL3's GPU API, off Windows (decision 4).
**
** The generators write HLSL for the SDL3_GPU target (sdl3target.h).  From there:
**
**   SDL3_Compile_HLSL_To_SPIRV   HLSL to SPIR-V, which is what SDL's Vulkan backend takes.  Today
**                                through glslang's HLSL front end.
**   SDL3_Translate_SPIRV_To_MSL  SPIR-V to MSL text, through SDL_shadercross (SPIRV-Cross), for
**                                checking and dumping.
**   SDL3_Create_Shader           the SDL_GPUShader for a device: the SPIR-V itself on Vulkan, MSL
**                                compiled by the driver on Metal.
**
** The first is the only place in the tree that names the HLSL front end, on purpose.  glslang has
** deprecated its HLSL front end (KhronosGroup/glslang#4210, removal not before about 2027-10), and
** decision 4 keeps a way out - DXC through SDL_shadercross, then Slang.  Taking it is this one
** function and its link line.  Everything that compiles a program, test_shader_sdl included, comes
** through here.
**
** POSIX only.  Windows compiles the D3D11 target with d3dcompiler_47.dll.
*/

#ifndef SDL3SHADERCOMPILE_H
#define SDL3SHADERCOMPILE_H

#include <string>
#include <vector>

#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#if defined(__ANDROID__) || defined(__unix__) || defined(__APPLE__)
#define ZHSHADER_CACHE_POSIX 1
#include <unistd.h>
#endif

struct SDL_GPUDevice;
struct SDL_GPUShader;

// Explicit stages for compute/storage clients. The legacy bool graphics API stays unchanged.
enum class SDL3_ShaderStage { Vertex, Fragment, Compute };

// A program's SPIR-V, kept beside the app: the HLSL front end is the slowest thing between the
// launch screen and the first frame, and a phone recompiles the same programs on every start.
// The key is the source itself, so a changed generator is a miss and never a different shader;
// the file carries its own checksum and SPIR-V magic, so a truncated or colliding file is a miss
// too.  ZH_SHADER_CACHE_DIR names the folder; without it every call here is a no-op.
inline std::string shader_cache_path(const std::string &source, SDL3_ShaderStage stage)
{
	const char *folder = std::getenv("ZH_SHADER_CACHE_DIR");
	if (folder == NULL || folder[0] == '\0' || source.size() > 1024 * 1024) return std::string();
	uint64_t hash = 14695981039346656037ull;
	for (size_t i = 0; i < source.size(); ++i) hash = (hash ^ (unsigned char)source[i]) * 1099511628211ull;
	char name[64];
	snprintf(name, sizeof(name), "/v1-%d-%016llx.bin", (int)stage, (unsigned long long)hash);
	return std::string(folder) + name;
}

inline uint32_t shader_cache_checksum(const std::vector<unsigned char> &bytes)
{
	uint32_t hash = 2166136261u;
	for (size_t i = 0; i < bytes.size(); ++i) hash = (hash ^ bytes[i]) * 16777619u;
	return hash;
}

inline bool read_shader_cache(const std::string &path, const std::string &source, std::vector<unsigned char> &spirv)
{
	// A miss leaves the caller's program empty: a stale one would be the previous program.
	spirv.clear();
	if (path.empty()) return false;
	FILE *file = std::fopen(path.c_str(), "rb");
	if (file == NULL) return false;
	uint32_t header[4] = {};
	bool ok = std::fread(header, sizeof(header), 1, file) == 1
		&& header[0] == 0x5a485302u && header[1] == source.size()
		&& header[2] >= 20 && header[2] <= 4u * 1024u * 1024u && header[2] % 4 == 0;
	if (ok) {
		std::string stored(header[1], '\0');
		ok = (stored.empty() || std::fread(&stored[0], 1, stored.size(), file) == stored.size())
			&& stored == source;
		if (ok) {
			spirv.resize(header[2]);
			ok = std::fread(spirv.data(), 1, spirv.size(), file) == spirv.size() && std::fgetc(file) == EOF;
			uint32_t magic = 0;
			if (ok) std::memcpy(&magic, spirv.data(), sizeof(magic));
			ok = ok && magic == 0x07230203u && shader_cache_checksum(spirv) == header[3];
		}
	}
	std::fclose(file);
	if (!ok) spirv.clear();
	return ok;
}

inline void write_shader_cache(const std::string &path, const std::string &source,
		const std::vector<unsigned char> &spirv)
{
	if (path.empty() || spirv.empty() || spirv.size() > 4u * 1024u * 1024u) return;
#ifdef ZHSHADER_CACHE_POSIX
	// mkstemp names the file, so two processes starting together cannot write one file between
	// them; the rename publishes it whole.
	std::string temporary = path + ".XXXXXX";
	std::vector<char> name(temporary.begin(), temporary.end());
	name.push_back(0);
	const int fd = mkstemp(name.data());
	if (fd < 0) return;
	FILE *file = fdopen(fd, "wb");
	if (file == NULL) { close(fd); std::remove(name.data()); return; }
	const uint32_t header[4] = { 0x5a485302u, (uint32_t)source.size(), (uint32_t)spirv.size(),
		shader_cache_checksum(spirv) };
	bool ok = std::fwrite(header, sizeof(header), 1, file) == 1
		&& std::fwrite(source.data(), 1, source.size(), file) == source.size()
		&& std::fwrite(spirv.data(), 1, spirv.size(), file) == spirv.size();
	if (std::fclose(file) != 0) ok = false;
	if (ok) std::rename(name.data(), path.c_str());
	std::remove(name.data());
#else
	(void)path; (void)source; (void)spirv;
#endif
}
bool SDL3_Compile_HLSL_To_SPIRV(const std::string &hlsl, SDL3_ShaderStage stage,
	std::vector<unsigned char> &spirv, std::string &log);
bool SDL3_Translate_SPIRV_To_MSL(const std::vector<unsigned char> &spirv, SDL3_ShaderStage stage,
	std::string &msl, std::string &log);

// False with the compiler's log when glslang refuses the text.  The entry point is main, which is
// what every generator writes.
bool SDL3_Compile_HLSL_To_SPIRV(const std::string & hlsl, bool vertex_stage, std::vector<unsigned char> & spirv,
	std::string & log);

// False with SDL_shadercross's error.  MSL renames an entry point called main, so the program's
// function is main0 in the text this returns.
bool SDL3_Translate_SPIRV_To_MSL(const std::vector<unsigned char> & spirv, bool vertex_stage, std::string & msl,
	        std::string & log);

// SPIR-V to GLSL ES 3.10 text, through SPIRV-Cross's GLSL backend.  This is the GLES backend's
// engine-program path: the engine's transcribed HLSL goes to SPIR-V through the front end above,
// then here to GLSL ES, which the GLES driver compiles with glCompileShader.  The text is GLSL,
// never SPIR-V handed to the driver.  False with the translator's error.
bool SDL3_Translate_SPIRV_To_GLSL_ES(const std::vector<unsigned char> & spirv, bool vertex_stage, std::string & glsl,
        std::string & log);

// The slots a program's SPIR-V binds, as SDL counts them: one more than the highest texture slot and
// the highest constant buffer slot it uses.  Not how many it uses: glslang drops a declared texture
// the program never reads, so a program reading t0 and t5 uses two and needs six, and SDL binds
// slots 0 to n - 1.  The backend binds that many texture-sampler pairs, filling the unused ones.
void SDL3_Shader_Slots(const std::vector<unsigned char> & spirv, bool vertex_stage, unsigned & samplers,
	unsigned & uniform_buffers);

// NULL with the reason when the device refuses the program.  Created with SDL3_Shader_Slots' counts.
SDL_GPUShader * SDL3_Create_Shader(SDL_GPUDevice * device, const std::vector<unsigned char> & spirv,
	bool vertex_stage, std::string & log);

#endif
