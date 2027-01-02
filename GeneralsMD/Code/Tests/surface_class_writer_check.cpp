// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL section 7 apply: see LICENSE.md.

/*
** SurfaceClass::Draw_Pixel itself, the writer W3DRadar fills its terrain texture with, compiled from
** WW3D2 for the host.  It is static and takes the locked bytes, so a test can call the real function
** without a device or a Direct3D backend; the link drops every other function of that translation
** unit (Tests/run_surface_write_test.sh).
**
** One call, one texel of a surface whose row stride is 16 bytes, so the texel is at row 32: eight
** bytes are reported from one before it, which is what tells a caller whether the writer stayed
** inside its width.
*/

#include "surfaceclass.h"

#include <string.h>

void Surface_Class_Writer_Texel(unsigned char *out, unsigned bytesPerPixel, unsigned color)
{
        unsigned char bits[64];
        memset(bits, 0xCD, sizeof(bits));
        SurfaceClass::Draw_Pixel(1, 2, color, bytesPerPixel, bits, 16);
        const unsigned char *texel = bits + 2 * 16 + 1 * bytesPerPixel;
        out[0] = texel[-1];
        memcpy(out + 1, texel, 6);
}
