/*
**      Command & Conquer Generals Zero Hour(tm)
**      Copyright 2026 Olcay Seygan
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

// FILE: InstallFiles.cpp /////////////////////////////////////////////////////////////////////////
// Desc:   The sha256 of the game's INI rules - the release's own, as the game reads them - for the
//         online login to send: an edited rule is refused at the door, and this port's own rules, a
//         player's additions, art and translations are never sent at all.
///////////////////////////////////////////////////////////////////////////////////////////////////

#include "PreRTS.h"     // This must go first in EVERY cpp file int the GameEngine

#include "Common/InstallFiles.h"
#include "Common/ArchiveFile.h"           // the archive map holds ArchiveFile*; a rule is listed off it
#include "Common/ArchiveFileSystem.h"
#include "Common/FileSystem.h"
#include "Common/file.h"             // File::READ, read and close
#include "Common/LocalFileSystem.h"
#include "sha256.h"

#include <algorithm>
#include <atomic>
#include <chrono>
#include <ctype.h>
#include <map>
#include <set>
#include <thread>
#if !defined(_WIN32)
#include <unistd.h>

#include "posixpath.h"  // is the path the port's, from its overlay, or the player's
#endif

namespace
{

struct Job
{
        std::string path;               ///< as login sends it: lower case, relative to the game folder
        std::string full;               ///< as the game asks for it, so the game's own search path answers
};

struct Hasher
{
        std::thread thread;
        std::atomic<bool> started, done, stop;
        std::vector<InstallFile> list;          ///< written by the thread before done, read only after it

        Hasher() : started( false ), done( false ), stop( false ) {}
        ~Hasher()
        {
                stop = true;            // a quit mid-hash: the thread drops what it has, the next start reads again
                if (thread.joinable())
                        thread.join();
        }
};

Hasher &hasher()
{
        static Hasher h;
        return h;
}

std::string lower( std::string s )
{
        for (size_t i = 0; i < s.size(); ++i)
                s[i] = (char)tolower( (unsigned char)s[i] );
        return s;
}

std::string slashed( std::string s )
{
        std::replace( s.begin(), s.end(), '\\', '/' );
        if (!s.empty() && s[s.size() - 1] != '/')
                s += '/';
        return s;
}

/* The name the server knows: relative to the game folder, lower case, '/'.  The base game's archives are
         zh_generals/ wherever they were found, Steam's folder beside the exe or a retail install elsewhere. */
std::string sentPath( const std::string &name, const std::string &here, const std::string &baseGame )
{
        std::string s = lower( name );
        std::replace( s.begin(), s.end(), '\\', '/' );
        const std::string base = baseGame.empty() ? std::string() : slashed( lower( baseGame ) );
        if (!base.empty() && s.compare( 0, base.size(), base ) == 0)
                return "zh_generals/" + s.substr( base.size() );
        if (s.compare( 0, here.size(), here ) == 0)
                return s.substr( here.size() );
        return s;
}

/* Names the game writes or the desktop drops beside its files; nothing reads them.  Nor a name outside
         ASCII: every name the game asks for is ASCII, and the line login sends must be UTF-8, which a name in
         the ANSI code page is not. */
bool notGameData( const std::string &path )
{
        for (size_t i = 0; i < path.size(); ++i)
                if ((unsigned char)path[i] >= 0x80)
                        return true;
        const size_t slash = path.find_last_of( '/' );
        const std::string name = slash == std::string::npos ? path : path.substr( slash + 1 );
        return name == "dx11shaders.cache" || name == "thumbs.db" || name == "desktop.ini" || name == ".ds_store";
}

/* The release's rules: the .ini paths inside the install's own archives.  The archive map is keyed by the
         archive's name, not by what is inside it, so a rule has to be asked of the archive itself - read as
         paths, the map sent the loose .ini files of the folder and none of the archives' own rules.  This
         port's rules are loose .ini files, and a service that hashes its own release refused
         data/ini/commandsetreforged.ini: a player of this build could not sign in at all.  The fork's art
         archives and a mounted mod's are left out too.  `spelling` keeps the archive's own spelling of each
         path, which is how the game asks for it. */
std::set<std::string> releaseRules( const std::string &here, const std::string &baseGame,
                std::map<std::string, std::string> &spelling )
{
        std::set<std::string> released;
        const ArchiveFileMap &archives = TheArchiveFileSystem->getArchiveFileMap();
        for (ArchiveFileMap::const_iterator it = archives.begin(); it != archives.end(); ++it)
        {
                if (!InstallFiles_releaseArchive( ArchiveFileSystem::isForkArchive( it->first ),
                                !TheArchiveFileSystem->modLayerOf( it->first ).isEmpty()))
                        continue;
                FilenameList inside;
                it->second->getFileListInDirectory( AsciiString::TheEmptyString, AsciiString::TheEmptyString,
                                AsciiString( "*.ini" ), inside, TRUE );
                for (FilenameListIter f = inside.begin(); f != inside.end(); ++f)
                {
                        const std::string path = sentPath( f->str(), here, baseGame );
                        if (released.insert( path ).second)
                                spelling[ path ] = f->str();
                }
        }
        return released;
}

/* The release's rules hashed on a thread of its own, read as the game reads them - the overlay first, then a
         loose copy in the folder, then the archives - so an edited rule is the bytes that are sent, whichever
         file carries them.  Nothing is cached: a rule is a few kilobytes and the archives answer without a
         file read, where a cache keyed by a size and a write time cannot see a game update replace a rule. */
void hashAll( std::vector<Job> jobs )
{
#if defined(_WIN32)
        SetThreadPriority( GetCurrentThread(), THREAD_PRIORITY_BELOW_NORMAL );          // the shell and a match come first
#endif
        Hasher &h = hasher();
        const std::chrono::steady_clock::time_point began = std::chrono::steady_clock::now();
        std::vector<InstallFile> list;
        std::vector<unsigned char> buffer( 1 << 20 );
        int filesRead = 0;
        unsigned long long bytesRead = 0;

        for (size_t i = 0; i < jobs.size(); ++i)
        {
                if (h.stop)
                        return;
                const Job &job = jobs[i];
                File *file = TheFileSystem->openFile( job.full.c_str(), File::READ );
                if (file == NULL)
                {
                        DEBUG_LOG(( "INSTALL FILES cannot read %s, left out\n", job.full.c_str() ));
                        continue;
                }
                Sha256 sha;
                for (;;)
                {
                        const Int n = file->read( &buffer[0], (Int)buffer.size() );
                        if (n <= 0)
                                break;
                        if (h.stop)
                        {
                                file->close();
                                return;
                        }
                        sha.Update( &buffer[0], n );
                        bytesRead += n;
                }
                file->close();
                unsigned char digest[32];
                sha.Final( digest );
                char hex[65];
                Sha256::Hex( digest, hex );
                InstallFile entry;
                entry.path = job.path;
                entry.sha256 = hex;
                list.push_back( entry );
                ++filesRead;
        }

        std::sort( list.begin(), list.end(), []( const InstallFile &a, const InstallFile &b ) { return a.path < b.path; } );
        const double seconds = std::chrono::duration<double>( std::chrono::steady_clock::now() - began ).count();
        DEBUG_LOG(( "INSTALL FILES %d rules hashed (%d read, %.1f MB) in %.2f s\n", (int)list.size(), filesRead,
                bytesRead / (1024.0 * 1024.0), seconds ));
        h.list.swap( list );
        h.done = true;
}

}       // namespace

void InstallFiles_start()
{
        Hasher &h = hasher();
        if (h.started.exchange( true ))
                return;

        const std::string cwd = TheLocalFileSystem->getCurrentDirectory().str();
        const std::string here = slashed( lower( cwd ) );
        const std::string baseGame = TheArchiveFileSystem->m_baseGameDirectory.str();

        std::map<std::string, std::string> spelling;            // the path login sends -> the archive's own
        const std::set<std::string> released = releaseRules( here, baseGame, spelling );

        std::vector<Job> jobs;
        int portOwned = 0;
        for (std::set<std::string>::const_iterator it = released.begin(); it != released.end(); ++it)
        {
                Job job;
                job.path = *it;
                if (notGameData( job.path ) || !InstallFiles_checked( job.path ))
                        continue;
#if defined(_WIN32)
                const bool portShips = InstallFiles_replacedByPort( job.path );
#else
                const bool portShips = InstallFiles_replacedByPort( job.path )
                                || PosixPath_Overlay_Holds( spelling[ job.path ].c_str() );
#endif
                if (!InstallFiles_sendable( job.path, TRUE, portShips ))
                {
                        ++portOwned;            // the port's copy of a rule the release ships: not the release's bytes
                        continue;
                }
                job.full = spelling[ job.path ];
                jobs.push_back( job );
        }

        DEBUG_LOG(( "INSTALL FILES hashing %d of the release's rules (%d the port's own) on a thread\n",
                (int)jobs.size(), portOwned ));
        h.thread = std::thread( hashAll, jobs );
}

bool InstallFiles_ready()
{
        const Hasher &h = hasher();
        return !h.started || h.done;
}

const std::vector<InstallFile> &InstallFiles_list()
{
        static const std::vector<InstallFile> none;
        const Hasher &h = hasher();
        return h.done ? h.list : none;
}

void InstallFiles_setList( const std::vector<InstallFile> &list )
{
        Hasher &h = hasher();
        h.list = list;
        h.started = true;
        h.done = true;
}
