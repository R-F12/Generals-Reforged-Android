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

// A stand-in for the vendored SDL3 header, for run_sdl_gpu_typecheck.sh: only what the renderer's
// cache and device translation units name, with SDL3's field names, so a host compiler can type-check
// them where there is no SDK and no vendored SDL3.  It declares and defines nothing: this is a check of
// our code against the API's shape, not a substitute for the APK build, which is the authority.
#pragma once
#include <stdint.h>
#include <stddef.h>
#include <stdlib.h>
#include <string.h>

typedef uint64_t Uint64;
typedef uint32_t Uint32;
typedef int64_t Sint64;
typedef uint8_t Uint8;
typedef int SDL_bool;
#define SDL_TRUE 1
#define SDL_FALSE 0
#define SDL_zero(x) memset(&(x), 0, sizeof(x))

Uint64 SDL_GetTicksNS(void);
void SDL_SetError(const char *fmt, ...);
const char *SDL_GetError(void);

typedef struct SDL_GPUDevice SDL_GPUDevice;
typedef struct SDL_GPUShader SDL_GPUShader;
typedef struct SDL_GPUGraphicsPipeline SDL_GPUGraphicsPipeline;
typedef struct SDL_GPUSampler SDL_GPUSampler;
typedef struct SDL_GPUTexture SDL_GPUTexture;
typedef struct SDL_GPUBuffer SDL_GPUBuffer;
typedef struct SDL_GPUTransferBuffer SDL_GPUTransferBuffer;
typedef struct SDL_GPUCommandBuffer SDL_GPUCommandBuffer;
typedef struct SDL_GPURenderPass SDL_GPURenderPass;
typedef struct SDL_GPUCopyPass SDL_GPUCopyPass;
typedef struct SDL_GPUFence SDL_GPUFence;
typedef struct SDL_Window SDL_Window;
void SDL_ReleaseGPUShader(SDL_GPUDevice *, SDL_GPUShader *);

typedef enum { SDL_GPU_TEXTUREFORMAT_INVALID = 0, SDL_GPU_TEXTUREFORMAT_D32_FLOAT = 1 } SDL_GPUTextureFormat;
typedef enum { SDL_GPU_VERTEXELEMENTFORMAT_FLOAT = 0, SDL_GPU_VERTEXELEMENTFORMAT_FLOAT2,
        SDL_GPU_VERTEXELEMENTFORMAT_FLOAT3, SDL_GPU_VERTEXELEMENTFORMAT_FLOAT4,
        SDL_GPU_VERTEXELEMENTFORMAT_UBYTE4_NORM } SDL_GPUVertexElementFormat;
typedef enum { SDL_GPU_VERTEXINPUTRATE_VERTEX = 0, SDL_GPU_VERTEXINPUTRATE_INSTANCE } SDL_GPUVertexInputRate;
typedef enum { SDL_GPU_PRIMITIVETYPE_POINTLIST = 0, SDL_GPU_PRIMITIVETYPE_LINELIST,
        SDL_GPU_PRIMITIVETYPE_LINESTRIP, SDL_GPU_PRIMITIVETYPE_TRIANGLELIST,
        SDL_GPU_PRIMITIVETYPE_TRIANGLESTRIP } SDL_GPUPrimitiveType;
typedef enum { SDL_GPU_FILLMODE_FILL = 0, SDL_GPU_FILLMODE_LINE } SDL_GPUFillMode;
typedef enum { SDL_GPU_CULLMODE_NONE = 0, SDL_GPU_CULLMODE_FRONT, SDL_GPU_CULLMODE_BACK } SDL_GPUCullMode;
typedef enum { SDL_GPU_FRONTFACE_COUNTER_CLOCKWISE = 0, SDL_GPU_FRONTFACE_CLOCKWISE } SDL_GPUFrontFace;
typedef enum { SDL_GPU_COMPAREOP_NEVER = 0, SDL_GPU_COMPAREOP_LESS, SDL_GPU_COMPAREOP_EQUAL,
        SDL_GPU_COMPAREOP_LESS_OR_EQUAL, SDL_GPU_COMPAREOP_GREATER, SDL_GPU_COMPAREOP_NOT_EQUAL,
        SDL_GPU_COMPAREOP_GREATER_OR_EQUAL, SDL_GPU_COMPAREOP_ALWAYS } SDL_GPUCompareOp;
typedef enum { SDL_GPU_STENCILOP_KEEP = 0, SDL_GPU_STENCILOP_ZERO, SDL_GPU_STENCILOP_REPLACE,
        SDL_GPU_STENCILOP_INCREMENT_AND_CLAMP, SDL_GPU_STENCILOP_DECREMENT_AND_CLAMP,
        SDL_GPU_STENCILOP_INVERT, SDL_GPU_STENCILOP_INCREMENT_AND_WRAP,
        SDL_GPU_STENCILOP_DECREMENT_AND_WRAP } SDL_GPUStencilOp;
typedef enum { SDL_GPU_BLENDFACTOR_ZERO = 0, SDL_GPU_BLENDFACTOR_ONE, SDL_GPU_BLENDFACTOR_SRC_COLOR,
        SDL_GPU_BLENDFACTOR_ONE_MINUS_SRC_COLOR, SDL_GPU_BLENDFACTOR_SRC_ALPHA,
        SDL_GPU_BLENDFACTOR_ONE_MINUS_SRC_ALPHA, SDL_GPU_BLENDFACTOR_DST_ALPHA,
        SDL_GPU_BLENDFACTOR_ONE_MINUS_DST_ALPHA, SDL_GPU_BLENDFACTOR_DST_COLOR,
        SDL_GPU_BLENDFACTOR_ONE_MINUS_DST_COLOR, SDL_GPU_BLENDFACTOR_SRC_ALPHA_SATURATE,
        SDL_GPU_BLENDFACTOR_CONSTANT_COLOR, SDL_GPU_BLENDFACTOR_ONE_MINUS_CONSTANT_COLOR } SDL_GPUBlendFactor;
typedef enum { SDL_GPU_BLENDOP_ADD = 0, SDL_GPU_BLENDOP_SUBTRACT, SDL_GPU_BLENDOP_REVERSE_SUBTRACT,
        SDL_GPU_BLENDOP_MIN, SDL_GPU_BLENDOP_MAX } SDL_GPUBlendOp;
typedef enum { SDL_GPU_SAMPLERADDRESSMODE_REPEAT = 0, SDL_GPU_SAMPLERADDRESSMODE_MIRRORED_REPEAT,
        SDL_GPU_SAMPLERADDRESSMODE_CLAMP_TO_EDGE } SDL_GPUSamplerAddressMode;
typedef enum { SDL_GPU_FILTER_NEAREST = 0, SDL_GPU_FILTER_LINEAR } SDL_GPUFilter;
typedef enum { SDL_GPU_SAMPLERMIPMAPMODE_NEAREST = 0, SDL_GPU_SAMPLERMIPMAPMODE_LINEAR } SDL_GPUSamplerMipmapMode;
typedef enum { SDL_GPU_SAMPLECOUNT_1 = 0, SDL_GPU_SAMPLECOUNT_2, SDL_GPU_SAMPLECOUNT_4 } SDL_GPUSampleCount;
typedef Uint32 SDL_GPUColorComponentFlags;
typedef Uint8 SDL_GPUShaderStage;

typedef struct SDL_GPUVertexBufferDescription
{
        Uint32 slot;
        Uint32 pitch;
        SDL_GPUVertexInputRate input_rate;
} SDL_GPUVertexBufferDescription;
typedef struct SDL_GPUVertexAttribute
{
        Uint32 location;
        Uint32 buffer_slot;
        SDL_GPUVertexElementFormat format;
        Uint32 offset;
} SDL_GPUVertexAttribute;
typedef struct SDL_GPUVertexInputState
{
        const SDL_GPUVertexBufferDescription *vertex_buffer_descriptions;
        Uint32 num_vertex_buffers;
        const SDL_GPUVertexAttribute *vertex_attributes;
        Uint32 num_vertex_attributes;
} SDL_GPUVertexInputState;
typedef struct SDL_GPUStencilOpState
{
        SDL_GPUStencilOp fail_op;
        SDL_GPUStencilOp pass_op;
        SDL_GPUStencilOp depth_fail_op;
        SDL_GPUCompareOp compare_op;
} SDL_GPUStencilOpState;
typedef struct SDL_GPUColorTargetBlendState
{
        Uint8 enable_blend;
        SDL_GPUBlendFactor src_color_blendfactor;
        SDL_GPUBlendFactor dst_color_blendfactor;
        SDL_GPUBlendOp color_blend_op;
        SDL_GPUBlendFactor src_alpha_blendfactor;
        SDL_GPUBlendFactor dst_alpha_blendfactor;
        SDL_GPUBlendOp alpha_blend_op;
        SDL_GPUColorComponentFlags color_write_mask;
        Uint8 enable_color_write_mask;
} SDL_GPUColorTargetBlendState;
typedef struct SDL_GPUColorTargetDescription
{
        SDL_GPUTextureFormat format;
        SDL_GPUColorTargetBlendState blend_state;
} SDL_GPUColorTargetDescription;
typedef struct SDL_GPURasterizerState
{
        SDL_GPUFillMode fill_mode;
        SDL_GPUCullMode cull_mode;
        SDL_GPUFrontFace front_face;
        float depth_bias_constant_factor;
        float depth_bias_slope_factor;
        Uint8 enable_depth_bias;
        Uint8 enable_depth_clip;
} SDL_GPURasterizerState;
typedef struct SDL_GPUMultisampleState
{
        SDL_GPUSampleCount sample_count;
        Uint32 sample_mask;
        Uint8 enable_alpha_to_coverage;
        Uint8 enable_sample_locations;
} SDL_GPUMultisampleState;
typedef struct SDL_GPUDepthStencilState
{
        SDL_GPUTextureFormat format;
        Uint8 enable_depth_test;
        Uint8 enable_depth_write;
        SDL_GPUCompareOp compare_op;
        Uint8 enable_stencil_test;
        SDL_GPUStencilOpState front_stencil_state;
        SDL_GPUStencilOpState back_stencil_state;
        Uint8 compare_mask;
        Uint8 write_mask;
} SDL_GPUDepthStencilState;
typedef struct SDL_GPUGraphicsPipelineTargetInfo
{
        const SDL_GPUColorTargetDescription *color_target_descriptions;
        Uint32 num_color_targets;
        SDL_GPUTextureFormat depth_stencil_format;
        Uint8 has_depth_stencil_target;
} SDL_GPUGraphicsPipelineTargetInfo;
typedef struct SDL_GPUGraphicsPipelineCreateInfo
{
        SDL_GPUShader *vertex_shader;
        SDL_GPUShader *fragment_shader;
        SDL_GPUVertexInputState vertex_input_state;
        SDL_GPUPrimitiveType primitive_type;
        SDL_GPURasterizerState rasterizer_state;
        SDL_GPUMultisampleState multisample_state;
        SDL_GPUDepthStencilState depth_stencil_state;
        SDL_GPUGraphicsPipelineTargetInfo target_info;
        void *props;
} SDL_GPUGraphicsPipelineCreateInfo;
typedef struct SDL_GPUSamplerCreateInfo
{
        SDL_GPUFilter min_filter;
        SDL_GPUFilter mag_filter;
        SDL_GPUSamplerMipmapMode mipmap_mode;
        SDL_GPUSamplerAddressMode address_mode_u;
        SDL_GPUSamplerAddressMode address_mode_v;
        SDL_GPUSamplerAddressMode address_mode_w;
        float mip_lod_bias;
        float max_anisotropy;
        SDL_GPUCompareOp compare_op;
        float min_lod;
        float max_lod;
        Uint8 enable_anisotropy;
} SDL_GPUSamplerCreateInfo;

SDL_GPUGraphicsPipeline *SDL_CreateGPUGraphicsPipeline(SDL_GPUDevice *, const SDL_GPUGraphicsPipelineCreateInfo *);
void SDL_ReleaseGPUGraphicsPipeline(SDL_GPUDevice *, SDL_GPUGraphicsPipeline *);
SDL_GPUSampler *SDL_CreateGPUSampler(SDL_GPUDevice *, const SDL_GPUSamplerCreateInfo *);
void SDL_ReleaseGPUSampler(SDL_GPUDevice *, SDL_GPUSampler *);
const char *SDL_GetGPUDeviceDriver(SDL_GPUDevice *);
const char *SDL_GetRevision(void);
