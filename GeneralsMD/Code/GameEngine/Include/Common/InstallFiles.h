/*
**	Command & Conquer Generals Zero Hour(tm)
**	Copyright 2026 Olcay Seygan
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

// FILE: InstallFiles.h ///////////////////////////////////////////////////////////////////////////
// Desc:   The sha256 of the game's INI rules, for online login to send: an edited rule is refused at
//         the door, and a reskin, a model or a translation is not.
///////////////////////////////////////////////////////////////////////////////////////////////////

#pragma once

#include <ctype.h>
#include <string>
#include <vector>

struct InstallFile
{
	std::string path;			///< relative to the game folder, lower case, '/' (data/ini/armor.ini)
	std::string sha256;		///< lower case hex
};

/// Is this install file one the login check covers?  The game's INI rules and nothing else: a path
/// whose extension is .ini, any case.  A refused login names the file and asks for it to be put back,
/// so what has to match is what decides the match - a changed rule, an edited .ini handed round a
/// lobby.  Art, models and translations are left out, and the handshake itself is untouched: the
/// introduction still says it brings the file list and the list still goes before the login.  The
/// service refuses a file its release ships whose bytes differ, which for a port means its own
/// translations and art - reported as this release's, they ended every Arabic sign-in at
/// data/arabic/generals.str.  The room still compares the models and the INI CRC before a match.
///
/// The extension is only half of the question, and the scanner asks the other half: a path is sent
/// when the release ships it (the .ini inside the install's retail archives) and this port does not
/// put its own copy in front of it.  The fork's own rules - data/ini/CommandSetReforged.ini and the
/// hundred beside it - are loose files, not the release's, and a server refuses them as files its
/// release does not ship: that ended the first sign-in that sent one.
inline bool InstallFiles_checked( const std::string &path )
{
        const size_t length = path.size();
        return length > 4 && path[ length - 4 ] == '.'
                && tolower( (unsigned char)path[ length - 3 ] ) == 'i'
                && tolower( (unsigned char)path[ length - 2 ] ) == 'n'
                && tolower( (unsigned char)path[ length - 1 ] ) == 'i';
}

/// Is what a mounted archive holds the release's?  The fork's art archives and a mounted mod's are not:
/// a rule inside either is not a file the service hashes, and it refuses a path its release does not
/// know.  The install's own archives are everything else - retail's Zero Hour ones, and the base game's.
inline bool InstallFiles_releaseArchive( bool isForkArchive, bool isModArchive )
{
        return !isForkArchive && !isModArchive;
}

/// A rule of the release this port replaces whole, so the bytes are the port's and the login check
/// would refuse them.  Data/INI/Mouse.ini is the cursor set: EA's blocks with the Reforged cursors,
/// and Mouse::parseIni keeps it outside the multiplayer INI checksum.  A POSIX build asks its overlay
/// instead and needs no list (InstallFiles.cpp); this is what a Windows build has, where the port's
/// data sits in the game folder beside the player's own files and nothing tells the two apart.
inline bool InstallFiles_replacedByPort( const std::string &path )
{
        return path == "data/ini/mouse.ini";
}

/// The whole question for one path, and the only place it is answered: a rule the release ships, that
/// this port has not replaced.  releaseShipsIt is whether the retail archives hold the path;
/// portShipsItsOwn is whether the port's own copy comes first, which on POSIX is PosixPath_Overlay_Holds
/// and on a build with no overlay to ask is {@link InstallFiles_replacedByPort} - asked here too, so no
/// caller can forget it.
inline bool InstallFiles_sendable( const std::string &path, bool releaseShipsIt, bool portShipsItsOwn )
{
        return InstallFiles_checked( path ) && releaseShipsIt && !portShipsItsOwn
                && !InstallFiles_replacedByPort( path );
}

/// GameEngine::init, archives mounted: lists the .ini paths inside the install's own archives - the
/// release's rules, a fork archive's or a mod's left out - drops the ones this port puts its own copy of
/// in front, then hashes the rest on a thread of their own, each read as the game reads it (the overlay,
/// then a loose copy in the folder, then the archives).  Once; later calls do nothing.
void InstallFiles_start();
/// TRUE once that thread has finished, and when none was started (a headless run, the tests).
bool InstallFiles_ready();
/// What it hashed, sorted by path; empty before ready.
const std::vector<InstallFile> &InstallFiles_list();
/// Tests: this list in place of a hashed one, ready at once.
void InstallFiles_setList( const std::vector<InstallFile> &list );
