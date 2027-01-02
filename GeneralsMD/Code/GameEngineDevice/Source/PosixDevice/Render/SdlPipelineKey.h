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
** The pipeline key on its own, in a header that names nothing but D3D9's types: SdlPipelineCacheFile.h
** stores keys in a file, and SdlPipelineCache.h holds the blobs it reads and writes, so neither can
** include the other.  A key is a POD compared and hashed by its bytes, so the file's copy of one is the
** key itself and not a description of it.
*/

#pragma once

#ifndef SDLPIPELINEKEY_H
#define SDLPIPELINEKEY_H

#include "Platform/RenderTypes.h"
#include "Platform/D3D9Posix.h"

#include <stddef.h>
#include <stdint.h>
#include <string>

struct SDL_GPUShader;

/// Everything a pipeline is made from.  Built with memset first, so the padding is zero and two keys
/// compare equal exactly when their bytes do.
struct SdlPipelineKey
{
        SDL_GPUShader *VertexShader;
        SDL_GPUShader *PixelShader;
        uint32_t FVF;
        uint32_t ColourFormat;                  ///< SDL_GPUTextureFormat of the target
        uint32_t DepthFormat;                   ///< SDL_GPUTextureFormat of the depth-stencil, or 0 for none
        float DepthBias;                                ///< in the depth buffer's units, as SDL takes it
        float SlopeBias;
        uint8_t Primitive;                              ///< SDL_GPUPrimitiveType
        uint8_t Fill;                                   ///< SDL_GPUFillMode
        uint8_t Cull;                                   ///< SDL_GPUCullMode, with clockwise triangles facing front
        uint8_t BlendEnable;
        uint8_t SourceColour, DestinationColour, ColourOperation;       ///< SDL_GPUBlendFactor / SDL_GPUBlendOp
        uint8_t SourceAlpha, DestinationAlpha, AlphaOperation;
        uint8_t WriteMask;                              ///< SDL_GPUColorComponentFlags, which are D3D9's bits
        uint8_t DepthTest, DepthWrite, DepthCompare;
        uint8_t StencilEnable, StencilRead, StencilWrite;
        uint8_t FrontFail, FrontDepthFail, FrontPass, FrontCompare;
        uint8_t BackFail, BackDepthFail, BackPass, BackCompare;
};

/// The key for the render states, programs, vertex format, primitive and target.  False, with the
/// reason, for what SDL3 GPU cannot draw.
bool Sdl_Pipeline_Key(const RenderUInt32 render_states[256], D3DPRIMITIVETYPE primitive, SDL_GPUShader *vertex_shader,
        SDL_GPUShader *pixel_shader, RenderUInt32 fvf, uint32_t colour_format, uint32_t depth_format, SdlPipelineKey &key,
        std::string &refusal);

struct SdlPipelineKeyHash
{
        size_t operator()(const SdlPipelineKey &key) const;
};
struct SdlPipelineKeyEqual
{
        bool operator()(const SdlPipelineKey &left, const SdlPipelineKey &right) const;
};

#endif
