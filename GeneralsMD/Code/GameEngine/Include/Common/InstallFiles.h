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

/// The rule files the port writes its own way, so that the login check leaves them out.  One today:
/// CommandSetReforged.ini, which the port carries without the release's synthetic buttons and with
/// its sets written out in full (docs/android-port/CMDSET-NATIVE-AUDIT.md).  A rule file the port
/// changes has to be added here, or the service refuses the login naming it.
inline bool InstallFiles_own( const std::string &path )
{
        return path == "data/ini/commandsetreforged.ini";
}

/// Is this install file one the login check covers?  The game's INI rules and nothing else: a path
/// whose extension is .ini, any case.  A refused login names the file and asks for it to be put back,
/// so what has to match is what decides the match - a changed rule, an edited .ini handed round a
/// lobby.  Art, models and translations are left out, and the handshake itself is untouched: the
/// introduction still says it brings the file list and the list still goes before the login.  The
/// service refuses a file its release ships whose bytes differ, which for a port means its own
/// translations and art - reported as this release's, they ended every Arabic sign-in at
/// data/arabic/generals.str.  The room still compares the models and the INI CRC before a match.
/// The port's own rewrite of a rule file the release ships is left out too (InstallFiles_own): its
/// bytes cannot be the release's, and sending them would end every sign-in at that file.
inline bool InstallFiles_checked( const std::string &path )
{
        const size_t length = path.size();
        return length > 4 && path[ length - 4 ] == '.'
                && tolower( (unsigned char)path[ length - 3 ] ) == 'i'
                && tolower( (unsigned char)path[ length - 2 ] ) == 'n'
                && tolower( (unsigned char)path[ length - 1 ] ) == 'i'
                && !InstallFiles_own( path );
}


/// GameEngine::init, archives mounted: lists every loose .ini under Art, Data and Window beside the exe,
/// then hashes those on a thread of their own.  Once; later calls do nothing.
void InstallFiles_start();
/// TRUE once that thread has finished, and when none was started (a headless run, the tests).
bool InstallFiles_ready();
/// What it hashed, sorted by path; empty before ready.
const std::vector<InstallFile> &InstallFiles_list();
/// Tests: this list in place of a hashed one, ready at once.
void InstallFiles_setList( const std::vector<InstallFile> &list );
