// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL section 7 apply: see LICENSE.md.

/*
** The bytes a Direct3D 9 colour takes in a locked surface row.
**
** A surface holds the low bytes of D3DCOLOR's word (A8R8G8B8) in little-endian order, so one byte a
** texel is blue, two are green and blue, three are blue, green and red, and four are the whole word.
** D3DFMT_R8G8B8 is the third width: three bytes a texel, red at bit 16.  It is the only 24-bit
** surface the engine makes - W3DRadar's terrain texture - and a writer with no case for it leaves
** every texel as the surface was cleared, which is a black radar under its dots.
**
** The order is PosixPixelCodec's R8G8B8 layout (red at bit 16, blue at bit 0), so a texel written
** here decodes to the colour it was given whichever renderer reads it back.
**
** Pure: a pointer, a width in bytes and a colour in, bytes out.  That is what lets a host test pin
** every width without a device (Tests/run_surface_write_test.sh).
*/

#ifndef SURFACEWRITE_H
#define SURFACEWRITE_H

/// Writes the low `bytesPerPixel` bytes of a D3D9 colour into one texel.  A width with no row here
/// leaves the texel as it was; the engine asks for one, two, three or four.
inline void SurfaceWrite_Pixel(unsigned char *texel, unsigned bytesPerPixel, unsigned color)
{
        switch (bytesPerPixel) {
        case 1:
                texel[0] = (unsigned char)(color & 0xFFu);
                break;
        case 2:
                texel[0] = (unsigned char)(color & 0xFFu);
                texel[1] = (unsigned char)((color >> 8) & 0xFFu);
                break;
        case 3:
                texel[0] = (unsigned char)(color & 0xFFu);
                texel[1] = (unsigned char)((color >> 8) & 0xFFu);
                texel[2] = (unsigned char)((color >> 16) & 0xFFu);
                break;
        case 4:
                texel[0] = (unsigned char)(color & 0xFFu);
                texel[1] = (unsigned char)((color >> 8) & 0xFFu);
                texel[2] = (unsigned char)((color >> 16) & 0xFFu);
                texel[3] = (unsigned char)((color >> 24) & 0xFFu);
                break;
        default:
                break;
        }
}

#endif // SURFACEWRITE_H
