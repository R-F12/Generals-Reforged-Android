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

// Which of a device's font files can draw Arabic.
//
// The game asks for Arial; a phone has Roboto, which has no Arabic at all, so a translated Arabic
// .str drew empty boxes - every letter was a .notdef.  The face that has the letters is the
// device's own, and its file is named after the family: NotoNaskhArabic-Regular.ttf on Android up
// to 11, NotoSansArabic-Regular.ttf and the UI cut since 12, DroidNaskh-Regular.ttf before that,
// and whatever a vendor renamed it to.  Only the start-up font scan and the glyph fallback need to
// recognise one, and both ask here, so the rule is in one place and can be tested without FreeType.

#pragma once

#ifndef LIB_SYSTEMFONTNAMES_H
#define LIB_SYSTEMFONTNAMES_H

#include <string.h>

namespace SystemFontNames
{

/// Does this font file's name say the face draws Arabic: Naskh Arabic, Sans Arabic, or the UI cut
    /// of either.  A name, not the file's own coverage: reading every glyph's cmap at start-up costs
    /// more than the scan is worth, and no shipping phone names its Arabic face anything else.
inline bool canDrawArabic( const char *fileName )
{
        if( fileName == NULL )
                return false;
        char lower[ 256 ];
        size_t length = 0;
        for( ; fileName[ length ] != 0 && length < sizeof( lower ) - 1; ++length )
        {
                const char c = fileName[ length ];
                lower[ length ] = ( c >= 'A' && c <= 'Z' ) ? (char)( c - 'A' + 'a' ) : c;
        }
        lower[ length ] = 0;
        return strstr( lower, "arabic" ) != 0 || strstr( lower, "naskh" ) != 0;
}

}

#endif // LIB_SYSTEMFONTNAMES_H
