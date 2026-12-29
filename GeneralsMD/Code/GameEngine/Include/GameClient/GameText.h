/*
**	Command & Conquer Generals Zero Hour(tm)
**	Copyright 2025 Electronic Arts Inc.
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
// Modified 2025-2026 by Olcay Seygan for Zero Hour Reforged; see the git history.

////////////////////////////////////////////////////////////////////////////////
//																																						//
//  (c) 2001-2003 Electronic Arts Inc.																				//
//																																						//
////////////////////////////////////////////////////////////////////////////////


//----------------------------------------------------------------------------
//                                                                          
//                       Westwood Studios Pacific.                          
//                                                                          
//                       Confidential Information					                  
//                Copyright (C) 2001 - All Rights Reserved                  
//                                                                          
//----------------------------------------------------------------------------
//
// Project:    RTS 3
//
// File name:  GameClient/GameText.h
//
// Created:    11/07/01
//
//----------------------------------------------------------------------------

#pragma once

#ifndef __GAMECLIENT_GAMETEXT_H_
#define __GAMECLIENT_GAMETEXT_H_


//----------------------------------------------------------------------------
//           Includes                                                      
//----------------------------------------------------------------------------

//----------------------------------------------------------------------------
//           Forward References
//----------------------------------------------------------------------------

class AsciiString;
class UnicodeString;

//----------------------------------------------------------------------------
//           Type Defines
//----------------------------------------------------------------------------
typedef std::vector<AsciiString> AsciiStringVec;

//===============================
// GameTextInterface 
//===============================
/** Game text interface object for localised text.
	*/
//===============================

class GameTextInterface : public SubsystemInterface
{

	public:

		virtual ~GameTextInterface() {};

		virtual UnicodeString fetch( const Char *label, Bool *exists = NULL ) = 0;		///< Returns the associated labeled unicode text
		virtual UnicodeString fetch( AsciiString label, Bool *exists = NULL ) = 0;		///< Returns the associated labeled unicode text

		// This function is not performance tuned.. Its really only for Worldbuilder. jkmcd
		virtual AsciiStringVec& getStringsWithLabelPrefix(AsciiString label) = 0;

		virtual void					initMapStringFile( const AsciiString& filename ) = 0;

		/// the letter after '&' in the English text of this label (the game's own table and Patch.str,
		/// before any translation), or 0: Classic's command keys are the English ones in every language
		virtual WideChar			fetchEnglishHotKey( const AsciiString& label ) { return 0; }

		/// -modfactions: read mod's own string file (its CSF and its Generals.str, the STR winning a
		/// label both carry) into a table of its own, with TheFileSystem focused on that mod.  mod is
		/// the index into TheGlobalData->m_mods; a label "M<mod+1>~LABEL" fetches from that table first
		/// and falls back to the bare LABEL in ours.
		virtual void					loadModStrings( Int mod ) {}
		/// TRUE when mod's own table carries label, compared without case like ours
		virtual Bool					hasModLabel( Int mod, const char *label ) const { return FALSE; }
};


extern GameTextInterface *TheGameText;
extern GameTextInterface* CreateGameTextInterface( void );

/// The one translation GameText lays over the CSF for a TextLanguageType (Int, so this header stays
/// free of GlobalData.h): the player's choice and nothing else.  NULL for English, whose words are the
/// CSF itself, and for a value that is not a language.  A second file would lay one language's words
/// over another's, so this is a lookup, never a list: the unselected translations are read by the
/// tools that measure them (Tools/gametext.py), not by the game.
const char *GameTextLanguageOverlay( Int language );

//----------------------------------------------------------------------------
//           Inlining
//----------------------------------------------------------------------------

enum
{
	UTF8_CONTINUATION_MASK	= 0xC0,
	UTF8_CONTINUATION				= 0x80,
	UTF8_PAYLOAD_BITS				= 0x3F,
	UTF8_TWO_BYTE_FIRST			= 0xC2,	///< C0 and C1 would spell ASCII the long way round
	UTF8_TWO_BYTE_LAST			= 0xDF,
	UTF8_THREE_BYTE_FIRST		= 0xE0,
	UTF8_THREE_BYTE_LAST		= 0xEF,
	UTF8_THREE_BYTE_LOWEST	= 0x800,	///< anything below fits in two bytes, so three is not UTF-8
	UTF8_FOUR_BYTE_FIRST		= 0xF0,
	UTF8_FOUR_BYTE_LAST			= 0xF4,	///< U+110000 and above do not exist
	UTF8_FOUR_BYTE_LOWEST	= 0x10000,
};

/// How the bytes of a .str file are text.  A file is one encoding, decided by reading the whole of it
/// once (GameTextManager::stringFileEncoding), and every character in it is read that way.
enum StringFileEncoding
{
	STRING_FILE_ENCODING_ANSI,		///< one byte, one character: what EA's own .str files are
	STRING_FILE_ENCODING_UTF8,		///< what a translation is: Data/<Language>/Generals.str
};

/** One character of a .str file, read with the encoding its file was found to have.  A UTF-8 file
	* spells a character in two, three or four bytes - four is a character outside the BMP, which UTF-16
	* writes as a surrogate pair, so `units` can be 2 and `out` must have room for it.  An ANSI file is
	* one byte per character.  `bytes` is NUL-terminated and a NUL never continues a sequence, so nothing
	* past the string is read.  Returns how many bytes the character took.
	*
	* The encoding is a parameter and not a guess: deciding byte by byte reads a Latin-1 'e-acute'
	* followed by two bytes above 0x7F as one three-byte character, a code point no font has, and reads
	* the same file two ways depending on what follows each byte. */
inline Int decodeStringFileCharacter( const unsigned char *bytes, WideChar *out, StringFileEncoding encoding, Int &units )
{
	const unsigned char lead = bytes[ 0 ];
	units = 1;

	if( encoding == STRING_FILE_ENCODING_ANSI || lead < UTF8_CONTINUATION )
	{
		*out = lead;
		return 1;
	}

	const Bool secondContinues = ( bytes[ 1 ] & UTF8_CONTINUATION_MASK ) == UTF8_CONTINUATION;

	if( lead >= UTF8_TWO_BYTE_FIRST && lead <= UTF8_TWO_BYTE_LAST && secondContinues )
	{
		*out = (WideChar)( ( ( lead & 0x1F ) << 6 ) | ( bytes[ 1 ] & UTF8_PAYLOAD_BITS ) );
		return 2;
	}

	if( lead >= UTF8_THREE_BYTE_FIRST && lead <= UTF8_THREE_BYTE_LAST && secondContinues
			&& ( bytes[ 2 ] & UTF8_CONTINUATION_MASK ) == UTF8_CONTINUATION )
	{
		const WideChar character = (WideChar)( ( ( lead & 0x0F ) << 12 )
			| ( ( bytes[ 1 ] & UTF8_PAYLOAD_BITS ) << 6 ) | ( bytes[ 2 ] & UTF8_PAYLOAD_BITS ) );
		if( character >= UTF8_THREE_BYTE_LOWEST )
		{
			*out = character;
			return 3;
		}
	}

	if( lead >= UTF8_FOUR_BYTE_FIRST && lead <= UTF8_FOUR_BYTE_LAST && secondContinues
			&& ( bytes[ 2 ] & UTF8_CONTINUATION_MASK ) == UTF8_CONTINUATION
			&& ( bytes[ 3 ] & UTF8_CONTINUATION_MASK ) == UTF8_CONTINUATION )
	{
		const unsigned long character = ( (unsigned long)( lead & 0x07 ) << 18 )
			| ( (unsigned long)( bytes[ 1 ] & UTF8_PAYLOAD_BITS ) << 12 )
			| ( (unsigned long)( bytes[ 2 ] & UTF8_PAYLOAD_BITS ) << 6 )
			| (unsigned long)( bytes[ 3 ] & UTF8_PAYLOAD_BITS );
		if( character >= UTF8_FOUR_BYTE_LOWEST && character <= 0x10FFFFUL )
		{
			out[ 0 ] = (WideChar)( 0xD800 + ( ( character - UTF8_FOUR_BYTE_LOWEST ) >> 10 ) );
			out[ 1 ] = (WideChar)( 0xDC00 + ( ( character - UTF8_FOUR_BYTE_LOWEST ) & 0x3FF ) );
			units = 2;
			return 4;
		}
	}

	*out = lead;
	return 1;
}

/** Whether a .str file's bytes are well-formed UTF-8, asked a chunk at a time: a sequence may straddle
        * the end of one, so the state carries over.  GameTextManager::stringFileEncoding reads a file
        * through this and finds the one answer the whole file gives - a file is one encoding, and no
        * character in it is read differently because of the bytes after it. */
struct StringFileUtf8Scan
{
	StringFileUtf8Scan( void ) : owed( 0 ), low( 0x80 ), high( 0xBF ) {}

	/// FALSE once `bytes` holds a byte that cannot be UTF-8; TRUE while the file still may be
	Bool feed( const unsigned char *bytes, Int size )
	{
		for( Int i = 0; i < size; ++i )
		{
			const unsigned char byte = bytes[ i ];
			if( owed > 0 )
			{
				if( byte < low || byte > high )
					return FALSE;
				--owed;
				low = 0x80;
				high = 0xBF;
				continue;
			}
			if( byte < UTF8_CONTINUATION )
				continue;
			if( byte >= UTF8_TWO_BYTE_FIRST && byte <= UTF8_TWO_BYTE_LAST )
				owed = 1;
			else if( byte >= UTF8_THREE_BYTE_FIRST && byte <= UTF8_THREE_BYTE_LAST )
			{
				owed = 2;
				if( byte == UTF8_THREE_BYTE_FIRST ) low = 0xA0;		///< below that is the same character in two bytes
				else if( byte == 0xED ) high = 0x9F;			///< a surrogate is not text
			}
			else if( byte >= UTF8_FOUR_BYTE_FIRST && byte <= UTF8_FOUR_BYTE_LAST )
			{
				owed = 3;
				if( byte == UTF8_FOUR_BYTE_FIRST ) low = 0x90;
				else if( byte == UTF8_FOUR_BYTE_LAST ) high = 0x8F;	///< above U+10FFFF does not exist
			}
			else
				return FALSE;
		}
		return TRUE;
	}

	/// the file may be UTF-8: nothing was refused and no character was left unfinished
	Bool complete( void ) const { return owed == 0; }

	Int owed;
	unsigned char low, high;
};


#endif // __GAMECLIENT_GAMETEXT_H_
