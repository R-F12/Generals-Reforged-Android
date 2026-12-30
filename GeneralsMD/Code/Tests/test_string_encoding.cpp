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

/* Text that passes through an AsciiString comes back as itself.

         AsciiString::translate and UnicodeString::translate were `concat((char)getCharAt(i))` and its
         mirror, each with a @todo above it admitting 7-bit ASCII only.  The first turned 'س' (U+0633)
         into the digit '3' and 'Ç' (U+00C7) into the byte 0xC7; the second turned the UTF-8 bytes of a
         name into one Latin-1 letter each, so "Ø³Ù„Ø§Ù…" appeared wherever a name had been through one.
         Several paths do exactly that: a nick on its way to a badge lookup, a player's name on its way
         to another machine, a map's display name, a value out of an .ini file.

         The real strings and the real conversion: UTF-8 both ways, and a string that is not well-formed
         UTF-8 still read as Latin-1 byte by byte, which is what a retail Latin-1 line and a Windows ANSI
         one have always been.  See Lib/WideCharFns.h (WideCharFromBytes) and the two translate methods. */

#include "PreRTS.h"

#include "Common/AsciiString.h"
#include "Common/CriticalSection.h"
#include "Common/ExecutableDirectory.h"
#include "Common/GameMemory.h"
#include "Common/JobSystem.h"
#include "Common/UnicodeString.h"
#include "Lib/WideCharFns.h"

#include <stdio.h>
#include <string.h>
#include <vector>

static int s_failed = 0;
#define CHECK( x ) do { if (!(x)) { printf( "FAIL %s:%d: %s\n", __FILE__, __LINE__, #x ); ++s_failed; } } while (0)

namespace {

/// the units of a wide string, for comparing against what a conversion made
std::vector<WideChar> units( const WideChar *text )
{
        std::vector<WideChar> out;
        for( ; *text != 0; ++text )
                out.push_back( *text );
        return out;
}

bool same( const UnicodeString &got, const std::vector<WideChar> &expected )
{
        if( (size_t)got.getLength() != expected.size() )
                return false;
        for( size_t i = 0; i < expected.size(); ++i )
                if( got.getCharAt( (Int)i ) != expected[ i ] )
                        return false;
        return true;
}

}

// "سلام" as a .str file, a server or this launcher writes it: eight bytes, four letters
static const char *const SALAM_BYTES = "\xD8\xB3\xD9\x84\xD8\xA7\xD9\x85";
static const WideChar SALAM[] = { 0x0633, 0x0644, 0x0627, 0x0645, 0 };

static void asciiToWideReadsUtf8( void )
{
        AsciiString bytes = SALAM_BYTES;
        CHECK( bytes.getLength() == 8 );

        UnicodeString wide;
        wide.translate( bytes );
        CHECK( same( wide, units( SALAM ) ) );

        // the byte-per-letter widening this replaces made eight letters, none of them Arabic
        CHECK( wide.getLength() == 4 );
}

static void asciiToWideKeepsLatin1( void )
{
        // "café" in Latin-1 and in UTF-8 both: a retail .str line and this fork's translation
        const WideChar cafe[] = { 'c', 'a', 'f', 0x00E9, 0 };

        UnicodeString wide;
        wide.translate( AsciiString( "caf\xE9" ) );
        CHECK( same( wide, units( cafe ) ) );

        wide.translate( AsciiString( "caf\xC3\xA9" ) );
        CHECK( same( wide, units( cafe ) ) );
}

static void asciiToWideLeavesAsciiAlone( void )
{
        UnicodeString wide;
        wide.translate( AsciiString( "EXSmokePuff.tga" ) );
        const WideChar expected[] = { 'E', 'X', 'S', 'm', 'o', 'k', 'e', 'P', 'u', 'f', 'f', '.', 't', 'g', 'a', 0 };
        CHECK( same( wide, units( expected ) ) );

        wide.translate( AsciiString() );
        CHECK( wide.getLength() == 0 );
}

static void wideToAsciiWritesUtf8( void )
{
        // a player's name, a map's display name, a word of a translation: what a translate must not change
        const WideChar *const names[] = {
                u"salam",
                SALAM,
                u"\u0633\u0644\u0627\u0645 12 abc",
                u"T\u00FCrk\u00E7e",
                u"\u0423\u043A\u0440\u0430\u0457\u043D\u0441\u044C\u043A\u0430",
        };
        for( size_t i = 0; i < sizeof( names ) / sizeof( names[ 0 ] ); ++i)
        {
                UnicodeString original( names[ i ] );
                AsciiString bytes;
                bytes.translate( original );
                UnicodeString back;
                back.translate( bytes );
                CHECK( same( back, units( names[ i ] ) ) );
        }

        // ASCII is still one byte a letter, so nothing written before this moves
        AsciiString ascii;
        ascii.translate( UnicodeString( u"EXSmokePuff.tga" ) );
        CHECK( strcmp( ascii.str(), "EXSmokePuff.tga" ) == 0 );

        // and the bytes are really UTF-8, not the low byte of the unit: 'س' is D8 B3, not the digit '3'
        AsciiString arabic;
        arabic.translate( UnicodeString( u"\u0633" ) );
        CHECK( arabic.getLength() == 2 );
        CHECK( (unsigned char)arabic.getCharAt( 0 ) == 0xD8 );
        CHECK( (unsigned char)arabic.getCharAt( 1 ) == 0xB3 );

        AsciiString whole;
        whole.translate( UnicodeString( SALAM ) );
        CHECK( strcmp( whole.str(), SALAM_BYTES ) == 0 );
}

static void outsideTheBmpSurvives( void )
{
        // an emoji typed in chat: two UTF-16 units at WideChar's width, four bytes in the AsciiString
        const WideChar pair[] = { (WideChar)0xD83D, (WideChar)0xDE00, 0 };     // U+1F600
        AsciiString bytes;
        bytes.translate( UnicodeString( pair ) );
        CHECK( bytes.getLength() == 4 );
        CHECK( (unsigned char)bytes.getCharAt( 0 ) == 0xF0 );

        UnicodeString back;
        back.translate( bytes );
        CHECK( same( back, units( pair ) ) );
}

static void wideCharFromBytesDecidesPerString( void )
{
        WideChar out[ 16 ];

        // well-formed UTF-8 all the way through: decoded, one unit a letter
        CHECK( WideCharFromBytes( "\xD8\xB3\xD9\x84", out, 16 ) == 2 );
        CHECK( out[ 0 ] == 0x0633 && out[ 1 ] == 0x0644 && out[ 2 ] == 0 );

        // one byte that is no part of a sequence, and the whole string reads as Latin-1
        CHECK( WideCharFromBytes( "caf\xE9 \xD8\xB3", out, 16 ) == 7 );
        CHECK( out[ 3 ] == 0x00E9 && out[ 5 ] == 0x00D8 );

        // an overlong spelling of '/' is not UTF-8 and is not taken for it
        CHECK( WideCharFromBytes( "\xC0\xAF", out, 16 ) == 2 );
        CHECK( out[ 0 ] == 0x00C0 && out[ 1 ] == 0x00AF );

        // ASCII, empty, and a buffer too small for the whole string
        CHECK( WideCharFromBytes( "abc", out, 16 ) == 3 && out[ 3 ] == 0 );
        CHECK( WideCharFromBytes( "", out, 16 ) == 0 && out[ 0 ] == 0 );
        CHECK( WideCharFromBytes( "abc", out, 3 ) == 2 && out[ 2 ] == 0 );
}

int main( void )
{
        initMemoryManager();
        asciiToWideReadsUtf8();
        asciiToWideKeepsLatin1();
        asciiToWideLeavesAsciiAlone();
        wideToAsciiWritesUtf8();
        outsideTheBmpSurvives();
        wideCharFromBytesDecidesPerString();
        printf( "%s (%d failed)\n", s_failed ? "FAILED" : "OK", s_failed );
        return s_failed ? 1 : 0;
}

// What GameMemory.cpp, MemoryInit.cpp and the strings name that this test does not build.
CriticalSection *TheUnicodeStringCriticalSection = NULL;        // ScopedCriticalSection skips a null one
CriticalSection *TheDmaCriticalSection = NULL;
CriticalSection *TheMemoryPoolCriticalSection = NULL;
Bool JobSystem::isWorkerThread() { return FALSE; }
void JobSystem::noteWorkerAllocation() {}
void getExecutableDirectory( char *buf, size_t size, Bool ) { if (size > 0) buf[0] = 0; }       // no pool-size override
#ifdef ALLOW_DEBUG_UTILS
DEBUG_EXTERN_C void DebugInit( int ) {}         // the strings do not open the debug log; this test has none
#endif
DEBUG_EXTERN_C void ReleaseCrash( const char *reason ) { fprintf( stderr, "ReleaseCrash: %s\n", reason ); abort(); }    // a corrupt block header
#ifdef DEBUG_LOGGING
#include <stdarg.h>
DEBUG_EXTERN_C void DebugLog( const char *format, ... )
{
        va_list args;
        va_start( args, format );
        vfprintf( stderr, format, args );
        va_end( args );
}
#endif
