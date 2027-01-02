// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL section 7 apply: see LICENSE.md.

/*
** Host tests for the bytes a D3D9 colour takes in a locked surface row, and for the two places a
** 24-bit surface is written and read: SurfaceClass::Draw_Pixel (WW3D2, built on Windows only) and the
** GLES uploader's expansion (built everywhere).  A phone showed the symptom and nothing else can:
** W3DRadar's terrain is the only D3DFMT_R8G8B8 surface the engine makes, Draw_Pixel's switch had
** cases for one, two and four bytes only, so every terrain texel kept the value the surface was
** cleared to and the radar drew its dots over black.
**
** What is pinned here:
**
**   - Platform/SurfaceWrite.h, the one rule both widths share, written against D3DCOLOR's word: one
**     byte is blue, two are green and blue, three are blue, green and red, four the whole word.  The
**     three-byte row is the one the radar needs.
**
**   - that a three-byte texel written here decodes through PosixPixelCodec - the port's single source
**     of truth for a surface's layout, which the SDL3 GPU mirror already uses - as the colour it was
**     given.  Writer and codec agreeing is what keeps the radar the same on both renderers.
**
**   - that the GLES expansion of that same texel is the same colour in RGBA, opaque: red first, not
**     the blue that is first in memory.  And that a whole terrain-shaped image of it comes out as the
**     terrain's colour rather than as the black the radar showed.
**
**   - that SurfaceClass::Draw_Pixel - the function that fills the radar's terrain, compiled for the
**     host by surface_class_writer_check.cpp - writes the rule's bytes at every width and stays
**     inside its own texel.  It used to write nothing at three bytes a texel.
**
**   - that it still routes through the rule instead of carrying a switch of its own, which is how the
**     three-byte case went missing while the format stayed advertised.
*/

#include "Platform/SurfaceWrite.h"

#include "GlesTexture.h"
#include "PosixPixelCodec.h"

#include <stdio.h>
#include <string.h>

#include <vector>

extern void Surface_Class_Writer_Texel(unsigned char *out, unsigned bytesPerPixel, unsigned color);

namespace {

unsigned g_failures = 0;
unsigned g_checks = 0;

void expect(bool condition, const char *what)
{
        ++g_checks;
        if (!condition) {
                ++g_failures;
                printf("FAIL %s\n", what);
        }
}

void expect_bytes(const unsigned char *got, const unsigned char *wanted, unsigned count, const char *what)
{
        expect(memcmp(got, wanted, count) == 0, what);
        if (memcmp(got, wanted, count) != 0) {
                printf("      got");
                for (unsigned i = 0; i < count; ++i) {
                        printf(" %02x", got[i]);
                }
                printf(", wanted");
                for (unsigned i = 0; i < count; ++i) {
                        printf(" %02x", wanted[i]);
                }
                printf("\n");
        }
}

/// A terrain colour as W3DRadar hands it to Draw_Pixel: GameMakeColor(0x10, 0x20, 0x30, 0xFF).
const unsigned TERRAIN = 0xFF102030u;

/// The row the rule writes for a colour, at every width the engine asks for.
void test_the_row_a_colour_writes()
{
        unsigned char texel[8];

        memset(texel, 0xCD, sizeof(texel));
        SurfaceWrite_Pixel(texel, 1, TERRAIN);
        expect_bytes(texel, (const unsigned char *)"\x30", 1, "one byte a texel is blue");
        expect(texel[1] == 0xCD, "and the byte after it is untouched");

        memset(texel, 0xCD, sizeof(texel));
        SurfaceWrite_Pixel(texel, 2, TERRAIN);
        expect_bytes(texel, (const unsigned char *)"\x30\x20", 2, "two bytes a texel are green and blue");
        expect(texel[2] == 0xCD, "and the next texel's first byte is untouched");

        memset(texel, 0xCD, sizeof(texel));
        SurfaceWrite_Pixel(texel, 3, TERRAIN);
        expect_bytes(texel, (const unsigned char *)"\x30\x20\x10", 3,
                "three bytes a texel are blue, green and red - the radar's terrain");
        expect(texel[3] == 0xCD, "and the next texel's first byte is untouched");

        memset(texel, 0xCD, sizeof(texel));
        SurfaceWrite_Pixel(texel, 4, TERRAIN);
        expect_bytes(texel, (const unsigned char *)"\x30\x20\x10\xFF", 4, "four bytes a texel are the word");
        expect(texel[4] == 0xCD, "and the next texel is untouched");

        // A width the engine never asks for writes nothing rather than running off the row.
        memset(texel, 0xCD, sizeof(texel));
        SurfaceWrite_Pixel(texel, 0, TERRAIN);
        for (unsigned i = 0; i < sizeof(texel); ++i) {
                expect(texel[i] == 0xCD, "a width of zero leaves the texel as it was");
        }
}

/// The writer that fills the radar's terrain, called for real: the rule's bytes at every width, and
/// nothing outside the texel it was asked for.
void test_the_locked_surface_writer()
{
        static const unsigned widths[4] = { 1, 2, 3, 4 };
        static const char *const what[4] = {
                "one byte a texel, as a locked surface reports it",
                "two bytes a texel",
                "three bytes a texel: the radar's terrain is written, not left as it was cleared",
                "four bytes a texel",
        };
        unsigned char wanted[8] = { 0xCD, 0x30, 0x20, 0x10, 0xFF, 0xCD, 0xCD, 0xCD };
        for (unsigned i = 0; i < 4; ++i) {
                unsigned char got[8];
                Surface_Class_Writer_Texel(got, widths[i], TERRAIN);
                expect(got[0] == 0xCD, "the byte before the texel is untouched");
                expect_bytes(got + 1, wanted + 1, widths[i], what[i]);
                expect(got[1 + widths[i]] == 0xCD, "and the texel after it is untouched");
        }
}

/// The same three bytes through the port's layout table: the colour came back, so the writer and the
/// codec agree and neither renderer can show a different radar.
void test_the_three_bytes_decode_as_the_colour()
{
        unsigned char texel[3];
        SurfaceWrite_Pixel(texel, 3, TERRAIN);

        PosixColor decoded[1];
        expect(posixDecodeBlock(D3DFMT_R8G8B8, texel, decoded), "a 24-bit texel decodes");
        const unsigned red = (unsigned)(decoded[0].r * 255.0f + 0.5f);
        const unsigned green = (unsigned)(decoded[0].g * 255.0f + 0.5f);
        const unsigned blue = (unsigned)(decoded[0].b * 255.0f + 0.5f);
        expect(red == 0x10 && green == 0x20 && blue == 0x30, "back to the red, green and blue it was given");
        expect((unsigned)(decoded[0].a * 255.0f + 0.5f) == 255, "opaque, as a surface with no alpha is");
}

/// The GLES upload of the same texel: RGBA in the order GLES samples, alpha 255.
void test_the_gles_expansion_of_a_three_byte_texel()
{
        unsigned char texel[3];
        SurfaceWrite_Pixel(texel, 3, TERRAIN);

        Gles_Texture_Row_Plan plan;
        std::string refusal;
        expect(Gles_Texture_Row_Plan_Of(D3DFMT_R8G8B8, 1, 1, 3, 3, plan, refusal), "a 1x1 24-bit level is accepted");

        std::vector<unsigned char> rgba;
        expect(Gles_Texture_Expand_RGB888(texel, plan, rgba, refusal), "and expands");
        expect(rgba.size() == 4, "to one RGBA texel");
        if (rgba.size() == 4) {
                expect_bytes(&rgba[0], (const unsigned char *)"\x10\x20\x30\xFF", 4,
                        "red, green and blue in GLES' order, opaque - not the blue that is first in memory");
        }
}

/// A radar terrain texture: 256 by 256, as W3DRadar makes it, every texel written by the rule and
/// then expanded by the upload.  Every texel out is the terrain colour: no texel is left black.
void test_a_terrain_texture_comes_out_as_terrain()
{
        const unsigned width = 256, height = 256;
        const unsigned pitch = width * 3;
        std::vector<unsigned char> surface(pitch * height, 0);
        for (unsigned y = 0; y < height; ++y) {
                unsigned char *row = &surface[y * pitch];
                for (unsigned x = 0; x < width; ++x) {
                        SurfaceWrite_Pixel(row + x * 3, 3, TERRAIN);
                }
        }

        Gles_Texture_Row_Plan plan;
        std::string refusal;
        expect(Gles_Texture_Row_Plan_Of(D3DFMT_R8G8B8, width, height, pitch, (unsigned)surface.size(), plan,
                refusal), "a 256x256 24-bit terrain level is accepted");

        std::vector<unsigned char> rgba;
        expect(Gles_Texture_Expand_RGB888(&surface[0], plan, rgba, refusal), "and the upload expands it");
        expect(rgba.size() == width * height * 4, "into a full RGBA image");

        unsigned black = 0, wrong = 0;
        for (unsigned i = 0; i + 3 < rgba.size(); i += 4) {
                if (rgba[i] == 0 && rgba[i + 1] == 0 && rgba[i + 2] == 0) {
                        ++black;
                } else if (rgba[i] != 0x10 || rgba[i + 1] != 0x20 || rgba[i + 2] != 0x30 || rgba[i + 3] != 0xFF) {
                        ++wrong;
                }
        }
        expect(black == 0, "no texel of the terrain is left black");
        expect(wrong == 0, "and every texel is the terrain colour, opaque");
}

/// The writer of a locked surface routes through the rule: a switch of its own is how the three-byte
/// row went missing while the 24-bit format stayed advertised.
void test_the_surface_writer_routes_through_the_rule()
{
        FILE *file = fopen(ZH_SURFACECLASS_SOURCE, "rb");
        expect(file != NULL, "the surface writer's source is readable");
        if (file == NULL) {
                return;
        }
        std::string text;
        for (int c = fgetc(file); c != EOF; c = fgetc(file)) {
                text += (char)c;
        }
        fclose(file);

        const size_t at = text.find("void SurfaceClass::Draw_Pixel");
        expect(at != std::string::npos, "SurfaceClass::Draw_Pixel is in the source");
        if (at == std::string::npos) {
                return;
        }
        const size_t end = text.find("\n}\n", at);
        expect(end != std::string::npos, "and its body ends");
        if (end == std::string::npos) {
                return;
        }
        const std::string body = text.substr(at, end - at);
        expect(body.find("SurfaceWrite_Pixel") != std::string::npos,
                "a locked surface's pixel goes through SurfaceWrite_Pixel");
        expect(body.find("switch") == std::string::npos, "and it carries no pixel-width switch of its own");

        FILE *gles = fopen(ZH_GLES_TEXTURE_SOURCE, "rb");
        expect(gles != NULL, "the GLES uploader's source is readable");
        if (gles == NULL) {
                return;
        }
        std::string uploader;
        for (int c = fgetc(gles); c != EOF; c = fgetc(gles)) {
                uploader += (char)c;
        }
        fclose(gles);
        expect(uploader.find("row[x * 3 + 2]") != std::string::npos,
                "and a 24-bit texel's red is its third byte, matching the rule");
}

} // namespace

int main()
{
        test_the_row_a_colour_writes();
        test_the_locked_surface_writer();
        test_the_three_bytes_decode_as_the_colour();
        test_the_gles_expansion_of_a_three_byte_texel();
        test_a_terrain_texture_comes_out_as_terrain();
        test_the_surface_writer_routes_through_the_rule();

        if (g_failures != 0) {
                printf("%u of %u checks failed\n", g_failures, g_checks);
                return 1;
        }
        printf("OK %u checks passed\n", g_checks);
        return 0;
}
